package dev.carlos.ereader.data

import dev.carlos.ereader.data.local.BookDao
import dev.carlos.ereader.data.local.BookEntity
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the reading-position write queue (M3/T4, S2/R13).
 *
 * Why this file exists: [BookRepository.saveReadingPosition] is the only path that stores "this is
 * the page I stopped on", and it was verified by hand probes instead of tests. A regression here
 * does not crash anything — the suite stays green while every reopened book starts one page earlier,
 * which is exactly the kind of silent loss these tests forbid: order, survival after a database
 * error, no drops under a burst, and the clamp that keeps the 0..100 column honest.
 *
 * The queue is driven by a real single consumer on [Dispatchers.Default] (production uses
 * `Dispatchers.IO`), and every assertion waits on the recorder instead of sleeping: the tests are
 * fast and deterministic without a test dispatcher dependency the project does not have.
 */
class BookRepositoryPositionWriteTest {

    private val dao = RecordingDao()

    /** Failures the repository reported; the production sink is logcat, which tests cannot read. */
    private val reportedFailures = mutableListOf<Exception>()

    private fun repository(scope: CoroutineScope = testScope()): BookRepository = BookRepository(
        bookDao = dao,
        // These tests never scan, and a scan would need a real SAF tree on a device.
        scanLibrary = { throw UnsupportedOperationException("this test never scans") },
        writeScope = scope,
        logWriteFailure = { error -> synchronized(reportedFailures) { reportedFailures += error } },
    )

    private fun testScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun BookRepository.save(page: Int, progressPercent: Int = 0) {
        saveReadingPosition(
            bookId = "book-1",
            lastPage = page,
            progressPercent = progressPercent,
            lastOpenedEpochDay = page.toLong(),
        )
    }

    @Test
    fun `one hundred queued writes reach the row in the order they were enqueued`() {
        val repository = repository()

        repeat(100) { page -> repository.save(page) }

        assertTrue(
            "only ${dao.recordedWrites().size} of 100 writes arrived",
            dao.awaitRecordedWrites(100),
        )
        val writes = dao.recordedWrites()
        assertEquals(
            "FIFO order is what makes the last page the stored page",
            (0 until 100).toList(),
            writes.map { it.lastPage },
        )
        assertEquals("the tail must be the page the user stopped on", 99, writes.last().lastPage)
    }

    @Test
    fun `the queue survives three failed writes and later writes still land`() {
        dao.failNextWrites(3)
        val repository = repository()

        repeat(6) { page -> repository.save(page) }

        assertTrue("the consumer stopped after the failures", dao.awaitRecordedWrites(3))
        assertEquals(
            "the three failed writes are lost, everything after them must still be written",
            listOf(3, 4, 5),
            dao.recordedWrites().map { it.lastPage },
        )
        // Dropping the write is allowed (best effort); dropping it *silently* is what the log line
        // prevents, so every swallowed failure has to be reported.
        assertEquals(3, synchronized(reportedFailures) { reportedFailures.size })
    }

    @Test
    fun `a burst of five thousand writes drops nothing`() {
        val repository = repository()

        repeat(5_000) { page -> repository.save(page) }

        assertTrue(
            "a burst dropped writes instead of queueing them",
            dao.awaitRecordedWrites(5_000, timeoutMs = 20_000),
        )
        val writes = dao.recordedWrites()
        assertEquals(5_000, writes.size)
        assertEquals(0, writes.first().lastPage)
        assertEquals(4_999, writes.last().lastPage)
    }

    @Test
    fun `progress percent is clamped to zero and one hundred before the column`() {
        val repository = repository()

        listOf(-5, 150, 0, 100, 101, -1).forEach { percent ->
            repository.save(page = 7, progressPercent = percent)
        }

        assertTrue(dao.awaitRecordedWrites(6))
        // The column is documented as 0..100 and the library renders it as a percentage: an
        // out-of-range value here would paint a progress bar outside its own track.
        assertEquals(listOf(0, 100, 0, 100, 100, 0), dao.recordedWrites().map { it.progressPercent })
        assertEquals(
            "clamping progress must not alter the page",
            listOf(7, 7, 7, 7, 7, 7),
            dao.recordedWrites().map { it.lastPage },
        )
    }

