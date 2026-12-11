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
 * JVM tests for the annotation half of [BookRepository] (M6/T10, S10/R19 "Highlights + notes").
 *
 * WHY these exist: the repository is the whole distance between a "Highlight"/"Note" tap and a row in
 * `annotations`, and it is three lines of delegation — the exact shape that gets a field swapped (the
 * selected text written into the locator column) without anything else noticing. The sheet would then
 * jump to nowhere and the export would print an empty quote, days later, with no error anywhere.
 *
 * The DAO is a recorder rather than Room: the subject is the repository's contract (which row it
 * writes, with which fields, on which book), not SQL, and Room needs a device. The schema side is
 * `Migration67RealSqliteProbeTest`'s job.
 *
 * Note on ordering: like bookmark writes, annotation writes are deliberately *not* queued (see
 * `saveAnnotation`), so these tests wait for the row instead of asserting an order. The sheet confirms
 * one editor at a time, so the tests issue one confirmation at a time too — an ordering assertion
 * between two writes in flight would be pinning a promise the bookmark-shaped design does not make.
 */
class BookRepositoryAnnotationWriteTest {

    private val annotations = RecordingAnnotationDao()

    private val repository = BookRepository(
        bookDao = AnnotationNoBooks(),
        bookmarkDao = AnnotationNoBookmarks(),
        annotationDao = annotations,
        // These tests never scan; a scan would need a real SAF tree on a device.
        scanLibrary = { throw UnsupportedOperationException("this test never scans") },
        writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    @Test
    fun `a highlight reaches the table as a locator plus the selected text and no note`() = runBlocking {
        repository.saveAnnotation(
            bookId = "book-1",
            locator = LOCATOR,
            selectedText = "the sea was calm",
            note = null,
            createdAtEpochDay = 20_612,
        )

        val row = withTimeout(TIMEOUT_MS) { annotations.inserted.receive() }

        assertEquals("book-1", row.bookId)
        // The locator is the annotation's whole target: a swapped field here makes the sheet untappable.
        assertEquals(LOCATOR, row.locator)
        assertEquals("the sea was calm", row.selectedText)
        // NULL is the pure highlight (S10): "highlight" and "note" are one table, and a note is only
        // the free text on top. A "" here would make the two indistinguishable in the sheet and the
        // export.
        assertEquals(null, row.note)
        assertEquals(20_612L, row.createdAtEpochDay)
        // Room generates the id: a non-zero id would claim a row that does not exist yet.
        assertEquals(0L, row.id)
    }

    @Test
    fun `a note carries its text as well as the highlight it is attached to`() = runBlocking {
        repository.saveAnnotation(
            bookId = "book-1",
            locator = LOCATOR,
            selectedText = "the sea was calm",
            note = "reminds me of chapter one",
            createdAtEpochDay = 20_613,
        )

        val row = withTimeout(TIMEOUT_MS) { annotations.inserted.receive() }

        assertEquals("reminds me of chapter one", row.note)
        assertEquals("the sea was calm", row.selectedText)
        assertEquals(LOCATOR, row.locator)
    }

    @Test
    fun `deleting an annotation reaches the table`() = runBlocking {
        repository.deleteAnnotation(id = 42)

        assertEquals(42L, withTimeout(TIMEOUT_MS) { annotations.deleted.receive() })
    }

    @Test
    fun `editing a note reaches the table on that row`() = runBlocking {
        repository.updateAnnotationNote(id = 7, note = "second thoughts")

        val edit = withTimeout(TIMEOUT_MS) { annotations.noteEdits.receive() }

        assertEquals(7L, edit.first)
        assertEquals("second thoughts", edit.second)
    }

    @Test
    fun `clearing a note turns the annotation back into a pure highlight`() = runBlocking {
        repository.updateAnnotationNote(id = 7, note = "second thoughts")
        assertEquals(7L, withTimeout(TIMEOUT_MS) { annotations.noteEdits.receive() }.first)

        repository.updateAnnotationNote(id = 7, note = null)
        val cleared = withTimeout(TIMEOUT_MS) { annotations.noteEdits.receive() }

        // NULL, not "": "no note" is the absence of text, which is what the decoration tint and the
        // export branch on. Writing "" would keep the row looking annotated-in-editor forever.
        assertEquals(7L, cleared.first)
        assertEquals(null, cleared.second)
    }

    @Test
    fun `a blank note is stored as no note at all`() = runBlocking {
        // S10: "highlight" and "note" are two actions on one table, and the difference is only the free
        // text. A user who opens the editor and confirms it empty made a highlight, not a note with no
        // words — storing "" (or "   ") would leave the row looking annotated-in-editor forever and
        // make the export print an empty note section.
        repository.saveAnnotation(
            bookId = "book-1",
            locator = LOCATOR,
            selectedText = "the sea was calm",
            note = "   ",
            createdAtEpochDay = 20_613,
        )
        assertEquals(null, withTimeout(TIMEOUT_MS) { annotations.inserted.receive() }.note)

        repository.updateAnnotationNote(id = 7, note = "")
        assertEquals(null, withTimeout(TIMEOUT_MS) { annotations.noteEdits.receive() }.second)
    }

    @Test
    fun `observing annotations asks the table for that book only`() = runBlocking {
        // No filtering, no re-sorting, no mapping in the repository: the order is a display rule and
        // the rows are what the DAO returned — exactly like bookmarks.
        val stored = listOf(
            AnnotationEntity(id = 7, bookId = "book-1", locator = LOCATOR, selectedText = "x", note = null, createdAtEpochDay = 1),
        )
        annotations.stored = stored

        assertEquals(stored, repository.observeAnnotations("book-1").toList().single())
        assertEquals(listOf("book-1"), annotations.observedBookIds)
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L

        /** A Readium locator blob with the quote anchoring the annotation, as the reader serializes it. */
        const val LOCATOR =
            """{"href":"/OEBPS/chapter3.xhtml","type":"application/xhtml+xml","text":{"before":"","highlight":"the sea was calm","after":""},""" +
                """"locations":{"progression":0.42,"totalProgression":0.42}}"""
    }
}

/**
 * Records what reached the annotation table instead of storing it.
 *
 * Hand-written instead of a mock for the same reason as `RecordingBookmarkDao`: [AnnotationDao] is an
 * abstract class Room implements, so these are five one-line overrides, and the subject is the
 * repository's contract rather than SQL.
 */
private class RecordingAnnotationDao : FakeAnnotationDao() {

