package dev.carlos.ereader.data.backup

import dev.carlos.ereader.data.ReadingStatusRules
import dev.carlos.ereader.data.local.BackupRestoreDao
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
class ReadingBackupService(private val dao: BackupRestoreDao) {

    /**
     * The JSON export of the whole library's reading state, for [todayEpochDay] as its export day.
     *
     * Scope = S11 rule 1: reading progress (progress, resume page, EPUB locator, last-opened day), the
     * reading-status override, bookmarks and annotations. The books themselves live in the SAF folder and are
     * re-scanned, so the document references each book by (title, author, format) and carries no URI.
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

        val backup = ReadingBackup(
            exportedAtEpochDay = todayEpochDay,
            books = dao.allBooks()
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
        )
        return BackupJson.encode(backup)
    }

    /**
     * Decodes a picked backup file into a ready-to-confirm plan, or the reason it cannot be used (S11 rule 2).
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
     * Executes the replace-all (S11 rule 3) — only ever called after the user confirmed the previewed plan.
     *
     * @return what the transaction actually did, for the "N restored, M skipped" report.
     */
    suspend fun restore(backup: ReadingBackup): RestorePlan = dao.replaceAllReadingData(backup)

    /** The library as the planner needs it; the counts are the dialog's "records wiped". */
    private suspend fun snapshot(): LibraryReadingSnapshot = LibraryReadingSnapshot(
        books = dao.allBooks().map { book ->
            CurrentLibraryBook(id = book.id, title = book.title, author = book.author, format = book.format)
        },
        bookmarkCount = dao.bookmarkCount(),
        annotationCount = dao.annotationCount(),
    )
}
