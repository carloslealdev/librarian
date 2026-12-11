package dev.carlos.ereader.data

import android.net.Uri
import android.util.Log
import androidx.room.withTransaction
import dev.carlos.ereader.data.local.AnnotationDao
import dev.carlos.ereader.data.local.AnnotationEntity
import dev.carlos.ereader.data.local.BookDao
import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.data.local.BookmarkDao
import dev.carlos.ereader.data.local.BookmarkEntity
import dev.carlos.ereader.data.local.EreaderDatabase
import dev.carlos.ereader.data.scan.LibraryScanner
import dev.carlos.ereader.data.scan.ScanResult
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Single entry point the UI uses to read and write library data (M2: metadata only, M3: reading
 * position).
 *
 * Why a repository instead of the DAO directly: the screens must not know where the
 * data comes from (Room today, mock yesterday, maybe files later). It also keeps the
 * entity-to-UI-model mapping in one place, and now it owns the scan pipeline
 * (scan -> persist -> publish warnings) so the UI never talks to the scanner itself.
 */
class BookRepository internal constructor(
    private val bookDao: BookDao,
    /**
     * The bookmark table (M4/T6, S6).
     *
     * A separate DAO rather than more methods on [bookDao]: bookmarks are a sibling table, and the
     * library DAO's job (scan results, reading positions) must stay reviewable on its own — the
     * migration tripwires depend on it only ever touching `books`.
     */
    private val bookmarkDao: BookmarkDao,
    /**
     * The annotation table (M6/T10, S10/R19): highlights and notes.
     *
     * A third sibling DAO for the same reason [bookmarkDao] is one: the library DAO's job (scan results,
     * reading positions) must stay reviewable on its own, and the migration tripwires depend on it only
     * ever touching `books`.
     */
    private val annotationDao: AnnotationDao,
    /**
     * "Scan the granted folder", the only capability [rescan] needs from [LibraryScanner].
     *
     * Why a function type instead of the scanner itself: [LibraryScanner] needs a `Context`, which
     * JVM unit tests do not have, and the interesting part of this class — the single-consumer write
     * queue below — never scans. The seam keeps production wiring unchanged (see the secondary
     * constructor) instead of pushing a Context or a reflection trick into the tests.
     */
    private val scanLibrary: suspend (Uri) -> ScanResult,
    /**
     * Scope for writes that must outlive the screen that started them.
     *
     * Why the repository owns a scope at all: leaving the reader disposes the composition, which
     * cancels every coroutine the screen launched — including the final "this is the page I stopped
     * on" write, the one write that must never be cancelled. `Dispatchers.IO` keeps SQLite off the
     * main thread (PRD R26).
     */
    private val writeScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    /**
     * Sink for a reading-position write that could not be persisted (see the consumer below).
     *
     * Why it is a parameter and not a direct [Log] call: `android.util.Log` does not exist in JVM
     * unit tests (every call throws "not mocked"), and the failure path is precisely what those
     * tests have to exercise. Production keeps the default; tests observe what was reported.
     */
    private val logWriteFailure: (Exception) -> Unit = ::logPositionWriteFailure,
    /**
     * Runs [block] as one database transaction (M6/T15, S14).
     *
     * WHY it is a seam and not `@Transaction` on a DAO function: a deleting book touches three tables owned by
     * three DAOs, and `@Transaction` only spans the DAO it is declared on. The production implementation is
     * room-ktx's `withTransaction` (see the secondary constructor); the default runs the block inline, so the
     * repository's JVM tests need no database and still observe the transaction boundary themselves.
     */
    private val runInTransaction: suspend (suspend () -> Unit) -> Unit = { block -> block() },
    /**
     * Deletes the *file* of a book (M6/T15, S14); true means "the document no longer exists"
     * ([DocumentDeleter]).
     *
     * WHY the default **refuses** (`false`) instead of doing nothing successfully: a wrongly wired graph must
     * never delete stored rows while the file is still in the folder — that is the one order that loses reading
     * state the next rescan would otherwise restore. A default that refuses makes the mis-wiring visible as a
     * book that cannot be deleted, instead of as data loss.
     */
    private val deleteDocument: suspend (String) -> Boolean = { false },
    /**
     * Deletes cached cover JPEGs whose book id is no longer in the library, returning how many files went
     * (M6/T15, S14; [LibraryScanner.pruneCovers]).
     *
     * Suspending since M6/T16 (FIX 3): the walk lists the whole cover folder, so it must run on the scanner's IO
     * dispatcher, and a seam that cannot suspend could not hand it off. Both call sites already are `suspend`
     * functions inside a repository whose scans and writes never run on the main thread.
     *
     * The default prunes nothing: the files live behind `Context.filesDir`, which a JVM test does not have, and
     * a missing prune is a stale cache file, never a data loss.
     */
    private val pruneCovers: suspend (Set<String>) -> Int = { 0 },
) {

    /**
     * Production wiring (see [AppContainer]): the graph owns one database, one scanner and one document deleter,
     * so the seams above stay internal and every caller keeps passing real collaborators.
     *
     * WHY the database rather than three DAOs (M6/T15, S14): the transaction that spans `books`, `bookmarks` and
     * `annotations` can only be opened by something that owns the connection — that is `RoomDatabase.withTransaction`
     * (room-ktx), which needs the database itself. The DAOs still come from the same object, so nothing is
     * duplicated.
     */
    constructor(
        database: EreaderDatabase,
        scanner: LibraryScanner,
        documentDeleter: DocumentDeleter,
        writeScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    ) : this(
        bookDao = database.bookDao(),
        bookmarkDao = database.bookmarkDao(),
        annotationDao = database.annotationDao(),
        scanLibrary = { treeUri -> scanner.scan(treeUri) },
        writeScope = writeScope,
        runInTransaction = { block -> database.withTransaction { block() } },
        deleteDocument = { uri -> documentDeleter.delete(uri) },
        pruneCovers = { keepIds -> scanner.pruneCovers(keepIds) },
    )

    /**
     * One queued reading-position write; private because callers only ever describe a book state.
     *
     * Four kinds: the two formats resume by different measures (S2) — a PDF by page, an EPUB by
     * a text-relative Readium Locator — and the anti-spoiler mask height (M5/T3) and the reading-status
     * override (M6/T9) are independent pieces of per-book user state. All go through the *same* queue: it
     * makes "the last position the user saw is the last state in the row" true regardless of format, keeps
     * a single DB writer (which Room prefers) and keeps the failure sink of a lost write in one place.
     */
    private sealed interface PositionWrite {
        val bookId: String

        /** A PDF page (M3): the resume measure is the page index. */
        data class Page(
            override val bookId: String,
            val lastPage: Int,
            val progressPercent: Int,
            val lastOpenedEpochDay: Long,
        ) : PositionWrite

        /** An EPUB position (M4/T3): the resume measure is the serialized Readium Locator. */
        data class Locator(
            override val bookId: String,
            val locatorJson: String,
            val progressPercent: Int,
            val lastOpenedEpochDay: Long,
        ) : PositionWrite

        /**
         * The anti-spoiler mask height (M5/T3, S3): independent user state, already clamped 0..1.
         * It rides this queue for the same reason the positions do: one DB writer, ordered writes,
         * one failure sink.
         */
        data class SpoilerHeight(
            override val bookId: String,
            val heightFraction: Float,
        ) : PositionWrite

        /**
         * The reading-status override (M6/T9, S9/R9): the [ReadingStatus] name, or null for "auto".
         *
         * It rides this queue for the same reason the mask height does: it is per-book user state
         * written from a tap, and one ordered writer keeps "the last choice is the stored choice" true
         * even when the user taps twice quickly.
         */
        data class Status(
            override val bookId: String,
            val storedStatus: String?,
        ) : PositionWrite
    }

    /**
     * Writes are queued instead of fired in parallel so their **order is preserved**: the last page
     * the user saw must be the last state in the row, and two concurrent coroutines would race on
     * exactly that. A single consumer also means one DB writer, which Room likes.
     *
     * The same holds for the other per-book user state that rides this queue (the anti-spoiler height
     * and, since M6/T9, the reading-status override): two quick taps on the card's status menu must
     * land in tap order, or the stored choice would be the one the user did not pick last.
     */
    private val positionWrites = Channel<PositionWrite>(Channel.UNLIMITED)

    init {
        writeScope.launch {
            for (write in positionWrites) {
                try {
                    when (write) {
                        is PositionWrite.Page -> bookDao.updateReadingPosition(
                            bookId = write.bookId,
                            lastPage = write.lastPage,
                            progressPercent = write.progressPercent,
                            lastOpenedEpochDay = write.lastOpenedEpochDay,
                        )

                        is PositionWrite.Locator -> bookDao.updateEpubPosition(
                            bookId = write.bookId,
                            locator = write.locatorJson,
                            progressPercent = write.progressPercent,
                            lastOpenedEpochDay = write.lastOpenedEpochDay,
                        )

                        is PositionWrite.SpoilerHeight -> bookDao.updateSpoilerHeight(
                            bookId = write.bookId,
                            heightFraction = write.heightFraction,
                        )

                        is PositionWrite.Status -> bookDao.updateReadingStatus(
                            bookId = write.bookId,
                            readingStatus = write.storedStatus,
                        )
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    // Persisting the resume page is best effort: a failed write (for example the row
                    // was deleted by a rescan while the reader was open) must not kill the single
                    // consumer that every later page shares, or the whole feature dies silently.
                    //
                    // It is reported, though: a swallowed failure means the user's page is simply
                    // gone on reopen, days later, with no trace and no way to tell when or why it
                    // happened. Best effort must still be observable (logcat is the only witness a
                    // real device gives us), otherwise the loss is undebuggable.
                    logWriteFailure(error)
                }
            }
        }
    }

    /** Library as the UI sees it, updated automatically on every DB change. */
    val books: Flow<List<Book>> = bookDao.observeAll().map { entities ->
        entities.map { it.toUiModel() }
    }

    private val _scanWarnings = MutableStateFlow<List<String>>(emptyList())

    /**
     * Warnings of the most recent scan (PRD R6), one per skipped file.
     *
     * State, not an event: a rotation (or leaving and re-entering the library screen) must not
     * lose the reason why a book is missing, and re-showing the same banner is harmless.
     */
    val scanWarnings: StateFlow<List<String>> = _scanWarnings.asStateFlow()

    /**
     * Scans the granted folder and replaces the library with what the folder contains (S2, S6).
     *
     * The DB write is [BookDao.replaceAll] so files deleted outside the app disappear from the
     * library on the same pass that finds new ones. Warnings are published even when the result
     * is empty: an unreadable folder must still tell the user what happened.
     *
     * Reading state (progress, last opened, resume page and EPUB locator) is preserved by the merge
     * inside [BookDao.replaceAll]: a rescan refreshes metadata, it never resets what the user has
     * read (S4).
     */
    suspend fun rescan(treeUri: Uri): ScanResult {
        val result = scanLibrary(treeUri)
        replaceAll(result.books)
        _scanWarnings.value = result.warnings
        return result
    }

    /**
     * Publishes a completed scan result to the database (atomic replace, reading state preserved) and cleans up
     * after the books that disappeared (M6/T15, S14).
     *
     * One transaction covers the whole pass — the library replace **and** the child cleanup — so no reader can
     * observe a replaced library whose orphan bookmarks and annotations are still there (they would point at a
     * book that no longer exists, and the next scan of the same file would show highlights the user cannot
     * explain).
     *
     * The keep set for everything downstream is read from the table **after** the replace, never from
     * [entities] alone: that is what makes "survived" mean "is a book right now", which is also the condition for
     * a cover file to be kept ([pruneCovers]). The empty-scan path needs no special case: `clearAll` inside
     * [BookDao.replaceAll] leaves nothing behind, so every stored id counts as disappeared and every cover as
     * orphaned.
     *
     * The cascade costs a constant number of statements since M6/T16 (FIX 1): the disappeared ids go to
     * [BookmarkDao.deleteForBooks] and [AnnotationDao.deleteForBooks], one chunked `DELETE ... WHERE bookId IN
     * (...)` per child table (two when the library loses more than [BookDao.DELETE_CHUNK_SIZE] books), instead of
     * one statement per book and per table — at 1,200 books that was 2,400 statements (248 ms in memory), the
     * slowest data-layer operation T16 measured.
     */
    suspend fun replaceAll(entities: List<BookEntity>) {
        var liveIds: Set<String> = emptySet()
        runInTransaction {
            val before = bookDao.allBooks().map { it.id }.toSet()
            bookDao.replaceAll(entities)
            liveIds = bookDao.allBooks().map { it.id }.toSet()
            // The cascade for every book that left the library (S14): one chunked delete per child table.
            val disappeared = before - liveIds
            bookmarkDao.deleteForBooks(disappeared)
            annotationDao.deleteForBooks(disappeared)
        }
        // Outside the transaction: the files are not part of it, and a failed prune must not undo a good replace.
        pruneCovers(liveIds)
    }

    /**
     * Deletes one book from the library: its file, its row, its bookmarks, its annotations and its cover
     * (M6/T15, S14).
     *
     * **The order is load-bearing** and is the reason this lives in the repository instead of a DAO:
     *  1. the document is deleted **first**. If the file cannot be deleted, nothing stored changes and the
     *     result is [DeleteBookResult.FileNotDeleted] — a book that stays in the library must keep its reading
     *     position, bookmarks and highlights, and deleting the row while the file stays would make the next
     *     rescan resurrect the book with all of that gone;
     *  2. only then the row, its bookmarks and its annotations are deleted **in one transaction**
     *     ([runInTransaction]). `@Transaction` on a DAO would only span that DAO's table, so the cascade needs
     *     the database-level transaction — a half-applied delete would leave bookmarks pointing at a book that
     *     no longer exists;
     *  3. the cover cache is pruned last, from the ids that still exist, so `<id>.jpg` of the deleted book goes
     *     and no live book's cover is touched.
     *
     * The reverse failure is accepted and documented: if the stored delete fails after the file was removed, the
     * row survives without its file ([DeleteBookResult.StorageFailed]). A later rescan reconciles it, and the
     * alternative order would have lost reading state that no rescan can bring back.
     */
    suspend fun deleteBook(book: Book): DeleteBookResult {
        if (!deleteDocument(book.uri)) {
            return DeleteBookResult.FileNotDeleted(reason = "the document could not be deleted: ${book.uri}")
        }
        return try {
            // Read inside the transaction: the ids the prune must keep are the ones left after this delete, and
            // reading them on the same connection keeps them consistent with the commit above.
            var liveIds: Set<String> = emptySet()
            runInTransaction {
                bookDao.deleteById(book.id)
                bookmarkDao.deleteForBook(book.id)
                annotationDao.deleteForBook(book.id)
                liveIds = bookDao.allBooks().map { it.id }.toSet()
            }
            pruneCovers(liveIds)
            DeleteBookResult.Deleted
        } catch (cancellation: CancellationException) {
            // A cancelled delete (the screen went away) must not be reported as a storage failure: Kotlin
            // cancellation is control flow, and swallowing it would break structured concurrency.
            throw cancellation
        } catch (error: Exception) {
            DeleteBookResult.StorageFailed(reason = error.message ?: error.toString())
        }
    }

    /**
     * Queues the reading position of a book (M3/T4, PRD R13).
     *
     * Non-suspending on purpose: this is called from Compose effects, including the flush that runs
     * while the reader is being disposed, where a suspending call could not be awaited anyway. The
     * write itself happens on [writeScope], in the order the calls were made.
     *
     * [progressPercent] arrives already derived by the reader (it knows the document's page count);
     * it is clamped here because this is the last place before the column, and the column is
     * documented as 0..100 (the library screen renders it as a percentage).
     */
    fun saveReadingPosition(
        bookId: String,
        lastPage: Int,
        progressPercent: Int,
        lastOpenedEpochDay: Long,
    ) {
        positionWrites.trySend(
            PositionWrite.Page(
                bookId = bookId,
                lastPage = lastPage,
                progressPercent = progressPercent.coerceIn(0, 100),
                lastOpenedEpochDay = lastOpenedEpochDay,
            ),
        )
    }

    /**
     * Queues the reading position of an EPUB (M4/T3, PRD R13).
     *
     * Same contract as [saveReadingPosition] — non-suspending, ordered, best effort — but the resume
     * measure is the Readium Locator JSON the reader produced, because a reflowable position is not a
     * page: the same place is a different page at another font size or screen width, so a page index
     * would silently break "reopen = resume exactly" the moment the user changed a layout setting —
     * and S3 (T5) adds exactly those settings.
     *
     * [progressPercent] is derived by the reader from the locator's own `totalProgression` (see
     * EpubReadingPosition) and clamped again here, because this is the last place before the column.
     */
    fun saveEpubPosition(
        bookId: String,
        locator: String,
        progressPercent: Int,
        lastOpenedEpochDay: Long,
    ) {
        positionWrites.trySend(
            PositionWrite.Locator(
                bookId = bookId,
                locatorJson = locator,
                progressPercent = progressPercent.coerceIn(0, 100),
                lastOpenedEpochDay = lastOpenedEpochDay,
            ),
        )
    }

    /**
     * Queues the anti-spoiler mask height of a book (M5/T3, S3, PRD R23).
     *
     * Same contract as [saveReadingPosition] — non-suspending, ordered through the single queue,
     * best effort — because it is called from Compose while a drag is ending and from the flush on
     * dispose, where a suspending call could not be awaited anyway.
     *
     * [heightFraction] is a viewport fraction documented as 0..1 and clamped here, the last place
     * before the column.
     */
    fun saveSpoilerHeight(bookId: String, heightFraction: Float) {
        // A non-finite height is not a value to clamp, it is a bug upstream (M6/T17, S16). `coerceIn(0f, 1f)`
        // passes NaN straight through — NaN compares false against both bounds, so the clamp returns it
        // unchanged — and a NaN would then reach the column and the mask geometry, where it poisons every
        // later computation that reads the stored height. Rejecting it here keeps the stored contract (a
        // finite 0..1 fraction) true no matter what the caller computes, and reports it through the same
        // sink as a lost write so it is observable instead of silent.
        if (!heightFraction.isFinite()) {
            logWriteFailure(IllegalArgumentException("non-finite spoiler height for $bookId: $heightFraction"))
            return
        }
        positionWrites.trySend(
            PositionWrite.SpoilerHeight(
                bookId = bookId,
                heightFraction = heightFraction.coerceIn(0f, 1f),
            ),
        )
    }

    /**
     * Sets (or clears) the manual reading-status override of a book (M6/T9, S9, PRD R9).
     *
     * `status = null` is "auto": the override is removed and the status is derived from the reading
     * history again, which is why clearing is one call and not a second method.
     *
     * Non-suspending and queued like the other per-book user state ([saveSpoilerHeight]): the tap that
     * chooses a status usually ends the interaction, and the write must not depend on the screen staying
     * alive to finish it.
     */
    fun setReadingStatus(bookId: String, status: ReadingStatus?) {
        positionWrites.trySend(
            PositionWrite.Status(
                bookId = bookId,
                // The stored wire format is the enum name (see BookEntity.readingStatus): one spelling in
                // the column, readable by a human inspecting the DB.
                storedStatus = status?.name,
            ),
        )
    }

    /**
     * The stored reading-status overrides the library draws, keyed by book id (M6/T9, S9).
     *
     * An **absent** id means "auto": either the column is NULL or it holds a value this build does not
     * recognise. Unreadable values are dropped here rather than exposed, so every consumer (the card, and
     * later the R7 filter) sees the same two-state model and cannot accidentally treat rubbish as a
     * fourth status.
     */
    val readingStatusOverrides: Flow<Map<String, ReadingStatus>> =
        bookDao.observeReadingStatuses().map { rows ->
            rows.mapNotNull { row ->
                ReadingStatusRules.overrideFromStored(row.readingStatus)?.let { status -> row.id to status }
            }.toMap()
        }

    /**
     * The book's bookmarks, newest first **not** applied here: the sheet asks
     * `EpubBookmarks.newestFirst` for the order, because the order is a display rule (see
     * [BookmarkDao]).
     *
     * WHY the entity type reaches the UI: a bookmark row *is* the shape the sheet draws (label,
     * locator, creation day). Mapping it to a second type would add a parallel model with no rule of
     * its own; the only derived value — the progress percentage — comes from decoding the locator,
     * which happens where the sheet builds its rows.
     */
    fun observeBookmarks(bookId: String): Flow<List<BookmarkEntity>> =
        bookmarkDao.observeForBook(bookId)

    /**
     * Stores one bookmark for [bookId] (M4/T6, S6).
     *
     * Non-suspending and **not** queued behind [positionWrites] on purpose, unlike the reading
     * positions:
     *  - the position queue exists to preserve *order* ("the last position the user saw is the last
     *    state in the row"). Bookmarks have no such invariant: each is an independent new row, so two
     *    of them racing cannot overwrite each other;
     *  - what a bookmark does need is to outlive the composition that asked for it. The user taps the
     *    button and may leave the reader immediately; a coroutine launched from the screen's scope
     *    would be cancelled on the way out and the bookmark silently lost. [writeScope] is exactly the
     *    scope that survives that (the same reason the final position flush uses it).
     *
     * A failed write is reported, not swallowed: a bookmark that vanishes is otherwise invisible.
     */
    fun saveBookmark(
        bookId: String,
        locator: String,
        label: String,
        createdAtEpochDay: Long,
    ) {
        writeScope.launch {
            try {
                bookmarkDao.insert(
                    BookmarkEntity(
                        bookId = bookId,
                        locator = locator,
                        label = label,
                        createdAtEpochDay = createdAtEpochDay,
                    ),
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                logBookmarkWriteFailure(error)
            }
        }
    }

    /**
     * Deletes one bookmark (S6). Non-suspending for the same reason as [saveBookmark]: the tap that
     * removes a bookmark usually ends the interaction, and the write must not depend on the screen
     * staying alive to finish it.
     */
    fun deleteBookmark(id: Long) {
        writeScope.launch {
            try {
                bookmarkDao.delete(id)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                logBookmarkWriteFailure(error)
            }
        }
    }

    /**
     * The book's annotations (highlights and notes), unordered — the sheet asks for the display order,
     * like it does for bookmarks (see [AnnotationDao]).
     *
     * WHY the entity type reaches the UI: an annotation row *is* what the sheet draws (the quote, the
     * note, the locator it jumps to). Mapping it to a second type would add a parallel model with no rule
     * of its own; the only derived value — the place label — comes from decoding the locator where the
     * sheet builds its rows (M6/T10's UI slice).
     */
    fun observeAnnotations(bookId: String): Flow<List<AnnotationEntity>> =
        annotationDao.observeForBook(bookId)

    /**
     * Stores one annotation for [bookId] (M6/T10, S10/R19).
     *
     * Same contract as [saveBookmark] and for the same reasons, spelled out here because the decision is
     * the interesting part:
     *  - **not queued** behind [positionWrites]: the queue exists to preserve *order* ("the last position
     *    the user saw is the last state in the row"). Annotations have no such invariant — each is an
     *    independent new row, so two of them racing cannot overwrite each other;
     *  - **it must outlive the composition**: the user selects text, taps "Highlight" and may leave the
     *    reader immediately. A coroutine launched from the screen's scope would be cancelled on the way
     *    out and the annotation silently lost; [writeScope] is exactly the scope that survives that;
     *  - **it is reported, not swallowed**: a highlight that vanishes is otherwise invisible.
     *
     * [note] is the free text of S10's "Note" action, or null for a pure highlight. Empty is normalised
     * to null because "the user typed nothing" *is* a highlight: storing "" would make the two states
     * indistinguishable for the decoration tint and the export.
     */
    fun saveAnnotation(
        bookId: String,
        locator: String,
        selectedText: String,
        note: String?,
        createdAtEpochDay: Long,
    ) {
        writeScope.launch {
            try {
                annotationDao.insert(
                    AnnotationEntity(
                        bookId = bookId,
                        locator = locator,
                        selectedText = selectedText,
                        note = note?.takeIf { it.isNotBlank() },
                        createdAtEpochDay = createdAtEpochDay,
                    ),
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                logAnnotationWriteFailure(error)
            }
        }
    }

    /**
     * Edits the note of one annotation, or clears it when [note] is null (M6/T10, S10).
     *
     * Non-suspending and off the position queue, like [saveAnnotation]: confirming the editor usually
     * ends the interaction, and the write must not depend on the screen staying alive to finish it.
     *
     * WHY one statement per confirmation and not a queue: the position queue exists to order writes to
     * *the same row* that keep coming while the user reads (page after page). A note has exactly one
     * confirmation — the sheet saves when the editor is confirmed and closes — so there is nothing to
     * order; two confirmations genuinely in flight would land in either order, the same pre-existing
     * shape as two bookmark taps in quick succession. Both would be the user's own text, and the second
     * editor can only open after the first closed.
     */
    fun updateAnnotationNote(id: Long, note: String?) {
        writeScope.launch {
            try {
                annotationDao.updateNote(id = id, note = note?.takeIf { it.isNotBlank() })
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                logAnnotationWriteFailure(error)
            }
        }
    }

    /**
     * Deletes one annotation (S10). Non-suspending for the same reason as [saveAnnotation]: the tap that
     * removes a highlight usually ends the interaction, and the write must not depend on the screen
     * staying alive to finish it.
     */
    fun deleteAnnotation(id: Long) {
        writeScope.launch {
            try {
                annotationDao.delete(id)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                logAnnotationWriteFailure(error)
            }
        }
    }
}

/**
 * The production [BookRepository.logWriteFailure]: logcat, with the throwable attached.
 *
 * Why a best-effort write still gets a log line: a dropped position write shows up only as "the
 * reader forgot my page" days later, and a page that disappears without a trace cannot be debugged
 * on a device no debugger is attached to.
 */
private fun logPositionWriteFailure(error: Exception) {
    Log.w("BookRepository", "Reading position not saved; reopening this book resumes earlier", error)
}

/**
 * The [BookRepository.deleteBookmark] / [BookRepository.saveBookmark] counterpart of
 * [logPositionWriteFailure].
 *
 * A separate line (rather than reusing the position sink) because the two failures mean different
 * things to a reader: a lost position moves the book, a lost bookmark disappears from a list.
 */
private fun logBookmarkWriteFailure(error: Exception) {
    Log.w("BookRepository", "Bookmark change not saved; the bookmarks list may be out of date", error)
}

/**
 * The [BookRepository.saveAnnotation] / [BookRepository.updateAnnotationNote] /
 * [BookRepository.deleteAnnotation] counterpart of [logBookmarkWriteFailure].
 *
 * Its own line for the same reason the bookmark sink is separate: a lost annotation reads as "my
 * highlight disappeared", which has nothing to do with a moved position or a missing bookmark.
 */
private fun logAnnotationWriteFailure(error: Exception) {
    Log.w("BookRepository", "Annotation change not saved; your highlights or notes may be out of date", error)
}

internal fun BookEntity.toUiModel(): Book = Book(
    id = id,
    // The readers open the file through this URI, so it must survive the entity -> model mapping.
    uri = uri,
    title = title,
    author = author,
    language = language,
    format = BookFormat.valueOf(format),
    fileSizeLabel = formatFileSize(fileSizeBytes),
    progressPercent = progressPercent,
    lastPage = lastPage,
    // The EPUB reader resumes from this blob (S2): without it here, the reader would always start
    // at the beginning even though the column held the right position.
    locator = locator,
    lastOpenedEpochDay = lastOpenedEpochDay,
    spoilerHeightFraction = spoilerHeightFraction,
    supported = supported,
    coverPath = coverPath,
)

/** Human-readable file size ("1.2 MB"), matching what the M1 mock showed. */
internal fun formatFileSize(bytes: Long): String = when {
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1_024L -> "%.0f KB".format(bytes / 1_024.0)
    else -> "$bytes B"
}
