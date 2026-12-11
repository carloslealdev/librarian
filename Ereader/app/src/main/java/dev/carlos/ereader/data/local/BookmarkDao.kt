package dev.carlos.ereader.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Bookmarks of the EPUB reader (M4/T6, S6/R16).
 *
 * WHY the queries have no `ORDER BY`: the display order ("newest first, ties on the id") is a UI rule
 * and lives in `EpubBookmarks.newestFirst`, where a JVM test pins it. Two copies of the rule — one in
 * SQL, one in Kotlin — is how a list starts disagreeing with itself after a refactor.
 *
 * WHY there is no update: a bookmark has nothing to edit. Changing the place means making a new one,
 * which is also why the toggle's second tap deletes instead of rewriting.
 */
@Dao
abstract class BookmarkDao {

    /**
     * The book's bookmarks, re-emitted whenever the table changes.
     *
     * A Flow (and not a `suspend fun`) because the toggle's icon state and the sheet both have to
     * follow a deletion: the reader deletes a row, and the icon has to stop looking "bookmarked"
     * without the screen reloading anything.
     */
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId")
    abstract fun observeForBook(bookId: String): Flow<List<BookmarkEntity>>

    /** @return the generated id of the new row. */
    @Insert
    abstract suspend fun insert(bookmark: BookmarkEntity): Long

    /** Deletes the bookmark with [id]. A row that is already gone is not an error. */
    @Query("DELETE FROM bookmarks WHERE id = :id")
    abstract suspend fun delete(id: Long)

    /**
     * Deletes every bookmark of [bookId].
     *
     * Called by the cascade that owns a book's whole lifetime: `BookRepository.deleteBook` (M6/T15, S14, inside
     * the same transaction that removes the `books` row). It exists here, next to the table it touches, so the
     * cascade has one obvious, already-reviewed statement to call — and one place to look when the question is
     * "who deletes bookmarks?".
     *
     * WHY not a chunked variant like [BookDao.deleteByIds]: one statement binds one variable (the book id), so
     * there is no SQLite bound-variable ceiling to work around. Several books at once go through [deleteForBooks]
     * (M6/T16, FIX 1), which binds one variable per book and therefore *does* chunk.
     */
    @Query("DELETE FROM bookmarks WHERE bookId = :bookId")
    abstract suspend fun deleteForBook(bookId: String)

    /**
     * Deletes every bookmark of every book in [bookIds] (M6/T16, FIX 1).
     *
     * WHY it is `abstract` and not a body with the `@Query` on top: Room 2.8.5 only generates SQL for **abstract**
     * query functions (verified in T15 against the generated `BookDao_Impl`); a concrete `@Query` function emits
     * no SQL at all. So the statement lives in the abstract primitive below and the chunking lives in
     * [deleteForBooks], exactly like `BookDao.deleteByIds` + `BookDao.deleteStale`.
     *
     * The caller passes a POSITIVE list of book ids. Chunking a `NOT IN` list would delete the complement of every
     * chunk — i.e. every bookmark in the table.
     */
    @Query("DELETE FROM bookmarks WHERE bookId IN (:bookIds)")
    abstract suspend fun deleteForBookIds(bookIds: List<String>)

    /**
     * Deletes every bookmark of the books a rescan or a delete removed from the library (M6/T16, FIX 1).
     *
     * WHY this exists next to [deleteForBook]: the rescan cascade used to call [deleteForBook] once per disappeared
     * book and per table — 2,400 statements (248 ms in memory) to empty a 1,200-book library, and the cost grew
     * with the library. One chunked statement per table makes it a constant.
     *
     * The chunk size is [BookDao.DELETE_CHUNK_SIZE], not a second constant: this statement binds one variable per
     * book id, so it has the same 999-variable ceiling the books delete has, and the same margin covers both.
     *
     * An empty [bookIds] sends nothing at all: `DELETE ... IN ()` is invalid SQL, and a rescan that kept every book
     * must not touch this table.
     */
    open suspend fun deleteForBooks(bookIds: Collection<String>) {
        bookIds.chunked(BookDao.DELETE_CHUNK_SIZE).forEach { chunk -> deleteForBookIds(chunk) }
    }
}
