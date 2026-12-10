package dev.carlos.ereader.data.local

import dev.carlos.ereader.model.BookFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the chunked rescan delete (M6/T15, S14/R26).
 *
 * WHY this rule exists: [BookDao.deleteMissing] used to be a single
 * `DELETE FROM books WHERE id NOT IN (:keepIds)` statement, which binds one SQL variable per id. SQLite
 * refuses a statement with more than 999 bound variables, so a library of 1,000+ books made the whole
 * rescan throw — and a rescan is the *only* way books leave the library. R26 asks the app to stay smooth
 * at 1,000+ books, so the limit is not hypothetical.
 *
 * WHY the delete has to be chunked over the *difference* and not over a `NOT IN` list: deleting the
 * complement of each chunk would delete everything the chunk did not name — the first chunk would wipe
 * the library. This test pins the safe shape twice: every chunk is a positive list of ids (never a
 * complement), and the surviving rows are exactly the keep set.
 *
 * The fake stores rows in a map and implements the chunked primitive ([BookDao.deleteByIds]), so the
 * production [BookDao.deleteMissing] body is the code under test — that body is the rule.
 */
class BookDaoDeleteMissingTest {

    private val dao = ChunkRecordingBookDao()

    @Test
    fun `a 1000+ book library is deleted in chunks that stay under sqlite's bind limit`() = runBlocking {
        // The exact shape that used to break: more kept books than SQLite's 999-variable ceiling, plus
        // 1,200 books that disappeared from the folder.
        val kept = (1..1_100).map { "keep-$it" }
        val gone = (1..1_200).map { "gone-$it" }
        (kept + gone).forEach { dao.rows[it] = book(it) }

        dao.deleteMissing(kept)

        // Observable 1: every book outside the keep set is gone, and every kept book is still there.
        assertEquals(
            "a rescan must delete exactly the books that disappeared, and nothing else",
            kept.toSet(),
            dao.rows.keys.toSet(),
        )
        // Observable 2: the work was chunked — one statement of 1,200 variables is what SQLite rejects.
        assertTrue(
            "expected the 1200 deletions to be split into several statements, got ${dao.deletedChunks.size}",
            dao.deletedChunks.size > 1,
        )
        // Observable 3: no statement carries more than SQLite's 999 bound variables.
        val oversized = dao.deletedChunks.filter { it.size > SQLITE_BIND_LIMIT }
        assertEquals("these statements would exceed sqlite's $SQLITE_BIND_LIMIT bind variables: $oversized", emptyList<List<String>>(), oversized)
        // Observable 4: the chunks name exactly the disappeared ids — each once — and never a kept one.
        // A chunked NOT IN would show up here as a chunk that leaves a kept id out of its own list.
        assertEquals(gone.toSet(), dao.deletedChunks.flatten().toSet())
        assertEquals("no id may be deleted twice", gone.size, dao.deletedChunks.flatten().size)
        assertTrue(
            "a chunk named a kept book: ${dao.deletedChunks.flatten().filter { it in kept }}",
            dao.deletedChunks.flatten().none { it in kept },
        )
    }

    @Test
    fun `a small library deletes the missing rows in one statement`() = runBlocking {
        dao.rows["kept"] = book("kept")
        dao.rows["gone"] = book("gone")

        dao.deleteMissing(listOf("kept"))

        assertEquals(setOf("kept"), dao.rows.keys)
        // Nothing to chunk: one statement with the one disappeared id.
        assertEquals(listOf(listOf("gone")), dao.deletedChunks)
    }

    @Test
    fun `a scan that finds only known books deletes nothing`() = runBlocking {
        dao.rows["kept"] = book("kept")

        dao.deleteMissing(listOf("kept"))

        assertEquals(setOf("kept"), dao.rows.keys)
        // No statement at all: an empty `DELETE ... IN ()` is invalid SQL, so the difference must be
        // checked before anything is sent to the engine.
        assertEquals(emptyList<List<String>>(), dao.deletedChunks)
    }

    private companion object {
        /** SQLite's bound-variable ceiling (SQLITE_MAX_VARIABLE_NUMBER before 3.32), in variables. */
        const val SQLITE_BIND_LIMIT = 999
    }

    private fun book(id: String): BookEntity = BookEntity(
        id = id,
        uri = "content://tree/books/$id.epub",
        title = "title-$id",
        author = "",
        language = "",
        format = BookFormat.EPUB.name,
        fileSizeBytes = 1_024L,
        coverPath = "/covers/$id.jpg",
        addedAtEpochDay = 20_000L,
    )
}

/**
 * A [BookDao] backed by a map that records the chunks the production [BookDao.deleteMissing] issues.
 *
 * WHY it does not override `deleteMissing`: the chunking *is* the rule under test, so the production body
 * has to run. [deleteByIds] is the only seam the fake replaces — the same shape Room fills in on a device.
 */
private class ChunkRecordingBookDao : FakeBookDao() {

    val rows = LinkedHashMap<String, BookEntity>()

    /** One entry per `DELETE ... WHERE id IN (...)` statement, in the order they were issued. */
    val deletedChunks = mutableListOf<List<String>>()

    override fun observeAll(): Flow<List<BookEntity>> = flowOf(rows.values.toList())

    override fun observeReadingStatuses(): Flow<List<BookReadingStatusRow>> =
        flowOf(rows.values.map { BookReadingStatusRow(id = it.id, readingStatus = it.readingStatus) })

    override suspend fun allBooks(): List<BookEntity> = rows.values.toList()

    override suspend fun upsertAll(books: List<BookEntity>) {
        books.forEach { rows[it.id] = it }
    }

    override suspend fun deleteByIds(ids: List<String>) {
        deletedChunks += ids
        ids.forEach { rows.remove(it) }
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

    override suspend fun updateReadingStatus(bookId: String, readingStatus: String?) = Unit
}
