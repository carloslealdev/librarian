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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * JVM tests for the stored reading-status override (M6/T9, S9/R9).
 *
 * WHY through the repository: the menu on the card would happily "work" — close, show a new label —
 * while the value never reached a row. These tests pin the three things the repository owns: the
 * stored wire format (the enum name), that clearing really writes NULL (that is what "Auto" means),
 * and that the write rides the existing single ordered queue instead of opening a second writer.
 *
 * The DAO is a recorder, not Room: the contract under test is the repository's, and Room needs a
 * device. [ReadingStatusRescanTest] covers the storage-side consequence (a rescan preserving the
 * value); `MigrationContractTest` covers the schema.
 */
class BookRepositoryReadingStatusTest {

    private val dao = RecordingStatusDao()

    /** Failures the repository reported; the production sink is logcat, which tests cannot read. */
    private val reportedFailures = mutableListOf<Exception>()

    private fun repository(statusRows: List<BookReadingStatusRow> = emptyList()): BookRepository {
        dao.statusRows = statusRows
        return BookRepository(
            bookDao = dao,
            bookmarkDao = StatusNoBookmarks(),
        annotationDao = NoAnnotations,
            scanLibrary = { throw UnsupportedOperationException("this test never scans") },
            writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            logWriteFailure = { error -> synchronized(reportedFailures) { reportedFailures += error } },
        )
    }

    @Test
    fun `the chosen status is stored under its enum name`() {
        val repository = repository()

        repository.setReadingStatus(bookId = "book-1", status = ReadingStatus.FINISHED)

        assertTrue("the write never reached the DAO", dao.awaitWrites(1))
        assertEquals(RecordingStatusDao.StatusWrite("book-1", "FINISHED"), dao.recordedWrites().single())
    }

    @Test
    fun `auto clears the stored override`() {
        val repository = repository()

        repository.setReadingStatus(bookId = "book-1", status = ReadingStatus.READING)
        repository.setReadingStatus(bookId = "book-1", status = null)

        assertTrue(dao.awaitWrites(2))
        // NULL, not "" and not a special enum: "auto" is the absence of an override, so the derived
        // status takes over again. Writing a sentinel would make every read path translate it back.
        assertEquals(
            listOf(
                RecordingStatusDao.StatusWrite("book-1", "READING"),
                RecordingStatusDao.StatusWrite("book-1", null),
            ),
            dao.recordedWrites(),
        )
    }

    @Test
    fun `status writes share the single ordered queue with the positions`() {
        // PRESERVE: the queue existed before this column and every position write depends on it being
        // one consumer in call order. A status write must join it, not race it — otherwise a status
        // change could be overtaken by, or overtake, the position the user just made.
        val repository = repository()

        repository.saveReadingPosition(
            bookId = "book-1",
            lastPage = 7,
            progressPercent = 10,
            lastOpenedEpochDay = 20_612L,
        )
        repository.setReadingStatus(bookId = "book-1", status = ReadingStatus.FINISHED)
        repository.saveReadingPosition(
            bookId = "book-1",
            lastPage = 8,
            progressPercent = 20,
            lastOpenedEpochDay = 20_612L,
        )

        assertTrue("the queued writes never drained", dao.awaitEvents(3))
        assertEquals(listOf("page:7", "status:FINISHED", "page:8"), dao.recordedEvents())
    }

    @Test
    fun `a failed status write is reported and later writes still land`() {
        val repository = repository()
        dao.failNextWrites(1)

        repository.setReadingStatus(bookId = "book-1", status = ReadingStatus.TO_READ)
        repository.setReadingStatus(bookId = "book-1", status = ReadingStatus.FINISHED)

        assertTrue("the consumer stopped after the failure", dao.awaitWrites(1))
        assertEquals(listOf("FINISHED"), dao.recordedWrites().map { it.readingStatus })
        // Best effort must never be silent: a status the user chose that is simply gone on the next
        // start is undebuggable without this line.
        assertEquals(1, synchronized(reportedFailures) { reportedFailures.size })
    }

