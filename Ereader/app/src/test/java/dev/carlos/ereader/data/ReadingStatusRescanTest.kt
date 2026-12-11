package dev.carlos.ereader.data

import dev.carlos.ereader.data.local.BookDao
import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.data.local.BookReadingStatusRow
import dev.carlos.ereader.data.local.BookmarkDao
import dev.carlos.ereader.data.local.BookmarkEntity
import dev.carlos.ereader.data.local.FakeBookDao
import dev.carlos.ereader.data.local.FakeBookmarkDao
import dev.carlos.ereader.model.BookFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/**
 * Regression guard for the rescan merge (M6/T9, S9, PRD R9 + S4).
 *
 * WHY this is its own file and not one more case in `ReadingStateMergeTest`: the bug it forbids is the
 * one M2 actually shipped — a rescan rewriting every row from scratch and silently erasing reading
 * state — and the column at risk this time is a *user's manual choice*. A book the user marked
 * "to read" must still be "to read" after the next scan, because nothing in the folder can know that
 * choice. The test therefore goes through the repository and the real [BookDao.replaceAll] merge, not
 * through [mergeReadingState] alone: the repository is the path a rescan takes
 * (`rescan` = scan + `replaceAll`), and a merge that is called with the wrong arguments would keep a
 * merge-only test green.
 */
class ReadingStatusRescanTest {

    private val dao = InMemoryBookDao()

    private fun repository(): BookRepository = BookRepository(
        bookDao = dao,
        bookmarkDao = RescanNoBookmarks(),
        annotationDao = NoAnnotations,
        // These tests never scan; the scan step of a rescan produces no reading state anyway, so the
        // half under test is the persist step (`replaceAll`), which is what `rescan` calls.
        scanLibrary = { throw UnsupportedOperationException("this test never scans") },
        writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        logWriteFailure = { error -> fail("unexpected write failure: $error") },
    )

    @Test
    fun `a rescan keeps the reading status override and every other reading-state field`() = runBlocking {
        // The user marked this 100%-read book "to read" by hand: a status that contradicts the
        // derivation, so a wipe cannot pass unnoticed by accident.
        dao.rows[BOOK_ID] = storedRow(
            readingStatus = ReadingStatus.TO_READ.name,
            progressPercent = 100,
            lastOpenedEpochDay = 20_400L,
            lastPage = 42,
            locator = EPUB_LOCATOR,
            spoilerHeightFraction = 0.4f,
        )

        repository().replaceAll(listOf(scannedRow()))

        val row = dao.rows.getValue(BOOK_ID)
        assertEquals("the scan must not wipe a reading-status override", "TO_READ", row.readingStatus)
        assertEquals(
            "the override must still win over the derivation after a rescan",
            ReadingStatus.TO_READ,
            ReadingStatusRules.effectiveFromStored(row.readingStatus, row.progressPercent, row.lastOpenedEpochDay),
        )
        // ...and the rest of the reading state is preserved with it (S4): the rescan bug of M2 was a
        // whole class of lost columns, not one column.
        assertEquals(100, row.progressPercent)
        assertEquals(20_400L, row.lastOpenedEpochDay)
        assertEquals(42, row.lastPage)
        assertEquals(EPUB_LOCATOR, row.locator)
        assertEquals(0.4f, row.spoilerHeightFraction!!, 1e-4f)
        assertEquals("the scan's metadata must still be applied", "scanned-title", row.title)
        assertEquals("content://tree/books/book-1-v2.epub", row.uri)
    }

    @Test
    fun `a cleared override stays cleared across a rescan`() = runBlocking {
        // "Auto" clears the column (NULL), and the next scan must not resurrect a status: auto is a
        // decision the user made, not a missing value waiting to be filled in.
        dao.rows[BOOK_ID] = storedRow(readingStatus = null, progressPercent = 40, lastOpenedEpochDay = 20_400L)

        repository().replaceAll(listOf(scannedRow()))

        assertNull(dao.rows.getValue(BOOK_ID).readingStatus)
    }

