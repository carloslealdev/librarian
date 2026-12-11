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
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * JVM tests for persisting the anti-spoiler height per book (M5/T3, PRD R23 "height persisted per
 * book").
 *
 * Why the repository and not just the DAO: `saveSpoilerHeight` is the public path the readers use,
 * and it has two rules of its own — the stored value is clamped to the documented 0..1 range (the
 * last place before the column, same contract as `saveReadingPosition`) and the write rides the
 * single ordered queue so "the last height the user set is the last state in the row" stays true.
 * The queue is shared with the reading-position writes, so ordering here also proves the new write
 * kind did not disturb the existing ones (their own rules live in BookRepositoryPositionWriteTest).
 */
class BookRepositorySpoilerHeightWriteTest {

    private val dao = RecordingSpoilerDao()

    private fun repository(): BookRepository = BookRepository(
        bookDao = dao,
        bookmarkDao = SpoilerNoBookmarks(),
        annotationDao = NoAnnotations,
        // These tests never scan, and a scan would need a real SAF tree on a device.
        scanLibrary = { throw UnsupportedOperationException("this test never scans") },
        writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        logWriteFailure = { error -> fail("unexpected write failure: $error") },
    )

    @Test
    fun `the saved height is persisted per book, in the order it was set`() {
        val repository = repository()

        repository.saveSpoilerHeight(bookId = "book-1", heightFraction = 0.4f)
        repository.saveSpoilerHeight(bookId = "book-1", heightFraction = 0.6f)

        dao.awaitWrites(2)
        assertEquals(listOf(0.4f to "book-1", 0.6f to "book-1"), dao.writes)
    }

    @Test
    fun `the height is clamped to 0 1 before it reaches the column`() {
        val repository = repository()

        repository.saveSpoilerHeight(bookId = "book-1", heightFraction = 1.7f)
        repository.saveSpoilerHeight(bookId = "book-2", heightFraction = -0.3f)

        dao.awaitWrites(2)
        assertEquals(1f, dao.writes[0].first, 1e-4f)
        assertEquals(0f, dao.writes[1].first, 1e-4f)
    }

    @Test
    fun `a non-finite height is rejected instead of clamped`() {
        // The M5 advisory this closes (M6/T17, S16): `coerceIn(0f, 1f)` returns NaN unchanged, because NaN compares
        // false against both bounds. A NaN in the column would then poison every geometry computation that reads the
        // stored height, so the guard has to be here — at the last place before the write — and it has to be
        // observable, not silent.
        val failures = mutableListOf<Exception>()
        val repository = BookRepository(
            bookDao = dao,
            bookmarkDao = SpoilerNoBookmarks(),
            annotationDao = NoAnnotations,
            scanLibrary = { throw UnsupportedOperationException("this test never scans") },
            writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            logWriteFailure = { error -> failures += error },
        )

        repository.saveSpoilerHeight(bookId = "book-1", heightFraction = Float.NaN)
        repository.saveSpoilerHeight(bookId = "book-2", heightFraction = Float.POSITIVE_INFINITY)
        repository.saveSpoilerHeight(bookId = "book-3", heightFraction = Float.NEGATIVE_INFINITY)
        // A rejected value must not poison the queue: the next real height still lands.
        repository.saveSpoilerHeight(bookId = "book-4", heightFraction = 0.5f)

        dao.awaitWrites(1)
        assertEquals("only the finite height may reach the column", listOf(0.5f to "book-4"), dao.writes)
        assertEquals("each rejection is reported, none is silent", 3, failures.size)
    }
}

/** Records spoiler-height writes; mirrors the recording style of BookRepositoryPositionWriteTest. */
private class RecordingSpoilerDao : FakeBookDao() {

    /** (heightFraction, bookId) in the order the single writer applied them. */
    val writes = mutableListOf<Pair<Float, String>>()

    private val lock = ReentrantLock()
    private val written = lock.newCondition()

    fun awaitWrites(count: Int): Unit = lock.withLock {
        val deadline = System.currentTimeMillis() + 5_000
        while (writes.size < count) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0 || !written.await(remaining, TimeUnit.MILLISECONDS)) {
                fail("timed out waiting for $count height writes, saw ${writes.size}")
            }
        }
    }

    override suspend fun updateSpoilerHeight(bookId: String, heightFraction: Float): Unit =
        lock.withLock {
            writes += heightFraction to bookId
            written.signalAll()
        }

    /** M6/T9: a separate write kind, exercised by BookRepositoryReadingStatusTest. */
    override suspend fun updateReadingStatus(bookId: String, readingStatus: String?) = Unit

    override fun observeReadingStatuses(): Flow<List<BookReadingStatusRow>> = flowOf(emptyList())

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
}

private class SpoilerNoBookmarks : FakeBookmarkDao() {
    override fun observeForBook(bookId: String): Flow<List<BookmarkEntity>> = flowOf(emptyList())

    override suspend fun insert(bookmark: BookmarkEntity): Long = 0L

    override suspend fun delete(id: Long) = Unit

    override suspend fun deleteForBook(bookId: String) = Unit
}
