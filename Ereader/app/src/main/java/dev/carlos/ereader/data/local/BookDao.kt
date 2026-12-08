package dev.carlos.ereader.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * One row of the reading-status projection: the book id and its stored override (M6/T9, S9/R9).
 *
 * WHY a projection and not the whole [BookEntity]: the library needs *only* this column to decide what
 * the card's status label says, so reading it alone keeps that query off every other column and makes
 * the contract obvious at the call site. `readingStatus` is the raw stored TEXT — parsing it is
 * `ReadingStatusRules.overrideFromStored`'s job, not SQL's.
 */
data class BookReadingStatusRow(
    val id: String,
    val readingStatus: String?,
)

@Dao
abstract class BookDao {

    @Query("SELECT * FROM books ORDER BY title COLLATE NOCASE ASC")
    abstract fun observeAll(): Flow<List<BookEntity>>

    /**
     * Every stored row, used only to preserve reading state across a rescan.
     *
     * Why the whole table and not `WHERE id IN (:ids)`: a large library would hit SQLite's
     * 999 bound-variable limit, and the map lookup that follows is cheaper than chunking.
     */
    @Query("SELECT * FROM books")
    abstract suspend fun allBooks(): List<BookEntity>

    @Upsert
    abstract suspend fun upsertAll(books: List<BookEntity>)

    /**
     * Persists where the user is in one book (M3/T4, PRD R13): the resume page plus the two columns
     * derived from it, so the library can show progress without opening the file again.
     *
     * Why a column UPDATE and not an upsert of the whole entity: the row already exists (it is being
     * read) and the reader only knows reading state. Writing a full entity from the reader would let
     * stale metadata from the screen overwrite what a concurrent rescan just discovered (S4).
     *
     * Why [lastOpenedEpochDay] is non-null here although the column is nullable: a write only happens
     * while the user is reading the book, which is exactly when there *is* a last-opened day.
     */
    @Query(
        "UPDATE books SET lastPage = :lastPage, progressPercent = :progressPercent, " +
            "lastOpenedEpochDay = :lastOpenedEpochDay WHERE id = :bookId",
    )
    abstract suspend fun updateReadingPosition(
        bookId: String,
        lastPage: Int,
        progressPercent: Int,
        lastOpenedEpochDay: Long,
    )

    /**
     * Persists where the user is in one EPUB (M4/T3, PRD R13): the Readium locator blob plus the two
     * columns derived from it, so the library can show progress without re-opening the file.
     *
     * Why a sibling of [updateReadingPosition] instead of one wider query: the two formats do not
     * share a resume measure. A single `UPDATE` would have to write a `lastPage` for EPUBs (there is
     * none — reflowable text has no pages) and a `locator` for PDFs (there is none either). One
     * statement per format keeps both columns honest and makes a null locator impossible to write by
     * accident. Ordering across the two is still guaranteed by the repository's single write queue.
     */
    @Query(
        "UPDATE books SET locator = :locator, progressPercent = :progressPercent, " +
            "lastOpenedEpochDay = :lastOpenedEpochDay WHERE id = :bookId",
    )
    abstract suspend fun updateEpubPosition(
        bookId: String,
        locator: String,
        progressPercent: Int,
        lastOpenedEpochDay: Long,
    )

    /**
     * Persists the anti-spoiler mask height of one book (M5/T3, S3, PRD R23).
     *
     * A sibling of the position updates rather than part of them: the height is independent state
     * (it does not move with the reading position), it changes only when the user drags the mask,
     * and a position save must never write it — null stays "never adjusted" until the user actually
     * adjusts.
     */
    @Query("UPDATE books SET spoilerHeightFraction = :heightFraction WHERE id = :bookId")
    abstract suspend fun updateSpoilerHeight(bookId: String, heightFraction: Float)

    /**
     * Stores or clears the reading-status override of one book (M6/T9, S9, PRD R9).
     *
     * A separate statement, not part of any position update: the status is independent user state — it
     * does not move with the reading position, it changes only when the user picks it from the card's
     * menu, and no position save may write it (a position save that also wrote the status would clear a
     * manual choice the moment the user turned a page).
     *
     * [readingStatus] is the [dev.carlos.ereader.data.ReadingStatus] name or null for "auto": passing
     * null is how the UI clears the override, so the derived status applies again.
     */
    @Query("UPDATE books SET readingStatus = :readingStatus WHERE id = :bookId")
    abstract suspend fun updateReadingStatus(bookId: String, readingStatus: String?)

    /**
     * Every book's stored reading-status override, raw (M6/T9, S9).
     *
     * WHY its own query instead of reusing [observeAll]: the library already observes the whole table for
     * its metadata, and folding this column into that flow would mean changing the UI model every
     * reader consumes. One narrow query keeps the status observable on its own, and the value is parsed
     * where the rules live (the repository), never in SQL.
     */
    @Query("SELECT id, readingStatus FROM books")
    abstract fun observeReadingStatuses(): Flow<List<BookReadingStatusRow>>

    @Query("DELETE FROM books WHERE id NOT IN (:keepIds)")
    abstract suspend fun deleteMissing(keepIds: List<String>)

    @Query("DELETE FROM books")
    abstract suspend fun clearAll()

    /**
     * Atomically replaces the library with the scan result: found books are upserted, books whose
     * files disappeared from the folder are removed. A transaction is required so readers never
     * observe a half-updated library.
     *
     * Reading state survives the replace (S4): rows that already exist with the same [BookEntity.id]
     * are read first and merged by [mergeReadingState], so a rescan refreshes metadata without
     * resetting progress, last-opened day, resume page, EPUB locator or "added" day. The read and the
     * write must live in the same transaction, otherwise a concurrent rescan could merge against a
     * stale row.
     *
     * Bookmarks survive it because this function only ever touches `books` (M4/T6, S6): they live in
     * their own table keyed by the same stable book id (`BookmarkDao`), so a rescan — which reads and
     * writes *books* rows only — cannot reach them. That is a property of this statement list, not an
     * accident of the merge: no `DELETE FROM bookmarks` may ever be added here, and a book that
     * disappears from the folder keeps its rows until M6 owns the cascade.
     */
    @Transaction
    open suspend fun replaceAll(books: List<BookEntity>) {
        if (books.isEmpty()) {
            clearAll()
        } else {
            val existingById = allBooks().associateBy { it.id }
            upsertAll(books.map { mergeReadingState(it, existingById[it.id]) })
            deleteMissing(books.map { it.id })
        }
    }
}