    @Test
    fun `a book seen for the first time arrives without an override`() = runBlocking {
        repository().replaceAll(listOf(scannedRow()))

        // A new row starts at "auto" (S9): its status is derived until the user says otherwise.
        assertNull(dao.rows.getValue(BOOK_ID).readingStatus)
        assertEquals(
            ReadingStatus.READING,
            ReadingStatusRules.effectiveFromStored(
                dao.rows.getValue(BOOK_ID).readingStatus,
                progressPercent = 40,
                lastOpenedEpochDay = 20_400L,
            ),
        )
    }

    private companion object {
        const val BOOK_ID = "book-1"
        const val EPUB_LOCATOR =
            """{"href":"/OEBPS/chapter3.xhtml","type":"application/xhtml+xml",""" +
                """"locations":{"progression":0.42,"totalProgression":0.42}}"""
    }

    /** A row as the scanner produces it: fresh file metadata and no reading state at all. */
    private fun scannedRow(): BookEntity = BookEntity(
        id = BOOK_ID,
        uri = "content://tree/books/book-1-v2.epub",
        title = "scanned-title",
        author = "",
        language = "",
        format = BookFormat.EPUB.name,
        fileSizeBytes = 2_048L,
        coverPath = "/covers/book-1-v2.jpg",
        addedAtEpochDay = 20_600L,
    )

    /** The stored row: the user's history, as the merge receives it. */
    private fun storedRow(
        readingStatus: String?,
        progressPercent: Int,
        lastOpenedEpochDay: Long?,
        lastPage: Int = 0,
        locator: String? = null,
        spoilerHeightFraction: Float? = null,
    ): BookEntity = BookEntity(
        id = BOOK_ID,
        uri = "content://tree/books/book-1.epub",
        title = "old-title",
        author = "",
        language = "",
        format = BookFormat.EPUB.name,
        fileSizeBytes = 1_024L,
        coverPath = "/covers/book-1.jpg",
        progressPercent = progressPercent,
        lastOpenedEpochDay = lastOpenedEpochDay,
        lastPage = lastPage,
        locator = locator,
        spoilerHeightFraction = spoilerHeightFraction,
        readingStatus = readingStatus,
        addedAtEpochDay = 20_000L,
    )
}

/**
 * A [BookDao] backed by a map, so the real [BookDao.replaceAll] merge runs against real rows.
 *
 * WHY not a recorder like the other repository tests: this test is about what survives a replace, so
 * the fake has to *store* rows and hand them back through [allBooks] — the read half of the merge.
 * `replaceAll` itself is the production implementation (inherited, not overridden), which is the
 * point: the test exercises the code path a rescan takes.
 */
private class InMemoryBookDao : FakeBookDao() {

    val rows = LinkedHashMap<String, BookEntity>()

    override fun observeAll(): Flow<List<BookEntity>> = flowOf(rows.values.toList())

    override fun observeReadingStatuses(): Flow<List<BookReadingStatusRow>> =
        flowOf(rows.values.map { BookReadingStatusRow(id = it.id, readingStatus = it.readingStatus) })

    override suspend fun allBooks(): List<BookEntity> = rows.values.toList()

    override suspend fun upsertAll(books: List<BookEntity>) {
        books.forEach { rows[it.id] = it }
    }

    override suspend fun updateReadingStatus(bookId: String, readingStatus: String?) {
        rows[bookId]?.let { rows[bookId] = it.copy(readingStatus = readingStatus) }
    }

    override suspend fun deleteStale(knownIds: Collection<String>, keepIds: Collection<String>) {
        val keep = keepIds.toSet()
        val stale = knownIds.filterNot { it in keep }
        rows.keys.removeAll(stale.toSet())
    }

    override suspend fun clearAll() = rows.clear()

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

    override suspend fun updateSpoilerHeight(bookId: String, heightFraction: Float) = Unit
}

/** A [BookmarkDao] that stores nothing: this test is about `books` rows only. */
private class RescanNoBookmarks : FakeBookmarkDao() {
    override fun observeForBook(bookId: String): Flow<List<BookmarkEntity>> = flowOf(emptyList())

    override suspend fun insert(bookmark: BookmarkEntity): Long = 0L

    override suspend fun delete(id: Long) = Unit

    override suspend fun deleteForBook(bookId: String) = Unit
}
