package dev.carlos.ereader.data.backup

import dev.carlos.ereader.data.local.AnnotationEntity
import dev.carlos.ereader.data.local.BackupRestoreDao
import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.data.local.BookmarkEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The backup/restore service (M6/T11, S11 rules 2 and 3).
 *
 * WHAT is under test: the seam between the pure codec/planner and the database, driven through the real
 * `BackupRestoreDao.replaceAllReadingData` transaction body with a recording fake for its statements.
 * That is the T9 pattern (`BookRepositoryReadingStatusTest`): the fake implements only the abstract
 * queries, so the concrete `@Transaction` function really runs and its **statement order** is pinned —
 * S11 rule 3 requires reset-then-wipe-then-apply, and a plan that applied before wiping would load the
 * backup and then delete it again.
 *
 * WHY the rejection cases matter here and not only in [BackupJsonTest]: S11 says an unknown
 * format/version or malformed JSON is rejected *without touching stored data*. The codec proves the
 * rejection; this proves the rejection never reaches a write.
 */
class ReadingBackupServiceTest {

    private val dune = BookEntity(
        id = "b1",
        uri = "content://tree/books/dune.epub",
        title = "Dune",
        author = "Frank Herbert",
        language = "en",
        format = "EPUB",
        fileSizeBytes = 2048,
        coverPath = "/covers/dune.jpg",
        progressPercent = 12,
        lastOpenedEpochDay = 20_500L,
        lastPage = 3,
        locator = "LOCATOR-CURRENT",
        spoilerHeightFraction = 0.4f,
        supported = true,
        addedAtEpochDay = 20_000L,
        readingStatus = "TO_READ",
    )

    private val hobbit = BookEntity(
        id = "b2",
        uri = "content://tree/books/hobbit.pdf",
        title = "The Hobbit",
        author = "J. R. R. Tolkien",
        language = "en",
        format = "PDF",
        fileSizeBytes = 4096,
        coverPath = null,
        progressPercent = 77,
        lastOpenedEpochDay = 20_510L,
        lastPage = 88,
        locator = null,
        spoilerHeightFraction = null,
        supported = true,
        addedAtEpochDay = 20_001L,
        readingStatus = null,
    )

    private val currentBookmarks = mutableListOf(
        BookmarkEntity(id = 1, bookId = "b1", locator = "OLD-B1", label = "Chapter 1", createdAtEpochDay = 20_400L),
        BookmarkEntity(id = 2, bookId = "b2", locator = "OLD-B2", label = "Page 8", createdAtEpochDay = 20_401L),
    )

    private val currentAnnotations = mutableListOf(
        AnnotationEntity(
            id = 1,
            bookId = "b1",
            locator = "OLD-A1",
            selectedText = "an old quote",
            note = "an old note",
            createdAtEpochDay = 20_402L,
        ),
    )

    private fun dao() = FakeBackupRestoreDao(
        books = mutableListOf(dune, hobbit),
        bookmarks = currentBookmarks,
        annotations = currentAnnotations,
    )

    private val backup = ReadingBackup(
        exportedAtEpochDay = 20_612L,
        books = listOf(
            BackupBookReading(
                title = "Dune",
                author = "Frank Herbert",
                format = "EPUB",
                progressPercent = 42,
                lastPage = 7,
                locator = "LOCATOR-BACKUP",
                lastOpenedEpochDay = 20_600L,
                readingStatus = "READING",
                bookmarks = listOf(
                    BackupBookmark(locator = "NEW-B1", label = "Chapter 2", createdAtEpochDay = 20_550L),
                    BackupBookmark(locator = "NEW-B2", label = "Chapter 9", createdAtEpochDay = 20_551L),
                ),
                annotations = listOf(
                    // A blank note must land as NULL, exactly like a note saved from the reader (T10a).
                    BackupAnnotation(locator = "NEW-A1", selectedText = "the sea", note = "   ", createdAtEpochDay = 20_552L),
                ),
            ),
            // No such book in this library: skipped and reported, never invented as a new row.
            BackupBookReading(
                title = "A Book Deleted Since",
                author = "Nobody",
                format = "PDF",
                progressPercent = 90,
                lastPage = 400,
                locator = null,
                lastOpenedEpochDay = 20_000L,
                readingStatus = "FINISHED",
                bookmarks = emptyList(),
                annotations = emptyList(),
            ),
        ),
    )

