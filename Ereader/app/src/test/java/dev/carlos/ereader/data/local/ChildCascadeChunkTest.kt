package dev.carlos.ereader.data.local

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the chunked child cascade (M6/T16, FIX 1; the cascade rule itself is T15/S14).
 *
 * WHY this rule exists: until T16 the cascade for the books a rescan finds missing was a **per-book loop** —
 * `BookmarkDao.deleteForBook(bookId)` and `AnnotationDao.deleteForBook(bookId)` once per disappeared book, i.e.
 * 2 statements per book and 2,400 statements (248 ms in memory) to empty a 1,200-book library. The n does not
 * belong there: one `DELETE ... WHERE bookId IN (...)` per child table does the same work in a constant number
 * of statements, and the bound-variable ceiling is handled by chunking exactly like the books delete
 * ([BookDao.DELETE_CHUNK_SIZE], reused rather than duplicated).
 *
 * The two things that can go wrong and are pinned here:
 *  - the chunking is lost and the statement count grows with the library (a `WHERE bookId = ?` loop again), or
 *  - the chunking is written against the wrong list: chunking a `NOT IN` complement deletes everything instead
 *    of nothing. Every call below names a POSITIVE set of book ids, and the assertions check that set exactly.
 *
 * The fakes record the chunk each production body sends to the generated `@Query` primitive, so what is counted
 * is what Room would execute. The row-level outcome is pinned by `BookRepositoryRescanCleanupTest` (rows) and
 * `LibraryScaleRealSqliteProbeTest` (real SQLite).
 */
class ChildCascadeChunkTest {

    private val bookmarks = ChunkRecordingBookmarkDao()
    private val annotations = ChunkRecordingAnnotationDao()

    @Test
    fun `a library losing 1200 books cascades in two statements per child table`() = runBlocking {
        val gone = (1..1_200).map { "gone-$it" }

        bookmarks.deleteForBooks(gone)
        annotations.deleteForBooks(gone)

        // 900 + 300, not 1,200 statements: emptying a full-size library costs a constant.
        assertEquals("the bookmarks cascade is chunked, not per-book", listOf(900, 300), bookmarks.chunkSizes)
        assertEquals("the annotations cascade is chunked, not per-book", listOf(900, 300), annotations.chunkSizes)
        // ONE rule for both tables: the sizes are identical because both read the same constant.
        assertEquals(bookmarks.chunkSizes, annotations.chunkSizes)
        // A positive list, every id exactly once, and nothing else: a chunked complement would show up here.
        assertEquals(gone, bookmarks.deleted)
        assertEquals(gone, annotations.deleted)
    }

    @Test
    fun `no chunk exceeds sqlite's bind ceiling and the chunk size is the books one`() = runBlocking {
        bookmarks.deleteForBooks((1..2_000).map { "gone-$it" })

        assertEquals(listOf(900, 900, 200), bookmarks.chunkSizes)
        assertTrue(
            "a chunk above 999 variables throws on a minSdk 26 device: ${bookmarks.chunkSizes}",
            bookmarks.chunkSizes.all { it <= SQLITE_BIND_LIMIT },
        )
        assertEquals(
            "the cascade must reuse BookDao's chunk size instead of inventing a second one",
            BookDao.DELETE_CHUNK_SIZE,
            bookmarks.chunkSizes.max(),
        )
    }

    @Test
    fun `one disappeared book costs one statement per child table`() = runBlocking {
        bookmarks.deleteForBooks(listOf("gone-1"))
        annotations.deleteForBooks(listOf("gone-1"))

        assertEquals(listOf(1), bookmarks.chunkSizes)
        assertEquals(listOf(1), annotations.chunkSizes)
        assertEquals(listOf("gone-1"), bookmarks.deleted)
        assertEquals(listOf("gone-1"), annotations.deleted)
    }

    @Test
    fun `nothing to delete sends no statement at all`() = runBlocking {
        bookmarks.deleteForBooks(emptyList())
        annotations.deleteForBooks(emptyList())

        // An empty `DELETE ... IN ()` is invalid SQL, so the difference must be checked before the engine
        // sees anything — and a rescan that kept every book must not touch the child tables.
        assertEquals(emptyList<Int>(), bookmarks.chunkSizes)
        assertEquals(emptyList<Int>(), annotations.chunkSizes)
        assertEquals(emptyList<String>(), bookmarks.deleted)
        assertEquals(emptyList<String>(), annotations.deleted)
    }

    private companion object {
        /** SQLite's bound-variable ceiling on minSdk 26 devices (`SQLITE_MAX_VARIABLE_NUMBER`). */
        const val SQLITE_BIND_LIMIT = 999
    }
}

/** A [BookmarkDao] that records the chunks the production chunked delete issues. */
private class ChunkRecordingBookmarkDao : FakeBookmarkDao() {

    /** One entry per `DELETE FROM bookmarks WHERE bookId IN (...)` statement, in order. */
    val chunkSizes = mutableListOf<Int>()
    val deleted = mutableListOf<String>()

    override fun observeForBook(bookId: String): Flow<List<BookmarkEntity>> = flowOf(emptyList())

    override suspend fun insert(bookmark: BookmarkEntity): Long =
        throw UnsupportedOperationException("this test never inserts bookmarks")

    override suspend fun delete(id: Long) = throw UnsupportedOperationException("this test never deletes one row")

    override suspend fun deleteForBook(bookId: String) =
        throw UnsupportedOperationException("the cascade must not fall back to one statement per book")

    override suspend fun deleteForBookIds(bookIds: List<String>) {
        chunkSizes += bookIds.size
        deleted += bookIds
    }
}

/** The [AnnotationDao] twin of [ChunkRecordingBookmarkDao]. */
private class ChunkRecordingAnnotationDao : FakeAnnotationDao() {

    val chunkSizes = mutableListOf<Int>()
    val deleted = mutableListOf<String>()

    override fun observeForBook(bookId: String): Flow<List<AnnotationEntity>> = flowOf(emptyList())

    override suspend fun insert(annotation: AnnotationEntity): Long =
        throw UnsupportedOperationException("this test never inserts annotations")

    override suspend fun updateNote(id: Long, note: String?) =
        throw UnsupportedOperationException("this test never edits a note")

    override suspend fun delete(id: Long) = throw UnsupportedOperationException("this test never deletes one row")

    override suspend fun deleteForBook(bookId: String) =
        throw UnsupportedOperationException("the cascade must not fall back to one statement per book")

    override suspend fun deleteForBookIds(bookIds: List<String>) {
        chunkSizes += bookIds.size
        deleted += bookIds
    }
}
