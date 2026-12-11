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
 * JVM tests for the cleanup a rescan performs (M6/T15, S14 "cascade-delete bookmarks when a book is deleted"
 * and "prune orphan cover JPEGs").
 *
 * WHY through the repository: a rescan is the only other way a book leaves the library (the user deletes the
 * file, or the folder stops being granted). Before this rule, a rescan deleted the `books` row and left the
 * bookmarks, the annotations and the cover JPEG behind forever — invisible rows that come back if the same file
 * is scanned again, and disk that never shrinks.
 *
 * The rules pinned here:
 *  - a book that disappeared takes its bookmarks and its annotations with it, and a book that is still there
 *    keeps every one of them;
 *  - the replace of the library and the child cleanup happen **in one transaction**, so no reader ever observes
 *    orphan rows or a half-replaced library;
 *  - the empty-scan path (`clearAll`) clears the child tables too, because "the folder now has no books" is the
 *    same disappearance, only at full size;
 *  - the cover prune is driven by the ids that **survived**, so an orphan JPEG goes and a live book's cover is
 *    never a candidate (the file-level rule is `scan.CoverPruneTest`).
 */
class BookRepositoryRescanCleanupTest {

    private val events = mutableListOf<String>()

    private val books = RescanCleanupBookDao(events)
    private val bookmarks = RescanCleanupBookmarkDao(events)
    private val annotations = RescanCleanupAnnotationDao(events)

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
        // A rescan never deletes a document: the files are already gone (that is why the book disappeared).
        deleteDocument = { throw UnsupportedOperationException("a rescan must not delete documents") },
        pruneCovers = { keepIds ->
            events += "prune:${keepIds.sorted()}"
            prunedWith += keepIds
            0
        },
    )

    @Test
    fun `a rescan removes the bookmarks and annotations of every book that disappeared`() = runBlocking {
        givenStoredBook("book-1")
        givenStoredBook("book-2")
        givenBookmark("book-1", id = 7)
        givenBookmark("book-2", id = 8)
        givenAnnotation("book-1", id = 11)
        givenAnnotation("book-2", id = 12)

        // The folder still holds book-1; book-2's file is gone.
        repository().replaceAll(listOf(scannedBook("book-1")))

        assertEquals(setOf("book-1"), books.rows.keys)
        assertEquals("a disappeared book must take its bookmarks", listOf(7L), bookmarks.rows.map { it.id })
        assertEquals("a disappeared book must take its annotations", listOf(11L), annotations.rows.map { it.id })
        // The surviving book keeps its own rows untouched (the cascade is per book, not "clear everything").
        assertEquals("book-1", bookmarks.rows.single().bookId)
        assertEquals("book-1", annotations.rows.single().bookId)
    }

    @Test
    fun `a scan that finds no books clears the child tables too`() = runBlocking {
        givenStoredBook("book-1")
        givenBookmark("book-1", id = 7)
        givenAnnotation("book-1", id = 11)

        repository().replaceAll(emptyList())

        assertEquals(emptySet<String>(), books.rows.keys)
        // The empty-scan path takes `clearAll()` instead of the per-book delete; the child tables must still end
        // up empty, or "the folder is empty" would leave bookmarks no book can reach.
        assertEquals(emptyList<Long>(), bookmarks.rows.map { it.id })
        assertEquals(emptyList<Long>(), annotations.rows.map { it.id })
    }

    @Test
    fun `the child cleanup and the library replace are one transaction`() = runBlocking {
        givenStoredBook("book-1")
        givenStoredBook("book-2")
        givenBookmark("book-2", id = 8)
        givenAnnotation("book-2", id = 12)

        repository().replaceAll(listOf(scannedBook("book-1")))

        assertEquals(1, events.count { it == "transaction:start" })
        assertEquals(1, events.count { it == "transaction:end" })
        val start = events.indexOf("transaction:start")
        val end = events.indexOf("transaction:end")
        // Both halves inside the single transaction: the library write and the child deletes. Outside it, a reader
        // could observe the replaced library with the orphan rows still there (or the reverse).
        assertTrue("the library replace must run inside the transaction: $events", events.indexOf("row:upsert") in (start + 1) until end)
        assertTrue("the child cleanup must run inside the transaction: $events", events.indexOf("bookmarks:deleteMany:[book-2]") in (start + 1) until end)
        assertTrue("the child cleanup must run inside the transaction: $events", events.indexOf("annotations:deleteMany:[book-2]") in (start + 1) until end)
    }

    @Test
    fun `a rescan that loses several books issues one chunked delete per child table`() = runBlocking {
        listOf("book-1", "book-2", "book-3", "book-4").forEach { givenStoredBook(it) }
        givenBookmark("book-1", id = 9)
        givenAnnotation("book-1", id = 19)
        listOf("book-2", "book-3", "book-4").forEachIndexed { index, id ->
            givenBookmark(id, id = 10L + index)
            givenAnnotation(id, id = 20L + index)
        }

        // The folder now holds book-1 only: three books disappeared in one rescan.
        repository().replaceAll(listOf(scannedBook("book-1")))

        // T16 FIX 1: the cascade names every vanished book in ONE statement per child table, instead of one
        // statement per book and per table (which was 6 statements here and 2,400 at 1,200 books).
        assertEquals(
            "the cascade must be one chunked call per child table, not one call per book",
            listOf("bookmarks:deleteMany:[book-2, book-3, book-4]", "annotations:deleteMany:[book-2, book-3, book-4]"),
            events.filter { it.startsWith("bookmarks:deleteMany") || it.startsWith("annotations:deleteMany") },
        )
        // ...and exactly the same rows end up deleted as before the change: the survivors keep theirs.
        assertEquals(listOf(9L), bookmarks.rows.map { it.id })
        assertEquals(listOf(19L), annotations.rows.map { it.id })
    }

    @Test
    fun `a rescan prunes the covers of books that no longer exist and keeps the live ones`() = runBlocking {
        givenStoredBook("book-1")
        givenStoredBook("book-2")

        repository().replaceAll(listOf(scannedBook("book-1")))

        // The keep set is exactly the surviving library: book-2's `<id>.jpg` is orphaned, book-1's is protected.
        assertEquals(listOf(setOf("book-1")), prunedWith)
    }

    @Test
    fun `a scan that finds no books prunes every cover`() = runBlocking {
        givenStoredBook("book-1")

        repository().replaceAll(emptyList())

        assertEquals(listOf(emptySet<String>()), prunedWith)
    }

    private fun givenStoredBook(id: String) {
        books.rows[id] = storedBook(id)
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

    private fun storedBook(id: String): BookEntity = BookEntity(
        id = id,
        uri = "content://tree/books/$id.epub",
        title = "old-title-$id",
        author = "",
        language = "",
        format = BookFormat.EPUB.name,
        fileSizeBytes = 1_024L,
        coverPath = "/covers/$id.jpg",
        addedAtEpochDay = 20_000L,
    )

    /** A row as the scanner produces it: fresh file metadata. */
    private fun scannedBook(id: String): BookEntity = storedBook(id).copy(
        uri = "content://tree/books/$id-v2.epub",
        title = "scanned-title-$id",
        addedAtEpochDay = 20_600L,
    )

    private companion object {
        const val LOCATOR =
            """{"href":"/OEBPS/chapter3.xhtml","type":"application/xhtml+xml",""" +
                """"locations":{"progression":0.42,"totalProgression":0.42}}"""
    }
}

