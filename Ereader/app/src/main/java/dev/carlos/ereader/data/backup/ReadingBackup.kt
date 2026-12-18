package dev.carlos.ereader.data.backup

/**
 * The reading data of one book, as a backup file carries it (M6/T11, S11/R29 "Backup/restore of reading
 * data (export/import JSON)").
 *
 * WHY a book is identified by (title, author, format) and not by its id or URI: both are device-specific
 * (the id is a hash of the SAF URI, the URI is the folder grant of *this* phone), while the reading data is
 * the user's, not the device's. Titles, authors and the format come from the file metadata, so the same
 * book found in another folder — or on another phone — keeps its identity. [ReadingRestorePlanner] is the
 * one place that comparison happens.
 *
 * WHY the resume measures are both present and nullable, exactly like the `books` row: a PDF resumes by
 * page, an EPUB by a Readium `Locator`, and null means "never opened" (a real state, different from "at
 * the beginning"). Writing a page for an EPUB or a locator for a PDF would fabricate a position the
 * reader cannot use.
 *
 * [readingStatus] is the stored override's name or null for "auto" — the same wire format the column
 * uses, validated by the codec so an unknown name can never reach the database.
 */
data class BackupBookReading(
    val title: String,
    val author: String,
    val format: String,
    val progressPercent: Int,
    val lastPage: Int,
    val locator: String?,
    val lastOpenedEpochDay: Long?,
    val readingStatus: String?,
    val bookmarks: List<BackupBookmark>,
    val annotations: List<BackupAnnotation>,
)

/**
 * One saved place (S6/R16), without its row id: the id is this device's, and a restored bookmark is a new
 * row of the current book. [locator] is Readium `Locator` JSON, the same blob the table stores.
 */
data class BackupBookmark(
    val locator: String,
    val label: String,
    val createdAtEpochDay: Long,
)

/**
 * One highlight (S10/R19), without its row id for the same reason. [note] null is a pure highlight; the
 * database mapping normalizes a blank note to null as well (the T10a rule), so "the user typed nothing"
 * and "there is no note" stay one state.
 */
data class BackupAnnotation(
    val locator: String,
    val selectedText: String,
    val note: String?,
    val createdAtEpochDay: Long,
)

/**
 * One book on a backed-up shelf (M9/T2, S7).
 *
 * WHY the book is named by (title, author, format) and carries no id: the same identity the reading data
 * already uses ([BackupBookReading]), because `books.id` is a hash of *this* phone's SAF URI and a backup
 * that referenced it could not find the same book in another folder or on another device. The restore
 * resolves the triple against the current library and skips a link whose book is not there.
 *
 * WHY [displayMode] is a plain string and not the enum: it is the stored wire value
 * (`ShelfDisplayMode` name), validated on the way in by `ShelfDisplayModeRules.fromStored` — an unknown
 * value from another build or a hand-edited file falls back to the stable book-id-derived default instead
 * of making the whole file unreadable.
 */
data class BackupShelfBook(
    val title: String,
    val author: String,
    val format: String,
    val displayMode: String,
)

/**
 * One user-created shelf (M9/T2, S7): its name, its preset palette key and its book links in shelf order.
 *
 * WHY [createdAtEpochDay] travels too: the shelf list is ordered by creation day then id (`ShelfDao.observeAll`),
 * so a restore that invented "today" for every shelf would silently rearrange the user's bookcase. The ids
 * themselves are not exported — they are rows of this device, and a restored shelf is a new row.
 *
 * WHY [paletteKey] is the stable key string ([dev.carlos.ereader.model.ShelfPalette.key]) and not a colour:
 * the same reason the table stores the key — the colours belong to the theme (M8), and an unknown key from a
 * newer build falls back to the default palette (`ShelfPaletteRules.fromStored`) instead of crashing.
 */
data class BackupShelf(
    val name: String,
    val paletteKey: String,
    val createdAtEpochDay: Long,
    val books: List<BackupShelfBook>,
)

/**
 * The whole backup document (S11 rule 1/2; shelves added by M9/T2, S7): one export day, one entry per book in
 * the library and one entry per shelf the user made.
 *
 * WHY every book is exported, including the ones never opened: the restore is a replace-all (S11), so the
 * file has to describe the whole reading state the user is going back to. Skipping untouched books would
 * make the file a description of *some* books, and "load exactly the backup contents" would then quietly
 * disagree with itself the first time a book was opened after the export.
 *
 * WHY [shelves] defaults to empty: a `VERSION = 1` file has no `shelves` key and decodes to no shelves (S7),
 * and a v1-shaped document keeps round-tripping through this model without a magic sentinel value.
 *
 * WHY the format tag and the version are not fields of this class: they are constants of the codec
 * ([BackupJson.FORMAT] / [BackupJson.VERSION]). Carrying them in the model would let a caller build a
 * "backup" that claims a version the codec cannot write.
 */
data class ReadingBackup(
    val exportedAtEpochDay: Long,
    val books: List<BackupBookReading>,
    val shelves: List<BackupShelf> = emptyList(),
)
