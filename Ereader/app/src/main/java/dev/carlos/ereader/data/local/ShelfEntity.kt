package dev.carlos.ereader.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One user-created shelf (M9/T1, S2/S3, PRD M9 feature).
 *
 * WHY a separate table and not a column on `books`: a shelf is a named list the user owns, and one book
 * can sit on many shelves at once (S3 is N:M). A list in a column would be a JSON array with no way to
 * delete one entry, and it would ride on the row [BookDao.replaceAll] rewrites on every rescan.
 *
 * WHY shadows/bookmarks' autoincrement pattern: [id] is the shelf's stable identity across renames (the
 * shelf-switcher and backup links address it), and the autoincrement keeps ids from being reused after a
 * delete, so a stale UI selection can never point at a different shelf.
 *
 * [name] has no unique constraint: S2 explicitly allows duplicate shelf names. [paletteKey] stores the
 * stable [dev.carlos.ereader.model.ShelfPalette] key string — never a colour — so a theme change or a
 * palette reorder cannot corrupt stored rows, and an unknown key is resolved on read by
 * `ShelfPaletteRules.fromStored` instead of crashing.
 */
@Entity(tableName = "shelves")
data class ShelfEntity(
    /** Room hands out the id; survives rename because rename updates only [name]. */
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The user-given shelf name (trimmed, non-blank; duplicates allowed — S2). */
    val name: String,
    /** Stable preset palette key string (see `ShelfPalette`); unknown values fall back on read. */
    val paletteKey: String,
    /** Epoch day the shelf was created; the shelf list orders by it, then [id] as tie-break. */
    val createdAtEpochDay: Long,
)
