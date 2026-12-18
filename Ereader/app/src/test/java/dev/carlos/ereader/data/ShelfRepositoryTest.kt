package dev.carlos.ereader.data

import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.data.local.ShelfBookEntity
import dev.carlos.ereader.data.local.ShelfBookLinkRow
import dev.carlos.ereader.data.local.ShelfDao
import dev.carlos.ereader.data.local.ShelfEntity
import dev.carlos.ereader.model.ShelfDisplayMode
import dev.carlos.ereader.model.ShelfPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * JVM tests for [ShelfRepository] (M9/T1, S3/S6/S8).
 *
 * WHY through the repository: the DAO is a recorder rather than Room here, so these pin what the
 * repository itself owns — validation (blank names rejected, unknown palette keys normalised), the
 * single ordered write queue and its failure sink, and the mapping of stored palette/display-mode
 * strings to the pure model. The SQL (including the inner join that hides phantom links) and the
 * foreign-key cascades are pinned by `Migration78RealSqliteProbeTest`.
 */
class ShelfRepositoryTest {

    private val dao = RecordingShelfDao()

    private val reportedFailures = mutableListOf<Exception>()

    private fun repository(): ShelfRepository = ShelfRepository(
        shelfDao = dao,
        writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        logWriteFailure = { error -> synchronized(reportedFailures) { reportedFailures += error } },
    )

    @Test
    fun `creating a shelf stores the trimmed name, canonical palette key and day`() {
        val repository = repository()

        repository.createShelf(name = "  Cozy Classics  ", paletteKey = "sage", createdAtEpochDay = 20_700)

        assertTrue("the create never reached the DAO", dao.awaitEvents(1))
        assertEquals(listOf("create:Cozy Classics:sage:20700"), dao.recordedEvents())
    }

    @Test
    fun `creating a shelf with an unknown palette key stores the default key instead of crashing`() {
        val repository = repository()

        repository.createShelf(name = "Mystery", paletteKey = "neon", createdAtEpochDay = 20_701)

        assertTrue("the create never reached the DAO", dao.awaitEvents(1))
        assertEquals(listOf("create:Mystery:terracotta:20701"), dao.recordedEvents())
    }

    @Test
    fun `a blank shelf name is rejected and writes nothing`() {
        val repository = repository()

        repository.createShelf(name = "   ", paletteKey = "terracotta", createdAtEpochDay = 20_702)
        repository.renameShelf(shelfId = 1, name = "\t\n")

        // Give the consumer a chance to drain anything that might have been queued.
        assertTrue("a blank name must not reach the table", !dao.awaitEvents(1, timeoutMs = 300))
        assertTrue("a blank name must not reach the table", dao.recordedEvents().isEmpty())
    }

    @Test
    fun `renaming changes the name only and a blank rename is rejected`() {
        val repository = repository()

        repository.renameShelf(shelfId = 4, name = "  Favourites  ")
        repository.renameShelf(shelfId = 4, name = " ")

        assertTrue("the rename never reached the DAO", dao.awaitEvents(1))
        // Only the accepted rename: no palette, no delete, no second write.
        assertEquals(listOf("rename:4:Favourites"), dao.recordedEvents())
    }

    @Test
    fun `changing the palette stores the canonical key`() {
        val repository = repository()

        repository.changeShelfPalette(shelfId = 4, paletteKey = "plum")
        repository.changeShelfPalette(shelfId = 4, paletteKey = "unknown-palette")
        repository.changeShelfPalette(shelfId = 4, paletteKey = null)

        assertTrue("the palette writes never reached the DAO", dao.awaitEvents(3))
        assertEquals(
            listOf("palette:4:plum", "palette:4:terracotta", "palette:4:terracotta"),
            dao.recordedEvents(),
        )
    }

    @Test
    fun `deleting a shelf calls only the shelf delete`() {
        val repository = repository()

        repository.deleteShelf(shelfId = 9)

        assertTrue("the delete never reached the DAO", dao.awaitEvents(1))
        // S3: deleting a shelf deletes the shelf row (the FK cascade drops its links); it must never
        // issue anything against the books table.
        assertEquals(listOf("delete:9"), dao.recordedEvents())
    }

    @Test
    fun `adding a book creates a link with the book-id-derived default display mode`() {
        val repository = repository()

        repository.addBookToShelf(shelfId = 3, bookId = "book-1")
        repository.addBookToShelf(shelfId = 3, bookId = "book-2")

        assertTrue("the link writes never reached the DAO", dao.awaitEvents(2))
        assertEquals(
            listOf("link:3:book-1:SPINE", "link:3:book-2:COVER"),
            dao.recordedEvents(),
        )
    }

    @Test
    fun `removing a book only deletes its link`() {
        val repository = repository()

        repository.removeBookFromShelf(shelfId = 3, bookId = "book-1")

        assertTrue("the unlink never reached the DAO", dao.awaitEvents(1))
        assertEquals(listOf("unlink:3:book-1"), dao.recordedEvents())
    }

    @Test
    fun `setting a link display mode updates that link by its stored enum name`() {
        val repository = repository()

        repository.setShelfBookDisplayMode(shelfId = 3, bookId = "book-1", displayMode = ShelfDisplayMode.COVER)
        repository.setShelfBookDisplayMode(shelfId = 3, bookId = "book-1", displayMode = ShelfDisplayMode.SPINE)

        assertTrue("the mode writes never reached the DAO", dao.awaitEvents(2))
        assertEquals(listOf("mode:3:book-1:COVER", "mode:3:book-1:SPINE"), dao.recordedEvents())
    }

