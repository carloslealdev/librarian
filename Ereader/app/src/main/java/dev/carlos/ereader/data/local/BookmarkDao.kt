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
     * Nothing in T6 calls this: it belongs to the M6 "delete a book" flow, which owns the decision to
     * take a book's bookmarks with it (TODO(M6) in [BookmarkEntity]). It exists here — rather than
     * being written later — so that the cascade has one obvious, already-reviewed statement to call,
     * next to the table it touches.
     */
    @Query("DELETE FROM bookmarks WHERE bookId = :bookId")
    abstract suspend fun deleteForBook(bookId: String)
}