/** A [BookDao] that stores rows, so the real `replaceAll` / `deleteMissing` Kotlin bodies run. */
private class RescanCleanupBookDao(private val events: MutableList<String>) : FakeBookDao() {

    val rows = LinkedHashMap<String, BookEntity>()

    override fun observeAll(): Flow<List<BookEntity>> = flowOf(rows.values.toList())

    override fun observeReadingStatuses(): Flow<List<BookReadingStatusRow>> =
        flowOf(rows.values.map { BookReadingStatusRow(id = it.id, readingStatus = it.readingStatus) })

    override suspend fun allBooks(): List<BookEntity> = rows.values.toList()

    override suspend fun upsertAll(books: List<BookEntity>) {
        events += "row:upsert"
        books.forEach { rows[it.id] = it }
    }

    override suspend fun deleteByIds(ids: List<String>) {
        events += "row:deleteMany"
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

/** A [BookmarkDao] that stores rows and records the chunked deletes it receives. */
private class RescanCleanupBookmarkDao(private val events: MutableList<String>) : FakeBookmarkDao() {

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

    override suspend fun deleteForBookIds(bookIds: List<String>) {
        events += "bookmarks:deleteMany:${bookIds.sorted()}"
        rows.removeAll { it.bookId in bookIds }
    }
}

/** An [AnnotationDao] that stores rows and records the chunked deletes it receives. */
private class RescanCleanupAnnotationDao(private val events: MutableList<String>) : FakeAnnotationDao() {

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

    override suspend fun deleteForBookIds(bookIds: List<String>) {
        events += "annotations:deleteMany:${bookIds.sorted()}"
        rows.removeAll { it.bookId in bookIds }
    }
}