    val inserted = Channel<AnnotationEntity>(capacity = Channel.UNLIMITED)
    val deleted = Channel<Long>(capacity = Channel.UNLIMITED)

    /** (id, note) pairs: the second element is null when the note was cleared. */
    val noteEdits = Channel<Pair<Long, String?>>(capacity = Channel.UNLIMITED)
    val observedBookIds = mutableListOf<String>()
    var stored: List<AnnotationEntity> = emptyList()

    override fun observeForBook(bookId: String): Flow<List<AnnotationEntity>> {
        observedBookIds += bookId
        return flowOf(stored)
    }

    override suspend fun insert(annotation: AnnotationEntity): Long {
        inserted.send(annotation)
        return 1L
    }

    override suspend fun updateNote(id: Long, note: String?) {
        noteEdits.send(id to note)
    }

    override suspend fun delete(id: Long) {
        deleted.send(id)
    }

    override suspend fun deleteForBook(bookId: String) = Unit
}

/**
 * An [AnnotationDao] that stores nothing, for the tests whose subject is another table.
 *
 * Shared by the repository suites that never touch annotations (`BookRepositoryPositionWriteTest`,
 * `BookRepositoryBookmarkWriteTest`, `BookRepositorySpoilerHeightWriteTest`,
 * `BookRepositoryReadingStatusTest`, `ReadingStatusRescanTest`): the repository now needs the DAO to
 * exist, and a second copy of five empty overrides in each file would be noise.
 */
internal object NoAnnotations : FakeAnnotationDao() {
    override fun observeForBook(bookId: String): Flow<List<AnnotationEntity>> = flowOf(emptyList())

    override suspend fun insert(annotation: AnnotationEntity): Long = 0L

    override suspend fun updateNote(id: Long, note: String?) = Unit

    override suspend fun delete(id: Long) = Unit

    override suspend fun deleteForBook(bookId: String) = Unit
}

/** A [BookDao] that stores nothing: these tests are about annotations. */
private class AnnotationNoBooks : FakeBookDao() {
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

    override suspend fun updateReadingStatus(bookId: String, readingStatus: String?) = Unit

    override fun observeReadingStatuses(): Flow<List<BookReadingStatusRow>> = flowOf(emptyList())
}

/** A [BookmarkDao] that stores nothing: these tests are about annotations, not bookmarks. */
private class AnnotationNoBookmarks : FakeBookmarkDao() {
    override fun observeForBook(bookId: String): Flow<List<BookmarkEntity>> = flowOf(emptyList())

    override suspend fun insert(bookmark: BookmarkEntity): Long = 0L

    override suspend fun delete(id: Long) = Unit

    override suspend fun deleteForBook(bookId: String) = Unit
}