    @Test
    fun `the observable overrides keep only values this build understands`() = runBlocking {
        val repository = repository(
            statusRows = listOf(
                BookReadingStatusRow(id = "a", readingStatus = "FINISHED"),
                BookReadingStatusRow(id = "b", readingStatus = "READING"),
                // Written by a future build, or by hand: unreadable, so it must read as "auto" rather
                // than crash the library or invent a fourth status.
                BookReadingStatusRow(id = "c", readingStatus = "ARCHIVED"),
                BookReadingStatusRow(id = "d", readingStatus = null),
            ),
        )

        val overrides = withTimeout(TIMEOUT_MS) { repository.readingStatusOverrides.first() }

        assertEquals(
            mapOf("a" to ReadingStatus.FINISHED, "b" to ReadingStatus.READING),
            overrides,
        )
        assertNull("an unreadable value must not become an override", overrides["c"])
        assertNull("a null value must not become an override", overrides["d"])
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}

/**
 * Records reading-status writes plus the position writes they share a queue with.
 *
 * The shared event log ("page:7", "status:FINISHED") is what makes the ordering assertion readable:
 * three different write kinds travelling through one consumer.
 */
private class RecordingStatusDao : FakeBookDao() {

    data class StatusWrite(val bookId: String, val readingStatus: String?)

    /** The rows [observeReadingStatuses] reports; set by the test before it collects. */
    var statusRows: List<BookReadingStatusRow> = emptyList()

    private val lock = ReentrantLock()
    private val written = lock.newCondition()
    private val writes = mutableListOf<StatusWrite>()
    private val events = mutableListOf<String>()
    private var remainingFailures = 0

    fun failNextWrites(count: Int) = lock.withLock { remainingFailures = count }

    fun recordedWrites(): List<StatusWrite> = lock.withLock { writes.toList() }

    fun recordedEvents(): List<String> = lock.withLock { events.toList() }

    fun awaitWrites(count: Int): Boolean = lock.withLock { awaitUntil { writes.size >= count } }

    fun awaitEvents(count: Int): Boolean = lock.withLock { awaitUntil { events.size >= count } }

    private fun awaitUntil(condition: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!condition()) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0L) return false
            written.awaitNanos(remaining)
        }
        return true
    }

    override fun observeAll(): Flow<List<BookEntity>> = flowOf(emptyList())

    override fun observeReadingStatuses(): Flow<List<BookReadingStatusRow>> = flowOf(statusRows)

    override suspend fun allBooks(): List<BookEntity> = emptyList()

    override suspend fun upsertAll(books: List<BookEntity>) = Unit

    override suspend fun deleteMissing(keepIds: List<String>) = Unit

    override suspend fun clearAll() = Unit

    override suspend fun updateSpoilerHeight(bookId: String, heightFraction: Float) = Unit

    override suspend fun updateReadingStatus(bookId: String, readingStatus: String?) {
        failWhenConfigured()
        lock.withLock {
            writes += StatusWrite(bookId, readingStatus)
            events += "status:$readingStatus"
            written.signalAll()
        }
    }

    override suspend fun updateReadingPosition(
        bookId: String,
        lastPage: Int,
        progressPercent: Int,
        lastOpenedEpochDay: Long,
    ) {
        lock.withLock {
            events += "page:$lastPage"
            written.signalAll()
        }
    }

    override suspend fun updateEpubPosition(
        bookId: String,
        locator: String,
        progressPercent: Int,
        lastOpenedEpochDay: Long,
    ) {
        lock.withLock {
            events += "epub:$progressPercent"
            written.signalAll()
        }
    }

    private fun failWhenConfigured() {
        if (lock.withLock { if (remainingFailures > 0) remainingFailures-- else 0 } > 0) {
            throw IllegalStateException("simulated database failure")
        }
    }
}

/** A [BookmarkDao] that stores nothing: the subject here is the reading-status write. */
private class StatusNoBookmarks : FakeBookmarkDao() {
    override fun observeForBook(bookId: String): Flow<List<BookmarkEntity>> = flowOf(emptyList())

    override suspend fun insert(bookmark: BookmarkEntity): Long = 0L

    override suspend fun delete(id: Long) = Unit

    override suspend fun deleteForBook(bookId: String) = Unit
}