    @Test
    fun `an export carries every book with its reading data, bookmarks and annotations`() = runBlocking {
        val service = ReadingBackupService(dao())

        val decoded = BackupJson.decode(service.exportJson(todayEpochDay = 20_612L))

        assertEquals(
            BackupDecode.Decoded(
                ReadingBackup(
                    exportedAtEpochDay = 20_612L,
                    // Ordered by title then id, so two exports of one library are byte-identical: a
                    // backup the user is asked to keep should not churn on every export.
                    books = listOf(
                        BackupBookReading(
                            title = "Dune",
                            author = "Frank Herbert",
                            format = "EPUB",
                            progressPercent = 12,
                            lastPage = 3,
                            locator = "LOCATOR-CURRENT",
                            lastOpenedEpochDay = 20_500L,
                            readingStatus = "TO_READ",
                            bookmarks = listOf(
                                BackupBookmark(locator = "OLD-B1", label = "Chapter 1", createdAtEpochDay = 20_400L),
                            ),
                            annotations = listOf(
                                BackupAnnotation(
                                    locator = "OLD-A1",
                                    selectedText = "an old quote",
                                    note = "an old note",
                                    createdAtEpochDay = 20_402L,
                                ),
                            ),
                        ),
                        BackupBookReading(
                            title = "The Hobbit",
                            author = "J. R. R. Tolkien",
                            format = "PDF",
                            progressPercent = 77,
                            lastPage = 88,
                            locator = null,
                            lastOpenedEpochDay = 20_510L,
                            readingStatus = null,
                            bookmarks = listOf(
                                BackupBookmark(locator = "OLD-B2", label = "Page 8", createdAtEpochDay = 20_401L),
                            ),
                            annotations = emptyList(),
                        ),
                    ),
                ),
            ),
            decoded,
        )
    }

    @Test
    fun `an export of an empty library is still a valid backup`() = runBlocking {
        val service = ReadingBackupService(FakeBackupRestoreDao())

        val json = service.exportJson(todayEpochDay = 20_612L)

        assertEquals(
            BackupDecode.Decoded(ReadingBackup(exportedAtEpochDay = 20_612L, books = emptyList())),
            BackupJson.decode(json),
        )
    }

    @Test
    fun `a bookmark of a book that is no longer in the library is not exported`() = runBlocking {
        // A row whose book is gone is unreachable (nothing opens that book again) and any restore wipes it
        // anyway. Carrying it into the backup would invent a book entry the restore then has to skip.
        val orphanDao = dao().apply {
            bookmarks += BookmarkEntity(id = 3, bookId = "gone", locator = "ORPHAN", label = "", createdAtEpochDay = 1L)
        }
        val service = ReadingBackupService(orphanDao)

        val decoded = BackupJson.decode(service.exportJson(todayEpochDay = 20_612L))

        assertTrue(decoded is BackupDecode.Decoded)
        val books = (decoded as BackupDecode.Decoded).backup.books
        assertEquals(listOf("Dune", "The Hobbit"), books.map { it.title })
        assertTrue(
            "the orphan bookmark must not appear anywhere",
            books.flatMap { it.bookmarks }.none { it.locator == "ORPHAN" },
        )
    }

