package dev.carlos.ereader.data

import dev.carlos.ereader.data.local.AnnotationDao
import dev.carlos.ereader.data.local.AnnotationEntity
import dev.carlos.ereader.data.local.BookDao
import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.data.local.BookReadingStatusRow
import dev.carlos.ereader.data.local.BookmarkDao
import dev.carlos.ereader.data.local.BookmarkEntity
import dev.carlos.ereader.data.local.FakeAnnotationDao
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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for deleting one book from the library (M6/T15, S14 — stored data, Risk item 1).
 *
 * WHY these exist: deleting a book is the one irreversible action in the app. It touches three tables and one
 * file, and the order between them is the whole design:
 *  - **the document goes first.** If the file cannot be deleted, nothing stored may change, or the library
 *    would drop a book that is still in the folder — and the next rescan would bring it back, so the user
 *    would see a "deleted" book reappear with its reading state gone;
 *  - only then the `books` row, its bookmarks and its annotations are removed **in one transaction**: a
 *    half-applied delete leaves bookmarks and highlights pointing at a book that no longer exists;
 *  - the cover cache is pruned last, from the ids that still exist.
 *
 * The DAOs are in-memory fakes: the subject is the repository's contract (which rows it removes, in which
 * order, inside which transaction), not SQL, and Room needs a device. The SQL itself is pinned by
 * `local.BookDaoDeleteMissingTest` and its real-SQLite probe.
 */
class BookRepositoryDeleteBookTest {

    /** Every observable step, in order: the file, the transaction, the three table deletes, the prune. */
    private val events = mutableListOf<String>()

    private val books = DeleteTestBookDao(events)
    private val bookmarks = DeleteTestBookmarkDao(events)
    private val annotations = DeleteTestAnnotationDao(events)

    /** What the fake [DocumentDeleter] answers; the production one answers "is the file gone". */
    private var fileDeleted = true
    private val prunedWith = mutableListOf<Set<String>>()

    private fun repository(): BookRepository = BookRepository(
        bookDao = books,
        bookmarkDao = bookmarks,
        annotationDao = annotations,
        scanLibrary = { throw UnsupportedOperationException("this test never scans") },
        writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        runInTransaction = { block ->
            events += "transaction:start"
            block()
            events += "transaction:end"
        },
        deleteDocument = { uri ->
            events += "document:$uri"
            fileDeleted
        },
        pruneCovers = { keepIds ->
            events += "prune:${keepIds.sorted()}"
            prunedWith += keepIds
            0
        },
    )

    @Test
    fun `deleting a book removes the document first, then the row and its children in one transaction`() = runBlocking {
        givenBook("book-1")
        givenBook("book-2")

        val result = repository().deleteBook(books.rows.getValue("book-1").toUiModel())

        assertEquals(DeleteBookResult.Deleted, result)
        assertEquals(
            "the file must be deleted before anything stored changes, the stored work must be one transaction, " +
                "and the cover prune must come last",
            listOf(
                "document:content://tree/books/book-1.epub",
                "transaction:start",
                "row:delete:book-1",
                "bookmarks:delete:book-1",
                "annotations:delete:book-1",
                "transaction:end",
                "prune:[book-2]",
            ),
            events,
        )
    }

    @Test
    fun `a document that cannot be deleted leaves every stored row untouched`() = runBlocking {
        givenBook("book-1")
        givenBook("book-2")
        givenBookmark("book-1", id = 7)
        givenAnnotation("book-1", id = 11)
        fileDeleted = false

        val result = repository().deleteBook(books.rows.getValue("book-1").toUiModel())

        assertTrue(
            "a refused file delete must report which book kept its rows, got $result",
            result is DeleteBookResult.FileNotDeleted,
        )
        assertTrue("the reason must say something", (result as DeleteBookResult.FileNotDeleted).reason.isNotBlank())
        // Nothing stored may change: not the row, not its bookmarks, not its annotations.
        assertEquals(setOf("book-1", "book-2"), books.rows.keys)
        assertEquals(listOf(7L), bookmarks.rows.map { it.id })
        assertEquals(listOf(11L), annotations.rows.map { it.id })
        // ...and the transaction never even started, nor did the cover prune.
        assertEquals(listOf("document:content://tree/books/book-1.epub"), events)
        assertEquals(emptyList<Set<String>>(), prunedWith)
    }

    @Test
    fun `a deleted book takes its bookmarks and annotations with it`() = runBlocking {
        givenBook("book-1")
        givenBook("book-2")
        givenBookmark("book-1", id = 7)
        givenBookmark("book-1", id = 8)
        givenBookmark("book-2", id = 9)
        givenAnnotation("book-1", id = 11)
        givenAnnotation("book-2", id = 12)

        val result = repository().deleteBook(books.rows.getValue("book-1").toUiModel())

        assertEquals(DeleteBookResult.Deleted, result)
        // The cascade (S14): zero child rows for the deleted book, every other book's rows untouched.
        assertEquals(emptyList<Long>(), bookmarks.rows.filter { it.bookId == "book-1" }.map { it.id })
        assertEquals(emptyList<Long>(), annotations.rows.filter { it.bookId == "book-1" }.map { it.id })
        assertEquals(listOf(9L), bookmarks.rows.map { it.id })
        assertEquals(listOf(12L), annotations.rows.map { it.id })
    }