    @Test
    fun `a plain caller without a coroutine can enqueue a write`() {
        // No runBlocking, no coroutine scope in the test: this is the reader being disposed, where
        // there is nothing left to launch a coroutine from. It must still persist the page.
        val repository = repository()

        repository.saveReadingPosition(
            bookId = "book-1",
            lastPage = 12,
            progressPercent = 34,
            lastOpenedEpochDay = 20_612,
        )

        assertTrue("the write never reached the DAO", dao.awaitRecordedWrites(1))
        assertEquals(12, dao.recordedWrites().single().lastPage)
    }

    @Test
    fun `writes from two threads keep each thread's own order`() {
        val repository = repository()
        val mainThread = java.lang.Thread { repeat(50) { page -> repository.save(page) } }
        val disposeThread = java.lang.Thread { repeat(50) { page -> repository.save(1_000 + page) } }

        mainThread.start()
        disposeThread.start()
        mainThread.join(5_000)
        disposeThread.join(5_000)

        assertFalse(
            "a sender was still blocked after the timeout",
            mainThread.isAlive || disposeThread.isAlive,
        )
        assertTrue(dao.awaitRecordedWrites(100))
        val pages = dao.recordedWrites().map { it.lastPage }
        assertEquals("both senders must survive", 100, pages.size)
        assertEquals(
            "the pager's own order must not be interleaved",
            (0 until 50).toList(),
            pages.filter { it < 1_000 },
        )
        assertEquals(
            "the dispose flush's own order must not be interleaved",
            (1_000 until 1_050).toList(),
            pages.filter { it >= 1_000 },
        )
    }
}

/**
 * Hand-written [BookDao] that records only the reading positions the queue writes.
 *
 * Why not the real DAO: the behaviour under test is the repository's queue (order, survival, no
 * drops), not Room, so a database would add an instrumented dependency and slow tests without adding
 * evidence. [failNextWrites] simulates the failures a device has — the row deleted by a rescan while
 * the reader is open, or a database that momentarily refuses the write.
 */
private class RecordingDao : BookDao() {

    data class Position(
        val bookId: String,
        val lastPage: Int,
        val progressPercent: Int,
        val lastOpenedEpochDay: Long,
    )

    private val lock = ReentrantLock()
    private val written = lock.newCondition()
    private val records = mutableListOf<Position>()
    private val remainingFailures = AtomicInteger(0)

    /** Makes the next [count] writes throw, as a failing database would. */
    fun failNextWrites(count: Int) {
        remainingFailures.set(count)
    }

    /** Every position that reached the DAO, in call order. */
    fun recordedWrites(): List<Position> = lock.withLock { records.toList() }

    /**
     * Blocks until [count] writes reached the DAO, or returns false when [timeoutMs] elapsed.
     *
     * A condition + deadline instead of a polling sleep: the test finishes as soon as the consumer
     * is done, and a hung consumer fails the assertion instead of hanging the build.
     */
    fun awaitRecordedWrites(count: Int, timeoutMs: Long = 10_000L): Boolean = lock.withLock {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (records.size < count) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0L) return@withLock false
            written.awaitNanos(remaining)
        }
        true
    }

    override fun observeAll(): Flow<List<BookEntity>> = flowOf(emptyList())

    override suspend fun allBooks(): List<BookEntity> = emptyList()

    override suspend fun upsertAll(books: List<BookEntity>) = Unit

    override suspend fun deleteMissing(keepIds: List<String>) = Unit

    override suspend fun clearAll() = Unit

    override suspend fun updateReadingPosition(
        bookId: String,
        lastPage: Int,
        progressPercent: Int,
        lastOpenedEpochDay: Long,
    ) {
        if (remainingFailures.getAndUpdate { left -> if (left > 0) left - 1 else 0 } > 0) {
            throw IllegalStateException("simulated database failure")
        }
        lock.withLock {
            records += Position(bookId, lastPage, progressPercent, lastOpenedEpochDay)
            written.signalAll()
        }
    }
}