    @Test
    fun `a rejected backup is never applied and leaves the stored data alone`() = runBlocking {
        val dao = dao()
        val service = ReadingBackupService(dao)
        val before = service.exportJson(todayEpochDay = 20_612L)

        val rejected = listOf(
            """{"format":"other","version":1,"exportedAtEpochDay":1,"books":[]}""",
            """{"format":"ereader-backup","version":9,"exportedAtEpochDay":1,"books":[]}""",
            "not json",
        ).map { json -> service.preview(json) }

        assertEquals(
            listOf(
                RestorePreview.Rejected(BackupRejection.UNKNOWN_FORMAT),
                RestorePreview.Rejected(BackupRejection.UNKNOWN_VERSION),
                RestorePreview.Rejected(BackupRejection.MALFORMED),
            ),
            rejected,
        )
        // The whole point of rejecting before planning: no statement reached the database.
        assertEquals("a rejected backup must not write anything", emptyList<String>(), dao.operations)
        assertEquals(
            "a rejected backup must not change any stored value",
            before,
            service.exportJson(todayEpochDay = 20_612L),
        )
    }

    @Test
    fun `the preview returns the plan the confirmation dialog shows`() = runBlocking {
        val service = ReadingBackupService(dao())

        val preview = service.preview(BackupJson.encode(backup))

        assertTrue("a valid backup must produce a plan: $preview", preview is RestorePreview.Ready)
        val plan = (preview as RestorePreview.Ready).plan
        assertEquals(2, plan.resetBookCount)
        assertEquals(2, plan.wipedBookmarkCount)
        assertEquals(1, plan.wipedAnnotationCount)
        assertEquals(5, plan.wipedRecordCount)
        assertEquals(listOf("b1"), plan.matches.map { it.bookId })
        assertEquals(4, plan.loadedRecordCount)
        assertEquals(1, plan.skippedCount)
    }

    @Test
    fun `a restore resets, wipes and then applies the matched rows in that order`() = runBlocking {
        val dao = dao()
        val service = ReadingBackupService(dao)

        val applied = service.restore(backup)

        // S11 rule 3 order: reset every current book, delete every bookmark/annotation row, then apply the
        // matching backup rows. Applying before wiping would load the backup and delete it again.
        assertEquals(
            listOf(
                "reset-all-books",
                "wipe-bookmarks",
                "wipe-annotations",
                "apply:b1",
                "insert-bookmarks:2",
                "insert-annotations:1",
            ),
            dao.operations,
        )
        assertEquals(listOf("b1"), applied.matches.map { it.bookId })
        assertEquals(listOf("A Book Deleted Since"), applied.unmatched.map { it.title })

        // The matched book carries the backup's reading data...
        assertEquals(dune.copy(
            progressPercent = 42,
            lastPage = 7,
            locator = "LOCATOR-BACKUP",
            lastOpenedEpochDay = 20_600L,
            readingStatus = "READING",
        ), dao.books.first { it.id == "b1" })
        // ...the unmatched book is reset to the documented defaults...
        assertEquals(hobbit.copy(
            progressPercent = 0,
            lastPage = 0,
            locator = null,
            lastOpenedEpochDay = null,
            readingStatus = null,
        ), dao.books.first { it.id == "b2" })
        // ...and the per-book anti-spoiler height is NOT reading data (S11's scope list), so it stays.
        assertEquals(0.4f, dao.books.first { it.id == "b1" }.spoilerHeightFraction!!, 0.0001f)
        // The lists hold exactly the backup's rows, re-keyed to the current book id.
        assertEquals(
            listOf(
                BookmarkEntity(id = 3, bookId = "b1", locator = "NEW-B1", label = "Chapter 2", createdAtEpochDay = 20_550L),
                BookmarkEntity(id = 4, bookId = "b1", locator = "NEW-B2", label = "Chapter 9", createdAtEpochDay = 20_551L),
            ),
            dao.bookmarks,
        )
        assertEquals(
            listOf(
                AnnotationEntity(
                    id = 2,
                    bookId = "b1",
                    locator = "NEW-A1",
                    selectedText = "the sea",
                    note = null,
                    createdAtEpochDay = 20_552L,
                ),
            ),
            dao.annotations,
        )
    }

