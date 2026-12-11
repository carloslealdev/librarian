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

    /**
     * Deletes exactly the rows named in [ids] (M6/T15, S14) — one positive list, never a complement.
     *
     * WHY the caller chunks instead of widening the statement: each id is a bound SQL variable, and SQLite
     * refuses a statement with more than 999 of them. [deleteMissing] therefore splits its work into
     * statements of [DELETE_CHUNK_SIZE] ids. Chunking a `NOT IN` list instead would delete everything a
     * chunk does not name, i.e. the whole library on the first chunk.
     *
     * WHY this is `abstract` and not a throwing default body (the shape used for DAO helpers that tests do
     * not need): Room only generates SQL for **abstract** query functions — verified against room-compiler
     * 2.8.5's own codegen, which emits no override at all for a concrete `@Query` function, so a default body
     * here would leave production throwing at the first rescan that has something to delete. Test fakes get
     * the loud default from `FakeBookDao` in the test sources instead, one level down from the contract.
     */
    @Query("DELETE FROM books WHERE id IN (:ids)")
    abstract suspend fun deleteByIds(ids: List<String>)

    /** Deletes the row with [id]; a row that is already gone is not an error (M6/T15, S14). */
    @Query("DELETE FROM books WHERE id = :id")
    abstract suspend fun deleteById(id: String)

    /**
     * Deletes the books that are in the table but not in [keepIds] — the "this file disappeared from the
     * folder" half of a rescan (M6/T15, S14/R26).
     *
     * WHY it reads the ids instead of issuing `DELETE ... WHERE id NOT IN (:keepIds)`: that single statement
     * binds one variable per kept book, and SQLite's ceiling is 999 — a library of 1,000+ books (PRD R26)
     * made every rescan throw. Reading the ids first and deleting the difference in positive chunks keeps
     * every statement small and cannot over-delete: a chunk names only ids that must go.
     *
     * WHY it reads the whole table itself: this is the public one-argument form of the rule, for a caller that does
     * **not** already hold the stored ids. A caller that just read them ([replaceAll]) must call [deleteStale]
     * instead — otherwise the same replace scans the table twice, which is what T16 measured and removed from the
     * rescan path.
     *
     * Honest status (M6/T16): the rescan now calls [deleteStale] directly, so this overload has NO production
     * caller today. It is kept — and covered by the 1,000-book boundary probes — as the documented single-argument
     * form of the same rule, so a future caller with only the keep set cannot reintroduce the 999-variable bug. It is
     * not a live path: do not assume the rescan goes through it.
     */
    open suspend fun deleteMissing(keepIds: List<String>) {
        deleteStale(knownIds = allBooks().map { it.id }, keepIds = keepIds)
    }

    /**
     * Deletes the ids in [knownIds] that are not in [keepIds] (M6/T16, FIX 2) — the ONE rule behind
     * [deleteMissing], taking the stored ids the caller already read.
     *
     * WHY it exists: [replaceAll] reads the whole table into `existingById` to merge reading state, so at that
     * point it holds exactly the set this difference needs. Re-reading it inside [deleteMissing] cost a second
     * full-table scan on every rescan (four scans of 1,200 rows per rescan instead of three), which the T16
     * harness measured and now pins.
     *
     * The difference is still computed in Kotlin and deleted as **positive** chunks of [DELETE_CHUNK_SIZE]: a
     * `NOT IN` statement binds one variable per kept book (the 999-variable bug T15 fixed) and a chunked
     * complement would delete everything a chunk does not name.
     */
    open suspend fun deleteStale(knownIds: Collection<String>, keepIds: Collection<String>) {
        val keep = keepIds.toSet()
        knownIds.filterNot { it in keep }.chunked(DELETE_CHUNK_SIZE).forEach { chunk -> deleteByIds(chunk) }
    }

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
     * accident of the merge: no `DELETE FROM bookmarks` may ever be added here. The cascade for a book that
     * disappeared is owned one level up, by `BookRepository.replaceAll` (M6/T15, S14), inside the same
     * database transaction — not here, where it could not reach the sibling tables transactionally via a DAO
     * annotation.
     *
     * The stale delete reuses the merge read instead of re-reading the table (M6/T16, FIX 2): [deleteStale] is
     * handed the ids `existingById` already holds, so a replace is three full-table scans (two of them owned by
     * the repository) instead of four.
     */
    @Transaction
    open suspend fun replaceAll(books: List<BookEntity>) {
        if (books.isEmpty()) {
            clearAll()
        } else {
            val existingById = allBooks().associateBy { it.id }
            upsertAll(books.map { mergeReadingState(it, existingById[it.id]) })
            deleteStale(knownIds = existingById.keys, keepIds = books.map { it.id })
        }
    }

    companion object {
        /**
         * How many ids one `DELETE ... WHERE id IN (...)` statement may carry (M6/T15, S14).
         *
         * 900 keeps a margin under SQLite's 999 bound-variable ceiling (`SQLITE_MAX_VARIABLE_NUMBER`), so the
         * chunking never depends on the engine's exact limit being what we think it is.
         *
         * Reused by [BookmarkDao.deleteForBooks] and [AnnotationDao.deleteForBooks] (M6/T16, FIX 1): the child
         * cascade binds one variable per disappeared book id, exactly like this delete, and a second constant
         * would be a second ceiling to keep in sync.
         */
        const val DELETE_CHUNK_SIZE: Int = 900
    }
}
