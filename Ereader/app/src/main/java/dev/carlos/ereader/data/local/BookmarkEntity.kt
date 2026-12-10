package dev.carlos.ereader.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One bookmark in one book (M4/T6, spec S6 / PRD R16 "Bookmarks", PRD R25: backed by Room).
 *
 * WHY a separate table and not a column on `books`: a bookmark is a *list* per book, and reading
 * state (progress, resume position) is a single value per book. Squeezing a list into a column would
 * mean a JSON array in SQL, with no way to delete a single row, and it would put the bookmark list on
 * the same row that [BookDao.replaceAll] rewrites on every rescan.
 *
 * WHY bookmarks survive a rescan by design: the scan only ever replaces rows of `books` (see
 * [BookDao.replaceAll]). This table is keyed by [bookId] — the same stable hash of the file's SAF URI
 * that [BookEntity.id] uses — so a rescan that refreshes a book's title leaves its bookmarks alone.
 */
@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    /** Room hands out the id: a bookmark is created by tapping "bookmark", not by any business key. */
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /**
     * The book this bookmark belongs to: [BookEntity.id], the stable hash of the file's SAF URI.
     *
     * The cascade is owned by [dev.carlos.ereader.data.BookRepository.deleteBook] and by its `replaceAll`
     * counterpart (M6/T15, S14): deleting a book, or a rescan that finds its file gone, calls
     * [BookmarkDao.deleteForBook] inside the same transaction that removes the `books` row. Before T15 the
     * rows of a removed book stayed here (harmless — nothing listed them, because nothing opens that book
     * again) rather than being deleted by a scan that only knows about files.
     *
     * Deliberately *not* a foreign key: Room would then need `onDelete = CASCADE` to be honest about
     * book deletion, which is owned in Kotlin by the repository (M6/T15, S14) inside one database
     * transaction that also spans the sibling tables. A plain column keeps this migration (v3 -> v4) one
     * additive `CREATE TABLE` with no rebuild of `books`.
     */
    val bookId: String,
    /**
     * The position, as Readium `Locator` JSON — the same shape `books.locator` stores (M4/T3, S2).
     *
     * WHY the library's own serialization again: a bookmark is a position in reflowable text, and the
     * only value that survives a change of font size or screen width is the text-relative one. It is
     * also exactly what a tap needs to navigate, so no position is re-derived from the label.
     */
    val locator: String,
    /**
     * What the row says: the chapter title, the text at that place, or the file name
     * (see `EpubBookmarks.label`).
     *
     * Stored rather than derived on read because deriving it needs the publication opened (the TOC)
     * and the bookmark list is shown from the reader of a book that may not be the one being read.
     * An empty string is possible for a place with nothing to name it; the sheet prints its own
     * fallback instead of a blank row.
     */
    val label: String,
    /**
     * The day the bookmark was made, in epoch days — the same measure `books.lastOpenedEpochDay` and
     * `books.addedAtEpochDay` use.
     *
     * WHY a day and not a timestamp: the list is ordered by "most recently added", and a day is all
     * that ordering needs (the row id breaks ties). Storing epoch days keeps every date column in the
     * database comparable and readable in a schema dump.
     */
    val createdAtEpochDay: Long,
)