    @Test
    fun `the deleted book's cover is pruned because its id no longer exists`() = runBlocking {
        givenBook("book-1")
        givenBook("book-2")

        repository().deleteBook(books.rows.getValue("book-1").toUiModel())

        // The prune is driven by the SURVIVING ids, so the deleted book's `<id>.jpg` is orphaned and the live
        // book's cover is not in the delete set (the file-level rule is pinned in scan.CoverPruneTest).
        assertEquals(listOf(setOf("book-2")), prunedWith)
    }

    @Test
    fun `a storage failure is reported instead of thrown`() = runBlocking {
        givenBook("book-1")
        givenBookmark("book-1", id = 7)
        givenAnnotation("book-1", id = 11)
        books.failure = IllegalStateException("disk full")

        val result = repository().deleteBook(books.rows.getValue("book-1").toUiModel())

        assertTrue(
            "a failed transaction must be reported, not crash the caller, got $result",
            result is DeleteBookResult.StorageFailed,
        )
        assertTrue(
            "the reason must carry what went wrong, got ${(result as DeleteBookResult.StorageFailed).reason}",
            result.reason.contains("disk full"),
        )
        // The row and its children are still there, and no cover was pruned for a book that still exists.
        assertEquals(setOf("book-1"), books.rows.keys)
        assertEquals(listOf(7L), bookmarks.rows.map { it.id })
        assertEquals(listOf(11L), annotations.rows.map { it.id })
        assertEquals(emptyList<Set<String>>(), prunedWith)
    }

    @Test
    fun `one delete is exactly one transaction`() = runBlocking {
        givenBook("book-1")

        repository().deleteBook(books.rows.getValue("book-1").toUiModel())

        // Pinned because the design depends on it: `@Transaction` on a DAO would only span that DAO, so the
        // three table deletes must share the repository-level transaction, and one delete must open exactly one.
        assertEquals(1, events.count { it == "transaction:start" })
        assertEquals(1, events.count { it == "transaction:end" })
    }

    private fun givenBook(id: String) {
        books.rows[id] = bookEntity(id)
    }

    private fun givenBookmark(bookId: String, id: Long) {
        bookmarks.rows += BookmarkEntity(
            id = id,
            bookId = bookId,
            locator = LOCATOR,
            label = "label-$bookId",
            createdAtEpochDay = 20_000L,
        )
    }

    private fun givenAnnotation(bookId: String, id: Long) {
        annotations.rows += AnnotationEntity(
            id = id,
            bookId = bookId,
            locator = LOCATOR,
            selectedText = "text-$bookId",
            note = null,
            createdAtEpochDay = 20_000L,
        )
    }

    private fun bookEntity(id: String): BookEntity = BookEntity(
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

    private companion object {
        const val LOCATOR =
            """{"href":"/OEBPS/chapter3.xhtml","type":"application/xhtml+xml",""" +
                """"locations":{"progression":0.42,"totalProgression":0.42}}"""
    }
}

/** A [BookDao] that stores rows and records the deletes it receives into the test's event log. */
private class DeleteTestBookDao(private val events: MutableList<String>) : FakeBookDao() {

    val rows = LinkedHashMap<String, BookEntity>()

    /** Set to make the row delete fail, as a full disk or a closed database would. */
    var failure: Exception? = null

    override fun observeAll(): Flow<List<BookEntity>> = flowOf(rows.values.toList())

    override fun observeReadingStatuses(): Flow<List<BookReadingStatusRow>> =
        flowOf(rows.values.map { BookReadingStatusRow(id = it.id, readingStatus = it.readingStatus) })

    override suspend fun allBooks(): List<BookEntity> = rows.values.toList()

    override suspend fun upsertAll(books: List<BookEntity>) {
        books.forEach { rows[it.id] = it }
    }

    override suspend fun deleteById(id: String) {
        events += "row:delete:$id"
        failure?.let { throw it }
        rows.remove(id)
    }

    override suspend fun deleteByIds(ids: List<String>) {
        events += "row:deleteMany:${ids.sorted()}"
        ids.forEach { rows.remove(it) }
    }

    override suspend fun clearAll() {
        events += "row:clearAll"
        rows.clear()
    }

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

/** A [BookmarkDao] that stores rows and records the per-book deletes it receives. */
private class DeleteTestBookmarkDao(private val events: MutableList<String>) : FakeBookmarkDao() {

    val rows = mutableListOf<BookmarkEntity>()

    override fun observeForBook(bookId: String): Flow<List<BookmarkEntity>> =
        flowOf(rows.filter { it.bookId == bookId })

    override suspend fun insert(bookmark: BookmarkEntity): Long {
        rows += bookmark
        return bookmark.id
    }

    override suspend fun delete(id: Long) {
        rows.removeAll { it.id == id }
    }

    override suspend fun deleteForBook(bookId: String) {
        events += "bookmarks:delete:$bookId"
        rows.removeAll { it.bookId == bookId }
    }
}

/** An [AnnotationDao] that stores rows and records the per-book deletes it receives. */
private class DeleteTestAnnotationDao(private val events: MutableList<String>) : FakeAnnotationDao() {

    val rows = mutableListOf<AnnotationEntity>()

    override fun observeForBook(bookId: String): Flow<List<AnnotationEntity>> =
        flowOf(rows.filter { it.bookId == bookId })

    override suspend fun insert(annotation: AnnotationEntity): Long {
        rows += annotation
        return annotation.id
    }

    override suspend fun updateNote(id: Long, note: String?) {
        rows.replaceAll { if (it.id == id) it.copy(note = note) else it }
    }

    override suspend fun delete(id: Long) {
        rows.removeAll { it.id == id }
    }

    override suspend fun deleteForBook(bookId: String) {
        events += "annotations:delete:$bookId"
        rows.removeAll { it.bookId == bookId }
    }
}
