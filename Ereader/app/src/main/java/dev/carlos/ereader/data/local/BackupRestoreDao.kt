package dev.carlos.ereader.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import dev.carlos.ereader.data.backup.BackupBookReading
import dev.carlos.ereader.data.backup.CurrentLibraryBook
import dev.carlos.ereader.data.backup.LibraryReadingSnapshot
import dev.carlos.ereader.data.backup.ReadingBackup
import dev.carlos.ereader.data.backup.ReadingRestorePlanner
import dev.carlos.ereader.data.backup.RestorePlan

/**
 * The replace-all restore statements (M6/T11, S11 rule 3), as the constants the DAO executes.
 *
 * WHY constants instead of inline `@Query` strings: the same SQL has to be proven against a real SQLite
 * engine (`RestoreRealSqliteProbeTest`), and a probe that restates the statements proves the probe. Room
 * accepts a `const val` in `@Query`, so the annotation, the engine and the tripwire in
 * `LibraryBackupContractTest` all point at one string.
 *
 * WHAT the reset writes, exactly: the five reading-data columns S11 names — progress, resume page, EPUB
 * locator, last-opened day and the manual status override — to the values a never-opened book has. It
 * deliberately leaves `spoilerHeightFraction` alone: the anti-spoiler mask height (M5/T3) is a per-book
 * display preference, not reading data, and S11's scope list does not include it. Everything the scanner
 * owns (uri, title, author, language, format, size, cover, supported, addedAtEpochDay) is untouched for the
 * same reason.
 *
 * WHY every book is reset in ONE statement instead of looping: one statement is one order (all resets happen
 * before any backup value is applied), and it cannot accidentally skip a book.
 */
object RestoreSql {
    const val RESET_ALL_BOOK_READING =
        "UPDATE books SET progressPercent = 0, lastPage = 0, locator = NULL, " +
            "lastOpenedEpochDay = NULL, readingStatus = NULL"

    const val DELETE_ALL_BOOKMARKS = "DELETE FROM bookmarks"

    const val DELETE_ALL_ANNOTATIONS = "DELETE FROM annotations"

    const val APPLY_BOOK_READING =
        "UPDATE books SET progressPercent = :progressPercent, lastPage = :lastPage, locator = :locator, " +
            "lastOpenedEpochDay = :lastOpenedEpochDay, readingStatus = :readingStatus WHERE id = :bookId"
}

/**
 * Backup and restore of the reading data (M6/T11, S11/R29 "Backup/restore of reading data (export/import
 * JSON)" — the user's decision: "Reemplazo total").
 *
 * WHY its own DAO instead of more methods on [BookDao]: this table mix is the one place in the app that
 * rewrites `books`, `bookmarks` and `annotations` together, and the library DAO's contract ("scan results
 * and reading positions, only the books table") is a review property its migration tripwires depend on. Here
 * the whole-table wipes are the point, so they get a file of their own where that is the *expected* reader
 * reaction rather than a surprise.
 *
 * No schema change comes with this: S11 reads and writes the existing v7 tables only.
 */
@Dao
abstract class BackupRestoreDao {

    /** Every book, used only by the export (the whole row: the backup carries every reading column). */
    @Query("SELECT * FROM books")
    abstract suspend fun allBooks(): List<BookEntity>

    /**
     * Every bookmark row, used only by the export.
     *
     * A whole-table read and not a per-book loop: one query for a 1,000-book library, and the export groups
     * the rows by `bookId` in memory (the `BookDao.allBooks` bound-variable reasoning).
     */
    @Query("SELECT * FROM bookmarks")
    abstract suspend fun allBookmarks(): List<BookmarkEntity>

    /** Every annotation row, used only by the export (same reasoning as [allBookmarks]). */
    @Query("SELECT * FROM annotations")
    abstract suspend fun allAnnotations(): List<AnnotationEntity>

    /** How many bookmark rows a restore would wipe — the confirmation dialog's number, read from SQL. */
    @Query("SELECT COUNT(*) FROM bookmarks")
    abstract suspend fun bookmarkCount(): Int

    /** How many annotation rows a restore would wipe (same reasoning as [bookmarkCount]). */
    @Query("SELECT COUNT(*) FROM annotations")
    abstract suspend fun annotationCount(): Int

    /** Step 1 of the replace-all: every current book's reading data back to its defaults. */
    @Query(RestoreSql.RESET_ALL_BOOK_READING)
    abstract suspend fun resetAllBookReadingData()

