package dev.carlos.ereader.data.backup

import dev.carlos.ereader.data.local.AnnotationEntity
import dev.carlos.ereader.data.local.BackupRestoreDao
import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.data.local.BookmarkEntity
import dev.carlos.ereader.data.local.ShelfBookEntity
import dev.carlos.ereader.data.local.ShelfEntity
import dev.carlos.ereader.model.ShelfDisplayMode
import dev.carlos.ereader.model.ShelfPalette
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

    /**
     * The service wired the way the graph wires it (M9/T2): the reading-data DAO, the shelf DAO (sharing the
     * same statement log, so the order of one restore is pinnable) and the transaction seam, which runs the
     * block inline unless a test wants to count the transactions.
     */
    private fun service(
        dao: FakeBackupRestoreDao,
        shelfDao: TestShelfDao = TestShelfDao(libraryBooks = { dao.books }, operations = dao.operations),
        runInTransaction: suspend (suspend () -> Unit) -> Unit = { block -> block() },
    ): ReadingBackupService = ReadingBackupService(dao, shelfDao, runInTransaction)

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
        val service = service(dao())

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
        val service = service(FakeBackupRestoreDao())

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
        val service = service(orphanDao)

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
        val service = service(dao)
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
        val service = service(dao())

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
        val service = service(dao)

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
                // M9/T2: this document carries no shelves, so the shelf replace-all is its wipe and nothing more.
                "wipe-shelves",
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
        val service = service(dao)

        val applied = service.restore(ReadingBackup(exportedAtEpochDay = 20_612L, books = emptyList()))

        // M9/T2: a backup with nothing in it still replaces the shelves — with the empty set.
        assertEquals(
            listOf("reset-all-books", "wipe-bookmarks", "wipe-annotations", "wipe-shelves"),
            dao.operations,
        )
        assertEquals(0, applied.loadedRecordCount)
        assertTrue("every list row is gone", dao.bookmarks.isEmpty() && dao.annotations.isEmpty())
        assertTrue(
            "every book is back to 'never opened'",
            dao.books.all { it.progressPercent == 0 && it.lastOpenedEpochDay == null && it.locator == null },
        )
    }

    // ---------------------------------------------------------------------------------------------
    // M9/T2 (S7): shelves travel in VERSION 2, restoring replace-all like the reading data.
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `an export carries the user's shelves with their palette keys, links and display modes`() = runBlocking {
        val dao = dao()
        val shelfDao = TestShelfDao(
            libraryBooks = { dao.books },
            shelves = listOf(
                // Deliberately out of id order: the export follows the shelf list's own order (creation
                // day, then id), so two exports of one library are byte-identical.
                ShelfEntity(id = 2, name = "To read", paletteKey = "plum", createdAtEpochDay = 20_601L),
                ShelfEntity(id = 1, name = "Cozy Classics", paletteKey = "sage", createdAtEpochDay = 20_600L),
                // An unknown stored palette key or display mode is exported as the value this build
                // understands, the same way an unknown reading status is exported as "auto".
                ShelfEntity(id = 3, name = "Future", paletteKey = "hologram", createdAtEpochDay = 20_602L),
            ),
            links = listOf(
                ShelfBookEntity(id = 1, shelfId = 1, bookId = "b1", displayMode = "SPINE"),
                ShelfBookEntity(id = 2, shelfId = 1, bookId = "b2", displayMode = "COVER"),
                ShelfBookEntity(id = 3, shelfId = 3, bookId = "b1", displayMode = "SIDEWAYS"),
            ),
        )

        val decoded = BackupJson.decode(ReadingBackupService(dao, shelfDao).exportJson(todayEpochDay = 20_612L))

        assertTrue("the export must decode: $decoded", decoded is BackupDecode.Decoded)
        assertEquals(
            listOf(
                BackupShelf(
                    name = "Cozy Classics",
                    paletteKey = "sage",
                    createdAtEpochDay = 20_600L,
                    books = listOf(
                        // The link names its book by the identity the reading data already uses, never by
                        // this device's id.
                        BackupShelfBook(title = "Dune", author = "Frank Herbert", format = "EPUB", displayMode = "SPINE"),
                        BackupShelfBook(title = "The Hobbit", author = "J. R. R. Tolkien", format = "PDF", displayMode = "COVER"),
                    ),
                ),
                // A shelf the user created and has not filled yet is user data too.
                BackupShelf(name = "To read", paletteKey = "plum", createdAtEpochDay = 20_601L, books = emptyList()),
                BackupShelf(
                    name = "Future",
                    paletteKey = "terracotta",
                    createdAtEpochDay = 20_602L,
                    books = listOf(
                        BackupShelfBook(
                            title = "Dune",
                            author = "Frank Herbert",
                            format = "EPUB",
                            displayMode = ShelfDisplayMode.SPINE.name,
                        ),
                    ),
                ),
            ),
            (decoded as BackupDecode.Decoded).backup.shelves,
        )
    }

    @Test
    fun `a shelf link whose book is no longer in the library is not exported`() = runBlocking {
        val dao = dao()
        val shelfDao = TestShelfDao(
            libraryBooks = { dao.books },
            shelves = listOf(ShelfEntity(id = 1, name = "Classics", paletteKey = "sage", createdAtEpochDay = 20_600L)),
            links = listOf(ShelfBookEntity(id = 1, shelfId = 1, bookId = "gone", displayMode = "SPINE")),
        )

        val decoded = BackupJson.decode(ReadingBackupService(dao, shelfDao).exportJson(todayEpochDay = 20_612L))

        val shelf = (decoded as BackupDecode.Decoded).backup.shelves.single()
        assertEquals("Classics", shelf.name)
        assertTrue("a link with no book to name must not be exported", shelf.books.isEmpty())
    }

    @Test
    fun `a v2 restore replaces the shelves and their links in the same transaction as the reading data`() = runBlocking {
        val dao = dao()
        val shelfDao = TestShelfDao(
            libraryBooks = { dao.books },
            operations = dao.operations,
            shelves = listOf(ShelfEntity(id = 1, name = "Old Shelf", paletteKey = "terracotta", createdAtEpochDay = 1L)),
            links = listOf(ShelfBookEntity(id = 1, shelfId = 1, bookId = "b2", displayMode = "SPINE")),
        )
        var transactions = 0
        val service = ReadingBackupService(dao, shelfDao) { block ->
            transactions += 1
            block()
        }

        val v2 = ReadingBackup(
            exportedAtEpochDay = 20_612L,
            books = backup.books,
            shelves = listOf(
                BackupShelf(
                    name = "Cozy Classics",
                    paletteKey = "sage",
                    createdAtEpochDay = 20_590L,
                    books = listOf(
                        BackupShelfBook(title = "Dune", author = "Frank Herbert", format = "EPUB", displayMode = "SPINE"),
                    ),
                ),
                BackupShelf(
                    name = "To read",
                    paletteKey = "cedar",
                    createdAtEpochDay = 20_600L,
                    books = listOf(
                        BackupShelfBook(title = "The Hobbit", author = "J. R. R. Tolkien", format = "PDF", displayMode = "COVER"),
                    ),
                ),
            ),
        )

        val applied = service.restore(v2)

        // One restore of one approved plan: the reading data and the shelves commit together or not at all.
        assertEquals("the whole restore must be one transaction", 1, transactions)
        assertEquals(
            listOf(
                "reset-all-books",
                "wipe-bookmarks",
                "wipe-annotations",
                "apply:b1",
                "insert-bookmarks:2",
                "insert-annotations:1",
                // Replace-all, mirroring the reading data: every current shelf goes first, then the
                // backup's shelves are re-created with fresh ids (SQLite never reuses a wiped id).
                "wipe-shelves",
                "insert-shelf:Cozy Classics:sage:20590",
                "insert-link:2:b1:SPINE",
                "insert-shelf:To read:cedar:20600",
                "insert-link:3:b2:COVER",
            ),
            dao.operations,
        )
        assertEquals(listOf("Cozy Classics", "To read"), shelfDao.shelves.map { it.name })
        assertEquals(listOf("sage", "cedar"), shelfDao.shelves.map { it.paletteKey })
        assertEquals(listOf("b1", "b2"), shelfDao.links.map { it.bookId })
        assertEquals(listOf("SPINE", "COVER"), shelfDao.links.map { it.displayMode })
        // …and the book count the dialog reports is still the reading-data plan's.
        assertEquals(listOf("b1"), applied.matches.map { it.bookId })
    }

    @Test
    fun `a v1 backup still restores its reading data and yields no shelves`() = runBlocking {
        // S7: a VERSION = 1 file keeps restoring exactly as today. It carries no shelves at all, and the
        // replace-all still means "your current shelves are replaced by the (empty) set the file holds".
        val dao = dao()
        val shelfDao = TestShelfDao(
            libraryBooks = { dao.books },
            operations = dao.operations,
            shelves = listOf(ShelfEntity(id = 1, name = "Existing", paletteKey = "sage", createdAtEpochDay = 1L)),
            links = listOf(ShelfBookEntity(id = 1, shelfId = 1, bookId = "b1", displayMode = "SPINE")),
        )
        val service = ReadingBackupService(dao, shelfDao)
        val v1 = """{"format":"ereader-backup","version":1,"exportedAtEpochDay":20612,"books":[
            {"title":"Dune","author":"Frank Herbert","format":"EPUB","progressPercent":42,"lastPage":7,
            "locator":"LOCATOR-BACKUP","lastOpenedEpochDay":20600,"readingStatus":"READING",
            "bookmarks":[{"locator":"NEW-B1","label":"Chapter 2","createdAtEpochDay":20550}],
            "annotations":[]}
            ]}"""

        val preview = service.preview(v1)

        assertTrue("a v1 file must still produce a plan: $preview", preview is RestorePreview.Ready)
        val ready = preview as RestorePreview.Ready
        assertEquals("a v1 file yields no shelves", emptyList<BackupShelf>(), ready.backup.shelves)
        assertEquals(2, ready.plan.resetBookCount)
        assertEquals(1, ready.plan.loadedBookmarkCount)

        val applied = service.restore(ready.backup)

        // The reading data lands exactly as it did before the format bump…
        val restored = dao.books.first { it.id == "b1" }
        assertEquals(42, restored.progressPercent)
        assertEquals(7, restored.lastPage)
        assertEquals("LOCATOR-BACKUP", restored.locator)
        assertEquals("READING", restored.readingStatus)
        assertEquals(listOf("NEW-B1"), dao.bookmarks.map { it.locator })
        assertEquals(listOf("b1"), applied.matches.map { it.bookId })
        // …and the shelves are the empty set the file describes: wiped, with nothing loaded back.
        assertTrue("a v1 restore leaves no shelves", shelfDao.shelves.isEmpty() && shelfDao.links.isEmpty())
        assertTrue("the current shelves are wiped", dao.operations.contains("wipe-shelves"))
        assertTrue("a v1 file inserts no shelf", dao.operations.none { it.startsWith("insert-shelf") })
    }

    @Test
    fun `a shelf link whose book is not in the library is skipped and the rest of the shelf is restored`() = runBlocking {
        val dao = dao()
        val shelfDao = TestShelfDao(libraryBooks = { dao.books }, operations = dao.operations)
        val service = ReadingBackupService(dao, shelfDao)
        val backup = ReadingBackup(
            exportedAtEpochDay = 20_612L,
            books = emptyList(),
            shelves = listOf(
                BackupShelf(
                    name = "Mixed",
                    paletteKey = "sage",
                    createdAtEpochDay = 20_590L,
                    books = listOf(
                        // This book was deleted from the library since the export: skipped, never invented.
                        BackupShelfBook(title = "Gone", author = "Nobody", format = "PDF", displayMode = "SPINE"),
                        // A different format is a different book (the identity includes the format)…
                        BackupShelfBook(title = "Dune", author = "Frank Herbert", format = "PDF", displayMode = "SPINE"),
                        // …while this one matches the library's Dune.
                        BackupShelfBook(title = "Dune", author = "Frank Herbert", format = "EPUB", displayMode = "COVER"),
                    ),
                ),
            ),
        )

        service.restore(backup)

        assertEquals(listOf("Mixed"), shelfDao.shelves.map { it.name })
        assertEquals(
            "only the resolvable link is written, with its display mode",
            listOf("b1" to "COVER"),
            shelfDao.links.map { it.bookId to it.displayMode },
        )
    }

    @Test
    fun `a restored shelf normalises an unknown palette key, display mode and padded name`() = runBlocking {
        // T2: values coming from a file go through the app's own rules (ShelfNameRules, palette key
        // fallback, ShelfDisplayModeRules.fromStored), so a hand-edited file cannot store an invalid row.
        val dao = dao()
        val shelfDao = TestShelfDao(libraryBooks = { dao.books })
        val service = ReadingBackupService(dao, shelfDao)
        val backup = ReadingBackup(
            exportedAtEpochDay = 20_612L,
            books = emptyList(),
            shelves = listOf(
                BackupShelf(
                    name = "  Padded Name  ",
                    paletteKey = "neon",
                    createdAtEpochDay = 20_590L,
                    books = listOf(
                        BackupShelfBook(title = "Dune", author = "Frank Herbert", format = "EPUB", displayMode = "SIDEWAYS"),
                    ),
                ),
            ),
        )

        service.restore(backup)

        val shelf = shelfDao.shelves.single()
        assertEquals("Padded Name", shelf.name)
        assertEquals(ShelfPalette.DEFAULT.key, shelf.paletteKey)
        // b1 hashes to an odd number, so its stable default is SPINE (the same rule a new link follows).
        assertEquals(ShelfDisplayMode.SPINE.name, shelfDao.links.single().displayMode)
    }

    @Test
    fun `a shelf with a blank name is skipped and writes no row`() = runBlocking {
        // The codec already refuses a blank name; this is the second layer for a document built in code
        // (and the same rule ShelfRepository.createShelf applies): no row, no crash, the rest still restores.
        val dao = dao()
        val shelfDao = TestShelfDao(libraryBooks = { dao.books }, operations = dao.operations)
        val service = ReadingBackupService(dao, shelfDao)
        val backup = ReadingBackup(
            exportedAtEpochDay = 20_612L,
            books = emptyList(),
            shelves = listOf(
                BackupShelf(name = "   ", paletteKey = "sage", createdAtEpochDay = 1L, books = emptyList()),
                BackupShelf(name = "Kept", paletteKey = "sage", createdAtEpochDay = 2L, books = emptyList()),
            ),
        )

        service.restore(backup)

        assertEquals(listOf("Kept"), shelfDao.shelves.map { it.name })
        assertTrue(dao.operations.none { it.contains("insert-shelf:   ") })
    }

    @Test
    fun `a duplicated link in a shelf file is written once, keeping the first display mode`() = runBlocking {
        // The unique (shelfId, bookId) index is the shelf's own rule (adding a book twice is a no-op); a
        // hand-edited file that lists one book twice must not fail the whole restore on it.
        val dao = dao()
        val shelfDao = TestShelfDao(libraryBooks = { dao.books })
        val service = ReadingBackupService(dao, shelfDao)
        val backup = ReadingBackup(
            exportedAtEpochDay = 20_612L,
            books = emptyList(),
            shelves = listOf(
                BackupShelf(
                    name = "Twice",
                    paletteKey = "terracotta",
                    createdAtEpochDay = 1L,
                    books = listOf(
                        BackupShelfBook(title = "Dune", author = "Frank Herbert", format = "EPUB", displayMode = "COVER"),
                        BackupShelfBook(title = "Dune", author = "Frank Herbert", format = "EPUB", displayMode = "SPINE"),
                    ),
                ),
            ),
        )

        service.restore(backup)

        assertEquals(listOf("b1" to "COVER"), shelfDao.links.map { it.bookId to it.displayMode })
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
