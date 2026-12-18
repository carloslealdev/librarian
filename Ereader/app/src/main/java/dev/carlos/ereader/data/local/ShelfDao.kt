package dev.carlos.ereader.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * One shelf–book join row with the book it points at (M9/T1, S3/S6).
 *
 * WHY a projection with [Embedded] instead of just the link entity: the shelf view needs the book's
 * metadata/cover and the link's mode in one read, and the join is where the visibility rule lives (an
 * `INNER JOIN` on `books` cannot return a book row that no longer exists — S3's no-phantom rule). The
 * link's own column is aliased to `linkDisplayMode` so it cannot collide with a future `books` column.
 */
data class ShelfBookLinkRow(
    @Embedded val book: BookEntity,
    val linkDisplayMode: String,
)

/**
 * Room access for user-created shelves and their links (M9/T1, S2/S3/S6/S8).
 *
 * WHY its own DAO next to [BookDao]/[BookmarkDao]/[AnnotationDao]: the library DAO's contract ("scan
 * results and reading positions, only the books table") is a review property its migration tripwires
 * depend on, and shelf writes never touch `books`. The foreign keys on [ShelfBookEntity] own the
 * cascade between the two new tables and `books`; this DAO only has to insert/update/delete the rows.
 *
 * WHY the shelf-books query is an `INNER JOIN`: it is the S3 visibility rule — a shelf lists the same
 * books the Library has (rows that exist in `books`), so a stale link for a vanished book can never
 * surface as a phantom entry. `ORDER BY shelf_books.id` keeps the shelf's standing order stable
 * (insertion order, independent of title sorting).
 */
@Dao
abstract class ShelfDao {

    /** Every shelf in creation order (epoch day, then id as a stable tie-break). */
    @Query("SELECT * FROM shelves ORDER BY createdAtEpochDay ASC, id ASC")
    abstract fun observeAll(): Flow<List<ShelfEntity>>

    /**
     * The visible books of one shelf, in link order, re-emitted whenever `shelves`, `shelf_books` or
     * `books` changes (Room's observed-table tracking follows the join).
     */
    @Query(
        "SELECT books.*, shelf_books.displayMode AS linkDisplayMode " +
            "FROM shelf_books INNER JOIN books ON books.id = shelf_books.bookId " +
            "WHERE shelf_books.shelfId = :shelfId " +
            "ORDER BY shelf_books.id ASC",
    )
    abstract fun observeBooksForShelf(shelfId: Long): Flow<List<ShelfBookLinkRow>>

    /**
     * Every shelf row, for the backup export (M9/T2, S7).
     *
     * A whole-table read in the same order [observeAll] lists shelves (creation day, then id), so two
     * exports of one library are byte-identical. No `Flow`: the export is a one-shot snapshot, not a
     * screen.
     */
    @Query("SELECT * FROM shelves ORDER BY createdAtEpochDay ASC, id ASC")
    abstract suspend fun allShelves(): List<ShelfEntity>

    /**
     * Every shelf–book link, for the backup export (M9/T2, S7), in shelf then link order.
     *
     * One query for the whole table instead of a per-shelf loop: the export groups the rows by `shelfId`
     * in memory, the same reasoning as `BackupRestoreDao.allBookmarks`.
     */
    @Query("SELECT * FROM shelf_books ORDER BY shelfId ASC, id ASC")
    abstract suspend fun allShelfBookLinks(): List<ShelfBookEntity>

    /**
     * Step 1 of the shelf restore (M9/T2, S7): drop every shelf, because a restore replaces the shelf list
     * rather than merging into it — the same replace-all policy the reading data follows.
     *
     * WHY no `DELETE FROM shelf_books` next to it: `shelf_books.shelfId` is a `ON DELETE CASCADE` foreign
     * key ([ShelfBookEntity]), so the links go with their shelf. Books, their progress, bookmarks and
     * annotations are untouched (S3).
     */
    @Query("DELETE FROM shelves")
    abstract suspend fun deleteAllShelves()

    /** @return the generated shelf id. */
    @Insert
    abstract suspend fun insertShelf(shelf: ShelfEntity): Long

    /** Renames one shelf; a shelf id that no longer exists is not an error. */
    @Query("UPDATE shelves SET name = :name WHERE id = :shelfId")
    abstract suspend fun renameShelf(shelfId: Long, name: String)

    /** Stores the stable palette key on one shelf; unknown ids are not an error. */
    @Query("UPDATE shelves SET paletteKey = :paletteKey WHERE id = :shelfId")
    abstract suspend fun updatePalette(shelfId: Long, paletteKey: String)

    /**
     * Deletes one shelf. Its `shelf_books` rows go by the [ShelfBookEntity] foreign-key cascade; the
     * books, their progress, bookmarks and annotations are never touched (S3).
     */
    @Query("DELETE FROM shelves WHERE id = :shelfId")
    abstract suspend fun deleteShelf(shelfId: Long)

    /**
     * Adds a link with the given default display mode.
     *
     * [OnConflictStrategy.IGNORE] turns adding a book already on the shelf into a no-op, preserving the
     * user's chosen mode instead of resetting it (the unique `(shelfId, bookId)` index is the conflict
     * target). The foreign keys still refuse a link for a shelf/book that does not exist.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertBookLink(link: ShelfBookEntity)

    /** Removes one book from one shelf; a link that no longer exists is not an error. */
    @Query("DELETE FROM shelf_books WHERE shelfId = :shelfId AND bookId = :bookId")
    abstract suspend fun deleteBookLink(shelfId: Long, bookId: String)

    /** Stores the link's display mode; an unknown link is not an error. */
    @Query("UPDATE shelf_books SET displayMode = :displayMode WHERE shelfId = :shelfId AND bookId = :bookId")
    abstract suspend fun updateDisplayMode(shelfId: Long, bookId: String, displayMode: String)
}