    /** Step 2 of the replace-all: every bookmark row, because a restore replaces the list, not rows in it. */
    @Query(RestoreSql.DELETE_ALL_BOOKMARKS)
    abstract suspend fun deleteAllBookmarks()

    /** Step 2 of the replace-all, for annotations. */
    @Query(RestoreSql.DELETE_ALL_ANNOTATIONS)
    abstract suspend fun deleteAllAnnotations()

    /** Step 3 of the replace-all: one matched book's reading data, as the backup recorded it. */
    @Query(RestoreSql.APPLY_BOOK_READING)
    abstract suspend fun applyBookReading(
        bookId: String,
        progressPercent: Int,
        lastPage: Int,
        locator: String?,
        lastOpenedEpochDay: Long?,
        readingStatus: String?,
    )

    /** Step 3 of the replace-all, rows this time: the matched books' bookmarks, re-keyed to the book id. */
    @Insert
    abstract suspend fun insertBookmarks(bookmarks: List<BookmarkEntity>)

    /** Step 3 of the replace-all, for annotations (same reasoning as [insertBookmarks]). */
    @Insert
    abstract suspend fun insertAnnotations(annotations: List<AnnotationEntity>)

    /**
     * The replace-all in ONE transaction (S11 rule 3), returning what it actually did.
     *
     * The order is the rule: reset every current book, wipe both lists, then apply the backup. Applying
     * first and wiping after would load the backup and delete it again.
     *
     * WHY the plan is computed *here*, inside the transaction, and not handed in from the confirmation
     * dialog: between the dialog and the confirm the library can change (a rescan adds or drops a book), and
     * the plan is then a statement about a library that no longer exists. Computing it inside the
     * transaction makes the applied plan the truth; the dialog's counts are the same rule applied to the same
     * tables a moment earlier, and are reported back only as what was applied.
     *
     * WHY the whole thing is one transaction: the destructive half runs first, so a failure in the middle (a
     * row the tables refuse) would otherwise leave the user with their reading data wiped and nothing loaded.
     * Room rolls the lot back and the data is exactly as it was.
     *
     * @return the plan that was executed, for the "N restored, M skipped" report.
     */
    @Transaction
    open suspend fun replaceAllReadingData(backup: ReadingBackup): RestorePlan {
        val plan = ReadingRestorePlanner.plan(
            snapshot = LibraryReadingSnapshot(
                books = allBooks().map { book ->
                    CurrentLibraryBook(id = book.id, title = book.title, author = book.author, format = book.format)
                },
                bookmarkCount = bookmarkCount(),
                annotationCount = annotationCount(),
            ),
            backup = backup,
        )

        resetAllBookReadingData()
        deleteAllBookmarks()
        deleteAllAnnotations()

        val bookmarks = mutableListOf<BookmarkEntity>()
        val annotations = mutableListOf<AnnotationEntity>()
        plan.matches.forEach { match ->
            val entry: BackupBookReading = match.backup
            applyBookReading(
                bookId = match.bookId,
                progressPercent = entry.progressPercent,
                lastPage = entry.lastPage,
                locator = entry.locator,
                lastOpenedEpochDay = entry.lastOpenedEpochDay,
                readingStatus = entry.readingStatus,
            )
            entry.bookmarks.forEach { bookmark ->
                bookmarks += BookmarkEntity(
                    bookId = match.bookId,
                    locator = bookmark.locator,
                    label = bookmark.label,
                    createdAtEpochDay = bookmark.createdAtEpochDay,
                )
            }
            entry.annotations.forEach { annotation ->
                annotations += AnnotationEntity(
                    bookId = match.bookId,
                    locator = annotation.locator,
                    selectedText = annotation.selectedText,
                    // A blank note is a pure highlight: the same normalization the reader's own save applies
                    // (M6/T10a), so "the user typed nothing" cannot become a third state.
                    note = annotation.note?.takeIf { it.isNotBlank() },
                    createdAtEpochDay = annotation.createdAtEpochDay,
                )
            }
        }
        // Only when there is something to insert: an empty @Insert list is a no-op, but skipping it keeps
        // the statement sequence identical to the plan ("a book with no bookmarks writes no bookmark rows").
        if (bookmarks.isNotEmpty()) insertBookmarks(bookmarks)
        if (annotations.isNotEmpty()) insertAnnotations(annotations)

        return plan
    }
}
