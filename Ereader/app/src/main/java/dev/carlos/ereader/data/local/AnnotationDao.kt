package dev.carlos.ereader.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Annotations of the EPUB reader: highlights and notes (M6/T10, S10/R19).
 *
 * WHY the queries have no `ORDER BY`: the display order ("newest first, ties on the id") is a UI rule
 * and lives with the sheet that draws it, where a JVM test pins it — the bookmarks contract
 * ([BookmarkDao]). Two copies of the rule — one in SQL, one in Kotlin — is how a list starts disagreeing
 * with itself after a refactor.
 *
 * WHY there *is* an update here although bookmarks have none: a note is editable text (S10: "editable
 * later"), while a bookmark's place has no content of its own. Re-creating the row to change a note
 * would lose its id — the thing the sheet holds to delete or jump to that same annotation.
 */
@Dao
abstract class AnnotationDao {

    /**
     * The book's annotations, re-emitted whenever the table changes.
     *
     * A Flow (and not a `suspend fun`) for the same reason as [BookmarkDao.observeForBook]: the sheet
     * has to follow a deletion or a note edit without the reader reloading anything, and the drawn
     * highlights have to appear as soon as the row lands.
     */
    @Query("SELECT * FROM annotations WHERE bookId = :bookId")
    abstract fun observeForBook(bookId: String): Flow<List<AnnotationEntity>>

    /** @return the generated id of the new row. */
    @Insert
    abstract suspend fun insert(annotation: AnnotationEntity): Long

    /**
     * Stores [note] on the annotation with [id], or clears it when [note] is null.
     *
     * WHY the whole note and not an editor model: the sheet saves what the user typed when they confirm,
     * so one statement per confirmation keeps "the last confirmed text is the stored text" true, and a
     * null is how a note becomes a pure highlight again. A row that is already gone is not an error.
     */
    @Query("UPDATE annotations SET note = :note WHERE id = :id")
    abstract suspend fun updateNote(id: Long, note: String?)

    /** Deletes the annotation with [id]. A row that is already gone is not an error. */
    @Query("DELETE FROM annotations WHERE id = :id")
    abstract suspend fun delete(id: Long)

    /**
     * Deletes every annotation of [bookId].
     *
     * Called by the cascade that owns a book's whole lifetime: `BookRepository.deleteBook` (M6/T15, S14, inside
     * the same transaction that removes the `books` row) — the same call the bookmark twin makes
     * ([BookmarkDao.deleteForBook]). It sits next to the table it touches for the same reason: one place to look
     * when the question is "who deletes annotations?".
     *
     * WHY not a chunked variant like [BookDao.deleteByIds]: one statement binds one variable (the book id), so
     * there is no bound-variable ceiling to work around. Several books at once go through [deleteForBooks]
     * (M6/T16, FIX 1).
     */
    @Query("DELETE FROM annotations WHERE bookId = :bookId")
    abstract suspend fun deleteForBook(bookId: String)

    /**
     * Deletes every annotation of every book in [bookIds] (M6/T16, FIX 1).
     *
     * WHY it is `abstract` and not a body with the `@Query` on top: Room 2.8.5 only generates SQL for **abstract**
     * query functions (verified in T15 against the generated `BookDao_Impl`); a concrete `@Query` function emits
     * no SQL at all. So the statement lives in the abstract primitive below and the chunking lives in
     * [deleteForBooks], exactly like `BookDao.deleteByIds` + `BookDao.deleteStale`.
     *
     * The caller passes a POSITIVE list of book ids. Chunking a `NOT IN` list would delete the complement of every
     * chunk — i.e. every annotation in the table.
     */
    @Query("DELETE FROM annotations WHERE bookId IN (:bookIds)")
    abstract suspend fun deleteForBookIds(bookIds: List<String>)

    /**
     * Deletes every annotation of the books a rescan removed from the library (M6/T16, FIX 1).
     *
     * The exact twin of [BookmarkDao.deleteForBooks]: one chunked statement per table instead of one statement per
     * disappeared book, chunked by [BookDao.DELETE_CHUNK_SIZE] because this statement binds one variable per book
     * id and SQLite's ceiling is 999. An empty [bookIds] sends nothing at all.
     */
    open suspend fun deleteForBooks(bookIds: Collection<String>) {
        bookIds.chunked(BookDao.DELETE_CHUNK_SIZE).forEach { chunk -> deleteForBookIds(chunk) }
    }
}
