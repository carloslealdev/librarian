package dev.carlos.ereader.data.backup

import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.data.local.ShelfBookEntity
import dev.carlos.ereader.data.local.ShelfBookLinkRow
import dev.carlos.ereader.data.local.ShelfDao
import dev.carlos.ereader.data.local.ShelfEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * [ShelfDao] with its statements recorded instead of executed, for the backup/restore tests (M9/T2).
 *
 * WHY a fake and not Room: the JVM suite has no Android SQLite, and what the backup service owns is the
 * *order* and the *values* of the shelf statements (wipe first, then one shelf row and its resolved links) —
 * the SQL and the foreign-key/unique-index behaviour are Room's and are pinned elsewhere
 * (`Migration78RealSqliteProbeTest`).
 *
 * It models the two database rules the restore leans on, because a fake that ignores them would let a
 * broken restore pass:
 *  - the unique `(shelfId, bookId)` index: a second link for the same pair is ignored, keeping the first row;
 *  - the foreign keys: a link cannot be inserted for a shelf or a book that does not exist (the real table
 *    would raise, and the whole transaction would roll back).
 *
 * Ids are handed out monotonically from the current maximum (SQLite's AUTOINCREMENT never reuses one after a
 * `DELETE FROM`), so a restored shelf is never written where the wiped one used to be.
 */
internal class TestShelfDao(
    /** The library as the restore sees it: only the book *ids* matter for a link's foreign key. */
    private val libraryBooks: () -> List<BookEntity> = { emptyList() },
    /** Shared with the reading-data fake when a test pins the interleaved order of one restore. */
    val operations: MutableList<String> = mutableListOf(),
    shelves: List<ShelfEntity> = emptyList(),
    links: List<ShelfBookEntity> = emptyList(),
) : ShelfDao() {

    var shelves: MutableList<ShelfEntity> = shelves.toMutableList()
        private set
    var links: MutableList<ShelfBookEntity> = links.toMutableList()
        private set

    /** How many times the export read the shelf tables: a rejected file must read neither of them. */
    var reads: Int = 0
        private set

    private var shelfSequence: Long = shelves.maxOfOrNull { it.id } ?: 0L
    private var linkSequence: Long = links.maxOfOrNull { it.id } ?: 0L

    override fun observeAll(): Flow<List<ShelfEntity>> = flowOf(shelves.sortedWith(SHELF_ORDER))

    override fun observeBooksForShelf(shelfId: Long): Flow<List<ShelfBookLinkRow>> = flowOf(emptyList())

    override suspend fun allShelves(): List<ShelfEntity> {
        reads += 1
        return shelves.sortedWith(SHELF_ORDER)
    }

    override suspend fun allShelfBookLinks(): List<ShelfBookEntity> {
        reads += 1
        return links.sortedWith(compareBy({ it.shelfId }, { it.id }))
    }

    override suspend fun deleteAllShelves() {
        operations += "wipe-shelves"
        shelves.clear()
        // ON DELETE CASCADE on shelf_books.shelfId: the links go with their shelf.
        links.clear()
    }

    override suspend fun insertShelf(shelf: ShelfEntity): Long {
        val id = ++shelfSequence
        operations += "insert-shelf:${shelf.name}:${shelf.paletteKey}:${shelf.createdAtEpochDay}"
        shelves += shelf.copy(id = id)
        return id
    }

    override suspend fun insertBookLink(link: ShelfBookEntity) {
        if (links.any { it.shelfId == link.shelfId && it.bookId == link.bookId }) return
        require(shelves.any { it.id == link.shelfId }) { "no shelf ${link.shelfId}" }
        require(libraryBooks().any { it.id == link.bookId }) { "no book ${link.bookId}" }
        operations += "insert-link:${link.shelfId}:${link.bookId}:${link.displayMode}"
        links += link.copy(id = ++linkSequence)
    }

    override suspend fun renameShelf(shelfId: Long, name: String) {
        operations += "rename:$shelfId:$name"
    }

    override suspend fun updatePalette(shelfId: Long, paletteKey: String) {
        operations += "palette:$shelfId:$paletteKey"
    }

    override suspend fun deleteShelf(shelfId: Long) {
        operations += "delete-shelf:$shelfId"
        shelves.removeAll { it.id == shelfId }
        links.removeAll { it.shelfId == shelfId }
    }

    override suspend fun deleteBookLink(shelfId: Long, bookId: String) {
        operations += "unlink:$shelfId:$bookId"
    }

    override suspend fun updateDisplayMode(shelfId: Long, bookId: String, displayMode: String) {
        operations += "mode:$shelfId:$bookId:$displayMode"
    }

    private companion object {
        val SHELF_ORDER = compareBy<ShelfEntity>({ it.createdAtEpochDay }, { it.id })
    }
}