    @Test
    fun `an empty backup wipes the reading data of every book`() = runBlocking {
        val dao = dao()
        val service = ReadingBackupService(dao)

        val applied = service.restore(ReadingBackup(exportedAtEpochDay = 20_612L, books = emptyList()))

        assertEquals(listOf("reset-all-books", "wipe-bookmarks", "wipe-annotations"), dao.operations)
        assertEquals(0, applied.loadedRecordCount)
        assertTrue("every list row is gone", dao.bookmarks.isEmpty() && dao.annotations.isEmpty())
        assertTrue(
            "every book is back to 'never opened'",
            dao.books.all { it.progressPercent == 0 && it.lastOpenedEpochDay == null && it.locator == null },
        )
    }
}

/**
 * [BackupRestoreDao] with its statements recorded instead of executed.
 *
 * The seven primitives below are the abstract queries; the concrete `@Transaction replaceAllReadingData`
 * is deliberately NOT overridden, so the production statement order and the backup-to-entity mapping run
 * for real in every test above. Row ids are handed out the way SQLite's AUTOINCREMENT does (monotonic, no
 * reuse), which is what the assertions on the restored rows pin.
 */
private class FakeBackupRestoreDao(
    var books: MutableList<BookEntity> = mutableListOf(),
    var bookmarks: MutableList<BookmarkEntity> = mutableListOf(),
    var annotations: MutableList<AnnotationEntity> = mutableListOf(),
) : BackupRestoreDao() {

    val operations = mutableListOf<String>()

    // SQLite's AUTOINCREMENT keeps handing out fresh ids after a DELETE FROM, so a restored row is never
    // written where the wiped one used to be. The fakes model that with a sequence per table.
    private var bookmarkSequence: Long = bookmarks.maxOfOrNull { it.id } ?: 0L
    private var annotationSequence: Long = annotations.maxOfOrNull { it.id } ?: 0L

    override suspend fun allBooks(): List<BookEntity> = books.toList()

    override suspend fun allBookmarks(): List<BookmarkEntity> = bookmarks.toList()

    override suspend fun allAnnotations(): List<AnnotationEntity> = annotations.toList()

    override suspend fun bookmarkCount(): Int = bookmarks.size

    override suspend fun annotationCount(): Int = annotations.size

    override suspend fun resetAllBookReadingData() {
        operations += "reset-all-books"
        books = books.map {
            it.copy(
                progressPercent = 0,
                lastPage = 0,
                locator = null,
                lastOpenedEpochDay = null,
                readingStatus = null,
            )
        }.toMutableList()
    }

    override suspend fun deleteAllBookmarks() {
        operations += "wipe-bookmarks"
        bookmarks.clear()
    }

    override suspend fun deleteAllAnnotations() {
        operations += "wipe-annotations"
        annotations.clear()
    }

    override suspend fun applyBookReading(
        bookId: String,
        progressPercent: Int,
        lastPage: Int,
        locator: String?,
        lastOpenedEpochDay: Long?,
        readingStatus: String?,
    ) {
        operations += "apply:$bookId"
        books = books.map {
            if (it.id != bookId) {
                it
            } else {
                it.copy(
                    progressPercent = progressPercent,
                    lastPage = lastPage,
                    locator = locator,
                    lastOpenedEpochDay = lastOpenedEpochDay,
                    readingStatus = readingStatus,
                )
            }
        }.toMutableList()
    }

    override suspend fun insertBookmarks(bookmarks: List<BookmarkEntity>) {
        operations += "insert-bookmarks:${bookmarks.size}"
        this.bookmarks += bookmarks.map { it.copy(id = ++bookmarkSequence) }
    }

    override suspend fun insertAnnotations(annotations: List<AnnotationEntity>) {
        operations += "insert-annotations:${annotations.size}"
        this.annotations += annotations.map { it.copy(id = ++annotationSequence) }
    }
}
