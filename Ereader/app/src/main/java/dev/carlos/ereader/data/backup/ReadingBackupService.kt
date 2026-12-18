package dev.carlos.ereader.data.backup

import dev.carlos.ereader.data.ReadingStatusRules
import dev.carlos.ereader.data.local.BackupRestoreDao
import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.data.local.ShelfBookEntity
import dev.carlos.ereader.data.local.ShelfDao
import dev.carlos.ereader.data.local.ShelfEntity
import dev.carlos.ereader.model.ShelfDisplayModeRules
import dev.carlos.ereader.model.ShelfNameRules
import dev.carlos.ereader.model.ShelfPaletteRules
import java.util.Locale

/**
 * What a picked backup file is worth to the restore flow (S11 rule 3): a plan the user can approve, or the
 * reason there is nothing to approve.
 *
 * WHY a plan and not just "valid/invalid": the confirmation dialog shows the counts, and a `Rejected` file
 * must never produce one — a dialog asking to wipe data on the strength of a file that was not even readable
 * is the one failure S11 spells out ("rejected WITHOUT touching stored data").
 */
sealed interface RestorePreview {
    data class Ready(val backup: ReadingBackup, val plan: RestorePlan) : RestorePreview

    data class Rejected(val reason: BackupRejection) : RestorePreview
}

/**
 * Backup and restore of the reading data (M6/T11, S11/R29): the thin, testable layer between the pure codec
 * and planner and the one Room transaction.
 *
 * WHAT belongs here: the read-everything-and-build-the-document half of the export (and the plan preview the
 * confirmation dialog needs). WHAT does not: the file I/O (SAF is Android glue, `LibraryBackup.kt`), the
 * JSON (pure, [BackupJson]) and the decision (pure, [ReadingRestorePlanner]).
 *
 * WHY the restore keeps its own copy of the backup: `RestorePreview.Ready` carries the decoded document, and
 * confirming hands exactly that document back to [restore]. The plan is re-computed inside the transaction
 * (`BackupRestoreDao.replaceAllReadingData`), so what is executed is decided against the library as it is at
 * that moment.
 */
