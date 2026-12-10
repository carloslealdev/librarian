package dev.carlos.ereader.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One annotation in one book (M6/T10, spec S10 / PRD R19 "Highlights + notes, exportable").
 *
 * One table for both shapes S10 describes: a **highlight** is a row with `note = null`, and a **note**
 * is the same row plus free text. Two tables would duplicate the locator and the selected text, and
 * "add a note to this highlight" would become a move between tables instead of one column update.
 *
 * WHY a separate table and not a column on `books`: an annotation is a *list* per book, and reading
 * state (progress, resume position) is a single value per book. Squeezing a list into a column would
 * mean a JSON array in SQL, with no way to delete a single row, and it would put the annotation list on
 * the same row that [BookDao.replaceAll] rewrites on every rescan.
 *
 * WHY annotations survive a rescan by design: the scan only ever replaces rows of `books` (see
 * [BookDao.replaceAll]). This table is keyed by [bookId] — the same stable hash of the file's SAF URI
 * that [BookEntity.id] uses — so a rescan that refreshes a book's title leaves its annotations alone.
 */
@Entity(tableName = "annotations")
data class AnnotationEntity(
    /** Room hands out the id: an annotation is created by selecting text, not by any business key. */
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /**
     * The book this annotation belongs to: [BookEntity.id], the stable hash of the file's SAF URI.
     *
     * The cascade is owned by [dev.carlos.ereader.data.BookRepository.deleteBook] and by its `replaceAll`
     * counterpart (M6/T15, S14), exactly like the bookmarks cascade in [BookmarkEntity]: both per-book
     * deletes run inside the same database transaction that removes the `books` row. Before T15 the rows of
     * a removed book stayed here — harmless, because nothing lists them (an annotation can only be reached
     * through the reader's sheet of the book it belongs to).
     *
     * Deliberately *not* a foreign key, the same reasoning as [BookmarkEntity]: Room would then need
     * `onDelete = CASCADE` to be honest about book deletion, which is owned in Kotlin by the repository
     * inside a transaction that spans the sibling tables, and a plain column keeps this migration (v6 ->
     * v7) one additive `CREATE TABLE` with no rebuild of `books`. The statement the cascade calls is
     * [AnnotationDao.deleteForBook].
     */
    val bookId: String,
    /**
     * The annotated range, as Readium `Locator` JSON — the same shape `books.locator` and
     * `bookmarks.locator` store (M4/T3, S2; M4/T6, S6).
     *
     * WHY the library's own serialization again: a selection is a range in reflowable text, and the only
     * value that survives a change of font size, margins or screen width is the text-relative one
     * (Readium rebuilds its decoration location from this locator — verified against the 3.4.0 AARs,
     * M6/L22 — so the same JSON that resumes reading also re-draws the highlight).
     *
     * Stored as TEXT and decoded where it is drawn: a row whose JSON a future build cannot parse is
     * dropped by the reader (the bookmarks precedent) instead of crashing it.
     */
    val locator: String,
    /**
     * The text the user selected, kept verbatim.
     *
     * Stored rather than re-extracted from the publication because the sheet and the export (S10) print
     * the quote without opening the book, and because re-extracting would need the locator to still
     * resolve — which a changed or replaced book file breaks. It is also what makes an annotation
     * readable when the file is gone.
     */
    val selectedText: String,
    /**
     * The user's free text, or NULL for a pure highlight.
     *
     * WHY nullable and not an empty string: S10's two actions ("Highlight" and "Note") store the same
     * row, so "no note" has to be a real state — the decoration tint and the export branch on it, and a
     * cleared note has to come back to being a highlight. An empty string would make "highlight" and
     * "note the user emptied" indistinguishable forever.
     */
    val note: String?,
    /**
     * The day the annotation was made, in epoch days — the same measure `books.lastOpenedEpochDay`,
     * `books.addedAtEpochDay` and `bookmarks.createdAtEpochDay` use.
     *
     * WHY a day and not a timestamp: the sheet is ordered by "most recently made" and a day is all that
     * ordering needs (the row id breaks ties, exactly like bookmarks). Storing epoch days keeps every
     * date column in the database comparable and readable in a schema dump.
     */
    val createdAtEpochDay: Long,
)
