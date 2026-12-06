package dev.carlos.ereader.data

import android.net.Uri
import android.util.Log
import dev.carlos.ereader.data.local.BookDao
import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.data.local.BookmarkDao
import dev.carlos.ereader.data.local.BookmarkEntity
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
) {

    /**
     * Production wiring (see [AppContainer]): the app has exactly one scanner, so the seam above
     * stays internal and every caller keeps passing a [LibraryScanner].
     */
    constructor(
        bookDao: BookDao,
        bookmarkDao: BookmarkDao,
        scanner: LibraryScanner,
        writeScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    ) : this(
        bookDao = bookDao,
        bookmarkDao = bookmarkDao,
        scanLibrary = { treeUri -> scanner.scan(treeUri) },
        writeScope = writeScope,
    )

    /**
     * One queued reading-position write; private because callers only ever describe a book state.
     *
     * Three kinds: the two formats resume by different measures (S2) — a PDF by page, an EPUB by
     * a text-relative Readium Locator — and the anti-spoiler mask height is a third, independent
     * piece of per-book user state (M5/T3). All go through the *same* queue: it makes "the last position
     * the user saw is the last state in the row" true regardless of format, keeps a single DB writer
     * (which Room prefers) and keeps the failure sink of a lost write in one place.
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
    }

    /**
     * Writes are queued instead of fired in parallel so their **order is preserved**: the last page
     * the user saw must be the last state in the row, and two concurrent coroutines would race on
     * exactly that. A single consumer also means one DB writer, which Room likes.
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

    /** Publishes a completed scan result to the database (atomic replace, reading state preserved). */
    suspend fun replaceAll(entities: List<BookEntity>) {
        bookDao.replaceAll(entities)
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
        positionWrites.trySend(
            PositionWrite.SpoilerHeight(
                bookId = bookId,
                heightFraction = heightFraction.coerceIn(0f, 1f),
            ),
        )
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
