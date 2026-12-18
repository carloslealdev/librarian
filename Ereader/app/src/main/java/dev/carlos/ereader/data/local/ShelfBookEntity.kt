package dev.carlos.ereader.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One book on one shelf (M9/T1, S3/S6): the N:M join between `shelves` and `books` that also carries
 * the link's display mode.
 *
 * WHY its own table with an ID instead of a `bookIds` column on `shelves` (or `shelfIds` on `books`):
 * S3 decided many shelves per book and S6 gives each shelf–book pair its own display mode, so the pair
 * is the record. A list column could not hold the per-pair mode, could not delete one link, and would be
 * rewritten every time a book is rescanned (the row `BookDao.replaceAll` owns).
 *
 * WHY the foreign keys and their `CASCADE` actions are the S3 guarantee by construction:
 *  - `shelfId -> shelves(id) ON DELETE CASCADE`: deleting a whole shelf deletes its links and nothing
 *    else (S3: "Deleting a shelf deletes its links and leaves the books in Library untouched"). The
 *    cascade direction is one way — no foreign key points *at* `shelf_books` from `books`, so a shelf
 *    operation can never delete a book, its progress, bookmarks or annotations;
 *  - `bookId -> books(id) ON DELETE CASCADE`: deleting or rescanning away a book removes its links, so
 *    a dangling link can never surface as a phantom book (S3). A link cannot even be inserted for a
 *    book that is not in `books` (the real-SQLite probe pins this). The shelf-books join is also an
 *    `INNER JOIN` on `books`, so even a dangling row restored by an older/broken path is invisible.
 *
 * WHY a unique index on `(shelfId, bookId)`: one shelf can list a book only once (adding it again must
 * not duplicate the row or reset the user's chosen display mode — `INSERT OR IGNORE` keeps the first).
 * The separate `bookId` index keeps the book-delete cascade off a full table scan.
 *
 * WHY `displayMode` is plain TEXT with the [dev.carlos.ereader.model.ShelfDisplayMode] name (like
 * `books.readingStatus` and `books.format`): an enum ordinal would turn a future reordering into silent
 * data corruption, while a name this build does not know reads as the stable book-id-derived default
 * (`ShelfDisplayModeRules.fromStored`) instead of crashing the shelf view.
 */
@Entity(
    tableName = "shelf_books",
    foreignKeys = [
        ForeignKey(
            entity = ShelfEntity::class,
            parentColumns = ["id"],
            childColumns = ["shelfId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["shelfId", "bookId"], unique = true),
        Index(value = ["bookId"]),
    ],
)
data class ShelfBookEntity(
    /** Room hands out the link id; the shelf view orders by it (insertion order after a delete). */
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The shelf this link belongs to: `shelves.id`. Deleting that shelf cascades this row away. */
    val shelfId: Long,
    /** The book on the shelf: `books.id` (the stable SAF-URI hash). Deleting that book cascades this row away. */
    val bookId: String,
    /** The link's stored display mode: the [dev.carlos.ereader.model.ShelfDisplayMode] name (`SPINE`/`COVER`). */
    val displayMode: String,
)
