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
     * the same transaction that removes the `books` row) and `BookRepository.replaceAll` for the books a rescan
     * finds missing. It exists here, next to the table it touches, so the cascade has one obvious, already-reviewed
     * statement to call — and one place to look when the question is "who deletes bookmarks?".
     *
     * WHY not a chunked variant like [BookDao.deleteByIds]: one statement binds one variable (the book id), so
     * there is no SQLite bound-variable ceiling to work around.
     */
    @Query("DELETE FROM bookmarks WHERE bookId = :bookId")
    abstract suspend fun deleteForBook(bookId: String)
}
