package dev.carlos.ereader.data

import dev.carlos.ereader.data.local.BookDao
import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.data.local.BookReadingStatusRow
import dev.carlos.ereader.data.local.BookmarkDao
import dev.carlos.ereader.data.local.BookmarkEntity
import dev.carlos.ereader.data.local.FakeBookDao
import dev.carlos.ereader.data.local.FakeBookmarkDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the bookmark half of [BookRepository] (M4/T6, S6/R16 "Bookmarks").
 *
 * WHY these exist: the repository is the only thing between a tap on the bookmark button and a row in
 * the `bookmarks` table, and it is three lines of delegation — the exact shape that gets a field
 * swapped (a label written into the locator column) without anything else noticing. The list would then
 * be unopenable rows, days later, with no error anywhere.
 *
 * The DAO is a recorder rather than Room: the subject is the repository's contract (which row it writes,
 * with which fields, on which book), not SQL, and Room needs a device.
 *
 * Note on ordering: unlike the reading positions, bookmark writes are deliberately *not* queued (see
 * `saveBookmark`), so these tests wait for the row instead of asserting an order.
 */
class BookRepositoryBookmarkWriteTest {

    private val bookmarks = RecordingBookmarkDao()

    private val repository = BookRepository(
        bookDao = NoBooks(),
        bookmarkDao = bookmarks,
        annotationDao = NoAnnotations,
        // These tests never scan; a scan would need a real SAF tree on a device.
        scanLibrary = { throw UnsupportedOperationException("this test never scans") },
        writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    @Test
    fun `a bookmark reaches the table with its position, label and day`() = runBlocking {
        repository.saveBookmark(
            bookId = "book-1",
            locator = LOCATOR,
            label = "Chapter 3",
            createdAtEpochDay = 20_612,
        )

        val row = withTimeout(TIMEOUT_MS) { bookmarks.inserted.receive() }

        assertEquals("book-1", row.bookId)
        // The locator is the bookmark's whole target: a swapped field here makes the list untappable.
        assertEquals(LOCATOR, row.locator)
        assertEquals("Chapter 3", row.label)
        assertEquals(20_612L, row.createdAtEpochDay)
        // Room generates the id: a non-zero id would claim a row that does not exist yet.
        assertEquals(0L, row.id)
    }

    @Test
    fun `deleting a bookmark reaches the table`() = runBlocking {
        repository.deleteBookmark(id = 42)

        assertEquals(42L, withTimeout(TIMEOUT_MS) { bookmarks.deleted.receive() })
    }

    @Test
    fun `observing bookmarks asks the table for that book only`() = runBlocking {
        // No filtering, no re-sorting, no mapping in the repository: the order is a display rule
        // (EpubBookmarks.newestFirst) and the rows are what the DAO returned.
        val stored = listOf(BookmarkEntity(id = 7, bookId = "book-1", locator = LOCATOR, label = "L", createdAtEpochDay = 1))
        bookmarks.stored = stored

        assertEquals(stored, repository.observeBookmarks("book-1").toList().single())
        assertEquals(listOf("book-1"), bookmarks.observedBookIds)
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L

        /** A Readium locator blob as the EPUB reader serializes it. */
        const val LOCATOR =
            """{"href":"/OEBPS/chapter3.xhtml","type":"application/xhtml+xml",""" +
                """"locations":{"progression":0.42,"totalProgression":0.42}}"""
    }
}

/** Records what reached the bookmark table instead of storing it. */
private class RecordingBookmarkDao : FakeBookmarkDao() {

    val inserted = Channel<BookmarkEntity>(capacity = Channel.UNLIMITED)
    val deleted = Channel<Long>(capacity = Channel.UNLIMITED)
    val observedBookIds = mutableListOf<String>()
    var stored: List<BookmarkEntity> = emptyList()

    override fun observeForBook(bookId: String): Flow<List<BookmarkEntity>> {
        observedBookIds += bookId
        return flowOf(stored)
    }

    override suspend fun insert(bookmark: BookmarkEntity): Long {
        inserted.send(bookmark)
        return 1L
    }

    override suspend fun delete(id: Long) {
        deleted.send(id)
    }

    override suspend fun deleteForBook(bookId: String) = Unit
}

/**
 * A [BookDao] that stores nothing: these tests are about bookmarks, and the library path has its own
 * tests (`BookRepositoryPositionWriteTest`, `ReadingStateMergeTest`).
 */
private class NoBooks : FakeBookDao() {
    override fun observeAll(): Flow<List<BookEntity>> = flowOf(emptyList())

    override suspend fun allBooks(): List<BookEntity> = emptyList()

    override suspend fun upsertAll(books: List<BookEntity>) = Unit

    override suspend fun updateReadingPosition(
        bookId: String,
        lastPage: Int,
        progressPercent: Int,
        lastOpenedEpochDay: Long,
    ) = Unit

    override suspend fun updateEpubPosition(
        bookId: String,
        locator: String,
        progressPercent: Int,
        lastOpenedEpochDay: Long,
    ) = Unit

    override suspend fun deleteMissing(keepIds: List<String>) = Unit

    override suspend fun clearAll() = Unit

    override suspend fun updateSpoilerHeight(bookId: String, heightFraction: Float) = Unit

    /** M6/T9: the reading-status override is a separate write; these tests never exercise it. */
    override suspend fun updateReadingStatus(bookId: String, readingStatus: String?) = Unit

    override fun observeReadingStatuses(): Flow<List<BookReadingStatusRow>> = flowOf(emptyList())
}