    @Test
    fun `shelf writes share one ordered queue and a failed write is reported without killing it`() {
        val repository = repository()
        dao.failNextWrites(1)

        repository.createShelf(name = "First", paletteKey = "terracotta", createdAtEpochDay = 1)
        repository.createShelf(name = "Second", paletteKey = "sage", createdAtEpochDay = 2)
        repository.renameShelf(shelfId = 1, name = "Second Renamed")

        assertTrue("the consumer stopped after the failure", dao.awaitEvents(2))
        assertEquals(
            listOf("create:Second:sage:2", "rename:1:Second Renamed"),
            dao.recordedEvents(),
        )
        assertEquals(1, synchronized(reportedFailures) { reportedFailures.size })
    }

    @Test
    fun `observing shelves normalises an unknown stored palette key to the default`() = runBlocking {
        dao.shelfRows = listOf(
            ShelfEntity(id = 1, name = "Classics", paletteKey = "sage", createdAtEpochDay = 10),
            ShelfEntity(id = 2, name = "Future", paletteKey = "hologram", createdAtEpochDay = 20),
        )

        val shelves = withTimeout(TIMEOUT_MS) { repository().shelves.first() }

        assertEquals(2, shelves.size)
        assertEquals(ShelfPalette.SAGE, shelves[0].palette)
        assertEquals(ShelfPalette.DEFAULT, shelves[1].palette)
        assertEquals("Classics", shelves[0].name)
        assertEquals(1L, shelves[0].id)
        assertEquals(20L, shelves[1].createdAtEpochDay)
    }

    @Test
    fun `observing a shelf's books maps links to UI books and falls back on an unknown mode`() = runBlocking {
        val bookOne = bookEntity("book-1")
        val bookTwo = bookEntity("book-3")
        dao.linkRows = mapOf(
            7L to listOf(
                ShelfBookLinkRow(book = bookOne, linkDisplayMode = "COVER"),
                // Unknown stored mode must fall back to the book-id-derived default (book-3 -> SPINE).
                ShelfBookLinkRow(book = bookTwo, linkDisplayMode = "SIDEWAYS"),
            ),
        )

        val books = withTimeout(TIMEOUT_MS) { repository().observeShelfBooks(shelfId = 7).first() }

        assertEquals(listOf("book-1", "book-3"), books.map { it.book.id })
        assertEquals(ShelfDisplayMode.COVER, books[0].displayMode)
        assertEquals(ShelfDisplayMode.SPINE, books[1].displayMode)
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}

private fun bookEntity(id: String): BookEntity = BookEntity(
    id = id,
    uri = "content://tree/books/$id.epub",
    title = "Title $id",
    author = "Author",
    language = "en",
    format = "EPUB",
    fileSizeBytes = 1024,
    coverPath = null,
    addedAtEpochDay = 1,
)

/**
 * Records shelf writes as readable event strings in call order, and lets a test fail the next write.
 *
 * A single consumer is the contract under test, so the recorder wakes waiters on every event and
 * assertion; a queued write that never arrives fails the test through the await timeout instead of
 * hanging.
 */
private class RecordingShelfDao : ShelfDao() {

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val events = mutableListOf<String>()
    private var remainingFailures = 0

    var shelfRows: List<ShelfEntity> = emptyList()
    var linkRows: Map<Long, List<ShelfBookLinkRow>> = emptyMap()
    var nextShelfId: Long = 0
        private set

    fun failNextWrites(count: Int) = lock.withLock { remainingFailures = count }

    fun recordedEvents(): List<String> = lock.withLock { events.toList() }

    fun awaitEvents(count: Int, timeoutMs: Long = 5_000L): Boolean = lock.withLock {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (events.size < count) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0L) return false
            changed.awaitNanos(remaining)
        }
        true
    }

    override fun observeAll(): Flow<List<ShelfEntity>> = flowOf(shelfRows)

    // The backup half of the DAO (M9/T2) is not what this test drives: the repository never calls it.
    override suspend fun allShelves(): List<ShelfEntity> = shelfRows

    override suspend fun allShelfBookLinks(): List<ShelfBookEntity> = emptyList()

    override suspend fun deleteAllShelves() {
        record("delete-all") {}
    }

    override fun observeBooksForShelf(shelfId: Long): Flow<List<ShelfBookLinkRow>> =
        flowOf(linkRows[shelfId].orEmpty())

    override suspend fun insertShelf(shelf: ShelfEntity): Long = record(
        "create:${shelf.name}:${shelf.paletteKey}:${shelf.createdAtEpochDay}",
    ) { ++nextShelfId }

    override suspend fun renameShelf(shelfId: Long, name: String) {
        record("rename:$shelfId:$name") {}
    }

    override suspend fun updatePalette(shelfId: Long, paletteKey: String) {
        record("palette:$shelfId:$paletteKey") {}
    }

    override suspend fun deleteShelf(shelfId: Long) {
        record("delete:$shelfId") {}
    }

    override suspend fun insertBookLink(link: ShelfBookEntity) {
        record("link:${link.shelfId}:${link.bookId}:${link.displayMode}") {}
    }

    override suspend fun deleteBookLink(shelfId: Long, bookId: String) {
        record("unlink:$shelfId:$bookId") {}
    }

    override suspend fun updateDisplayMode(shelfId: Long, bookId: String, displayMode: String) {
        record("mode:$shelfId:$bookId:$displayMode") {}
    }

    private fun <T> record(event: String, result: () -> T): T = lock.withLock {
        if (remainingFailures > 0) {
            remainingFailures -= 1
            changed.signalAll()
            throw IllegalStateException("simulated shelf write failure")
        }
        events += event
        changed.signalAll()
        result()
    }
}