class ReadingBackupService(
    private val dao: BackupRestoreDao,
    /** The shelves half of the document (M9/T2, S7): read for the export, replaced on restore. */
    private val shelfDao: ShelfDao,
    /**
     * Runs [block] as one database transaction (M9/T2), the same seam [dev.carlos.ereader.data.BookRepository]
     * uses: the reading-data restore is one `@Transaction` on its DAO, but the shelf replace-all lives on a
     * second DAO and "reading data + shelves" is still one restore the user approved. The production wiring is
     * room-ktx's `withTransaction` (see [dev.carlos.ereader.data.AppContainer]); the default runs the block
     * inline, so the JVM tests need no database.
     *
     * WHY a parameter of this class and not `@Transaction` on a new DAO function: `@Transaction` only spans
     * the DAO that declares it, and the shelf restore must not be a second, separately-committed half of an
     * operation the confirmation dialog described as one.
     */
    private val runInTransaction: suspend (suspend () -> Unit) -> Unit = { block -> block() },
) {

    /**
     * The JSON export of the whole library's reading state, for [todayEpochDay] as its export day.
     *
     * Scope = S11 rule 1 plus the shelves (M9/T2, S7): reading progress (progress, resume page, EPUB locator,
     * last-opened day), the reading-status override, bookmarks and annotations, and every shelf with its
     * palette key and its links. The books themselves live in the SAF folder and are re-scanned, so the
     * document references each book by (title, author, format) and carries no URI — shelf links included,
     * because `books.id` is a hash of this phone's SAF URI.
     *
     * WHY every book is included: the restore is a replace-all, so the file describes the whole reading state
     * — an untouched book is a legitimate entry (all defaults, no rows) and restoring it is a no-op rather
     * than an omission nobody can see.
     *
     * WHY the order is fixed (title, then id; rows by their ids): two exports of one library should be the
     * same file. A user who keeps a backup should not get a diff every time, and byte-stability is what makes
     * the round-trip test meaningful.
     *
     * Rows whose book is gone are not exported: nothing can reach them (no reader opens that book again) and
     * the next restore wipes them anyway, so carrying them would only invent an entry the restore skips.
     */
    suspend fun exportJson(todayEpochDay: Long): String {
        val bookmarksByBook = dao.allBookmarks().groupBy { it.bookId }
        val annotationsByBook = dao.allAnnotations().groupBy { it.bookId }
        // One read of the books table for both halves: the books array and the shelves' link identity.
        val bookRows = dao.allBooks()

        val backup = ReadingBackup(
            exportedAtEpochDay = todayEpochDay,
            books = bookRows
                .sortedWith(compareBy({ it.title.lowercase(Locale.ROOT) }, { it.id }))
                .map { book ->
                    BackupBookReading(
                        title = book.title,
                        author = book.author,
                        format = book.format,
                        progressPercent = book.progressPercent,
                        lastPage = book.lastPage,
                        locator = book.locator,
                        lastOpenedEpochDay = book.lastOpenedEpochDay,
                        // The stored form is the enum name; an unknown legacy value reads as "auto" here for
                        // the same reason the library card treats it as "no override" (ReadingStatusRules):
                        // exporting a name this build does not understand would make the file this build
                        // writes unreadable to it.
                        readingStatus = ReadingStatusRules.overrideFromStored(book.readingStatus)?.name,
                        bookmarks = bookmarksByBook[book.id].orEmpty()
                            .sortedBy { it.id }
                            .map { bookmark ->
                                BackupBookmark(
                                    locator = bookmark.locator,
                                    label = bookmark.label,
                                    createdAtEpochDay = bookmark.createdAtEpochDay,
                                )
                            },
                        annotations = annotationsByBook[book.id].orEmpty()
                            .sortedBy { it.id }
                            .map { annotation ->
                                BackupAnnotation(
                                    locator = annotation.locator,
                                    selectedText = annotation.selectedText,
                                    note = annotation.note,
                                    createdAtEpochDay = annotation.createdAtEpochDay,
                                )
                            },
                    )
                },
            shelves = exportShelves(bookRows.associateBy { it.id }),
        )
        return BackupJson.encode(backup)
    }

    /**
     * The shelves half of the export (M9/T2, S7).
     *
     * The order is the shelf list's own (creation day, then id) and each shelf's links keep their link order,
     * so two exports of one library are byte-identical — the same reason the books array is sorted.
     *
     * An unknown stored palette key or display mode is exported as the value this build understands
     * (`ShelfPaletteRules.storedKeyFromInput`, `ShelfDisplayModeRules.fromStored`), exactly like an unknown
     * reading status: exporting a value this build's own reader would refuse makes a file that disagrees with
     * itself. A link whose book is gone from the library is not exported — nothing can reach it, and the
     * foreign key has already cascaded it away on a real database.
     */
    private suspend fun exportShelves(booksById: Map<String, BookEntity>): List<BackupShelf> {
        val linksByShelf = shelfDao.allShelfBookLinks().groupBy { it.shelfId }
        return shelfDao.allShelves().map { shelf ->
            BackupShelf(
                name = shelf.name,
                paletteKey = ShelfPaletteRules.storedKeyFromInput(shelf.paletteKey),
                createdAtEpochDay = shelf.createdAtEpochDay,
                books = linksByShelf[shelf.id].orEmpty().mapNotNull { link ->
                    val book = booksById[link.bookId] ?: return@mapNotNull null
                    BackupShelfBook(
                        title = book.title,
                        author = book.author,
                        format = book.format,
                        displayMode = ShelfDisplayModeRules.fromStored(link.displayMode, book.id).name,
                    )
                },
            )
        }
    }

    /**
     * Decodes a picked backup file into a ready-to-confirm plan, or the reason it cannot be used (S11 rule 2).
     *
     * The plan's counts describe the reading data (S11's "records wiped/loaded"); the shelves a restore also
     * replaces travel in the same document and are not counted here.
     *
     * Reads the library to compute the counts; writes nothing. That is the whole point of the preview: the
     * user sees what would be wiped and loaded before anything happens.
     */
    suspend fun preview(json: String): RestorePreview =
        when (val decoded = BackupJson.decode(json)) {
            is BackupDecode.Rejected -> RestorePreview.Rejected(decoded.reason)
            is BackupDecode.Decoded -> RestorePreview.Ready(
                backup = decoded.backup,
                plan = ReadingRestorePlanner.plan(snapshot(), decoded.backup),
            )
        }

    /**
     * Executes the replace-all (S11 rule 3; shelves by M9/T2, S7) — only ever called after the user confirmed
     * the previewed plan.
     *
     * Policy: **replace-all**, the one the reading data already follows. Every current shelf (and, by the
     * `ON DELETE CASCADE` foreign key, its links) is deleted before the backup's shelves are re-created. A
     * merge would keep a shelf the file does not describe, which would make "loads exactly what the backup
     * contains" false the first time a shelf was created after the export.
     *
     * Both halves run in ONE transaction ([runInTransaction]): the reading data lives on `BackupRestoreDao`
     * and the shelves on `ShelfDao`, and a restore that committed one and failed the other would be the
     * half-applied wipe the confirmation dialog promised was one operation.
     *
     * @return what the reading-data transaction actually did, for the "N restored, M skipped" report.
     */
    suspend fun restore(backup: ReadingBackup): RestorePlan {
        var plan: RestorePlan? = null
        runInTransaction {
            plan = dao.replaceAllReadingData(backup)
            restoreShelves(backup.shelves)
        }
        return plan ?: error("the restore transaction did not run")
    }

    /**
     * Replaces the shelves with the backup's (M9/T2, S7): wipe, then re-create each shelf and its links.
     *
     * Every value that comes from the file goes through the app's own rule before it reaches a row:
     *  - the name through [ShelfNameRules] — a blank one skips the shelf instead of throwing, which the codec
     *    has already refused once (a document built in code is the other caller);
     *  - the palette key through [ShelfPaletteRules], so an unknown key stores the default palette;
     *  - the display mode through [ShelfDisplayModeRules.fromStored], resolved against the *resolved* book id
     *    because the stable default is derived from it;
     *  - the book through [BookIdentityKey], the same (title, author, format) key the reading-data restore
     *    uses. A link whose book is not in this library is skipped rather than inserted: the `bookId` foreign
     *    key would refuse it anyway, and inventing a book row for a shelf entry is exactly the phantom entry
     *    S3 forbids.
     *
     * A duplicated link in one shelf is a no-op (`ShelfDao.insertBookLink`'s `OnConflictStrategy.IGNORE` on the
     * unique `(shelfId, bookId)` index), so a hand-edited file keeps the first display mode instead of failing
     * the restore.
     */
    private suspend fun restoreShelves(shelves: List<BackupShelf>) {
        val bookIdsByIdentity = bookIdsByIdentity(dao.allBooks())
        shelfDao.deleteAllShelves()
        for (shelf in shelves) {
            val name = ShelfNameRules.validated(shelf.name) ?: continue
            val shelfId = shelfDao.insertShelf(
                ShelfEntity(
                    name = name,
                    paletteKey = ShelfPaletteRules.storedKeyFromInput(shelf.paletteKey),
                    createdAtEpochDay = shelf.createdAtEpochDay,
                ),
            )
            for (link in shelf.books) {
                val bookId = bookIdsByIdentity[BookIdentityKey.of(link.title, link.author, link.format)] ?: continue
                shelfDao.insertBookLink(
                    ShelfBookEntity(
                        shelfId = shelfId,
                        bookId = bookId,
                        displayMode = ShelfDisplayModeRules.fromStored(link.displayMode, bookId).name,
                    ),
                )
            }
        }
    }

    /**
     * Which current book a shelf link's identity resolves to.
     *
     * WHY the lowest id wins when two library rows share one (title, author, format) triple (two copies of a
     * file): a shelf link is not a one-to-one "entry claims a book" match like a reading-data entry — the
     * same book can sit on many shelves — so there is no claiming to do, only a deterministic choice. Sorting
     * by id first and keeping the first makes the exported file and the restore agree across runs.
     */
    private fun bookIdsByIdentity(books: List<BookEntity>): Map<BookIdentityKey, String> {
        val ids = mutableMapOf<BookIdentityKey, String>()
        books.sortedBy { it.id }.forEach { book ->
            ids.getOrPut(BookIdentityKey.of(book.title, book.author, book.format)) { book.id }
        }
        return ids
    }

    /** The library as the planner needs it; the counts are the dialog's "records wiped". */
    private suspend fun snapshot(): LibraryReadingSnapshot = LibraryReadingSnapshot(
        books = dao.allBooks().map { book ->
            CurrentLibraryBook(id = book.id, title = book.title, author = book.author, format = book.format)
        },
        bookmarkCount = dao.bookmarkCount(),
        annotationCount = dao.annotationCount(),
    )
}
