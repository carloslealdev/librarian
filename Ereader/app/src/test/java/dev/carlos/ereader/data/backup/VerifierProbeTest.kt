package dev.carlos.ereader.data.backup

import dev.carlos.ereader.data.local.AnnotationEntity
import dev.carlos.ereader.data.local.BackupRestoreDao
import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.data.local.BookmarkEntity
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The independent verifier's probes for T11, adopted into the suite (S11 rules 2-3, S17; the T2/T10
 * precedent: a probe that only lives in a verifier's scratch copy stops protecting anything the day the
 * scratch is deleted).
 *
 * WHAT they add over the shipped suites: `BackupJsonTest` pins the codec field by field,
 * `ReadingRestorePlannerTest` the matching rules, `ReadingBackupServiceTest` the statement order and
 * `RestoreRealSqliteProbeTest` the SQL on a real engine. These eight are end-to-end properties of the
 * backup *flow*, each one a promise S11 makes to the user:
 *  - (a) a hostile file is refused with its own reason and the library is never read or written;
 *  - (b) every refusal leaves the stored snapshot byte-identical (sha256 over the export of what is stored);
 *  - (c) column boundaries refuse out of range and accept inside it (nesting depth, ranges, blank locators);
 *  - (d) escaping round trips and the emitted JSON carries no raw control byte;
 *  - (e) matching trims title/author/format but never folds case;
 *  - (f) books sharing one metadata triple are claimed in id order, whatever the library list order;
 *  - (g) the plan the dialog shows is the plan the transaction applies, counts included;
 *  - (h) export→restore→export is byte-identical and the scanner-owned columns survive the restore.
 *
 * The transaction under test is the production `BackupRestoreDao.replaceAllReadingData`: the fake below
 * implements only the abstract queries (the T9 pattern), so the concrete `@Transaction` body — plan,
 * reset, wipe, apply — really runs.
 */
class VerifierProbeTest {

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

    /** A book entry with every field at a value the encoder writes unchanged (the boundaries test). */
    private val pdfBook = BackupBookReading(
        title = "Dune",
        author = "Frank Herbert",
        format = "PDF",
        progressPercent = 0,
        lastPage = 0,
        locator = null,
        lastOpenedEpochDay = null,
        readingStatus = null,
        bookmarks = emptyList(),
        annotations = emptyList(),
    )

    /** A library with reading data on every book, so a wipe or a reset would be visible. */
    private fun library() = ProbeBackupRestoreDao(
        books = mutableListOf(dune, hobbit),
        bookmarks = mutableListOf(
            BookmarkEntity(id = 1, bookId = "b1", locator = "OLD-B1", label = "Chapter 1", createdAtEpochDay = 20_400L),
            BookmarkEntity(id = 2, bookId = "b2", locator = "OLD-B2", label = "Page 8", createdAtEpochDay = 20_401L),
        ),
        annotations = mutableListOf(
            AnnotationEntity(
                id = 1,
                bookId = "b1",
                locator = "OLD-A1",
                selectedText = "an old quote",
                note = "an old note",
                createdAtEpochDay = 20_402L,
            ),
        ),
    )

    /** One matched entry (2 bookmarks, 1 annotation) plus one entry whose book is gone: 5 wiped / 4 loaded / 1 skipped. */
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
                    BackupAnnotation(locator = "NEW-A1", selectedText = "the sea", note = "a note", createdAtEpochDay = 20_552L),
                ),
            ),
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

    // ---------------------------------------------------------------------------------------------
    // (a) hostile-file rejections with reasons + zero reads/writes (S11 rule 2)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `a hostile file is refused with its own reason and the library is neither read nor written`() = runBlocking {
        val dao = library()
        val service = ReadingBackupService(dao, TestShelfDao(libraryBooks = { dao.books }))

        hostileFiles.forEach { (json, reason) ->
            assertEquals(
                "must be refused with its own reason: <$json>",
                RestorePreview.Rejected(reason),
                service.preview(json),
            )
        }

        // The preview is the only door into the restore, and a refusal must stop before it even looks at
        // the library: no read means no plan, no plan means no dialog, and a dialog is what authorizes the
        // wipe. (A "rejected" file that still read the tables could report counts from another file.)
        assertEquals("a refused file must not read the library", 0, dao.reads)
        assertEquals("a refused file must not write anything", emptyList<String>(), dao.writes)
        // And the rows are still the ones the library had.
        assertEquals(listOf(dune, hobbit), dao.books)
        assertEquals(listOf("OLD-B1", "OLD-B2"), dao.bookmarks.map { it.locator })
        assertEquals(listOf("OLD-A1"), dao.annotations.map { it.locator })
    }

    // ---------------------------------------------------------------------------------------------
    // (b) sha256 byte-identity of the stored snapshot after rejections (S11 rule 2)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `a rejected file leaves the stored snapshot byte-identical`() = runBlocking {
        val dao = library()
        val service = ReadingBackupService(dao, TestShelfDao(libraryBooks = { dao.books }))

        // The snapshot is "everything the export can see": every book row's reading data plus both list
        // tables. Hashing it catches a write of the same length and a changed null, not just a moved count.
        val before = sha256(service.exportJson(todayEpochDay = 20_612L))

        hostileFiles.forEach { (json, reason) ->
            assertEquals(RestorePreview.Rejected(reason), service.preview(json))
            assertEquals(
                "the stored snapshot changed after refusing <$json>",
                before,
                sha256(service.exportJson(todayEpochDay = 20_612L)),
            )
        }
    }

    // ---------------------------------------------------------------------------------------------
    // (c) column-boundary accept/refuse (S11 rule 2)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `a column boundary is refused outside its range and accepted inside it`() {
        // Nesting: the reader's MAX_DEPTH (32) exists so a hostile file of a million brackets answers with a
        // message instead of a StackOverflowError — which is an Error, not an Exception, so `decode`'s catch
        // would not stop it and the app would die on a file the user merely picked.
        assertEquals(
            BackupDecode.Rejected(BackupRejection.MALFORMED),
            BackupJson.decode("[".repeat(100_000)),
        )
        assertEquals(
            BackupDecode.Rejected(BackupRejection.MALFORMED),
            BackupJson.decode("[".repeat(40) + "]".repeat(40)),
        )

        // Inside the documented ranges: accepted, and every value arrives unchanged.
        val insideTheRange = listOf(
            pdfBook.copy(progressPercent = 0, lastPage = 0, lastOpenedEpochDay = 0L),
            pdfBook.copy(progressPercent = 100, lastPage = Int.MAX_VALUE),
            // An empty metadata field is a boundary value, not damage: the scanner can meet a file with no
            // title, and clearing the field must not make a backup unrestorable.
            pdfBook.copy(title = "", author = ""),
        )
        insideTheRange.forEach { book ->
            val document = BackupJson.encode(ReadingBackup(exportedAtEpochDay = 0L, books = listOf(book)))
            assertEquals(
                "a value inside the documented range must be accepted: $book",
                BackupDecode.Decoded(ReadingBackup(exportedAtEpochDay = 0L, books = listOf(book))),
                BackupJson.decode(document),
            )
        }

        val outsideTheRange = listOf(
            // The columns' ranges: a 101% progress or a negative page is a value the app's own writers
            // cannot produce, and a long that does not fit the Int column must not be truncated into one.
            backupWithBook(pdfBook.copy(progressPercent = 101)),
            backupWithBook(pdfBook.copy(progressPercent = -1)),
            backupWithBook(pdfBook.copy(lastPage = -1)),
            rawBook(lastPage = "2147483648"),
            // A blank locator restores a bookmark/annotation row that can never be jumped to or drawn.
            rawBook(bookmarks = """[{"locator":"   ","label":"Chapter 1","createdAtEpochDay":1}]"""),
            rawBook(bookmarks = """[{"locator":"","label":"","createdAtEpochDay":1}]"""),
            rawBook(annotations = """[{"locator":"","selectedText":"quote","note":null,"createdAtEpochDay":1}]"""),
        )
        outsideTheRange.forEach { document ->
            assertEquals(
                "must be refused as malformed: <$document>",
                BackupDecode.Rejected(BackupRejection.MALFORMED),
                BackupJson.decode(document),
            )
        }
    }

    // ---------------------------------------------------------------------------------------------
    // (d) escaping round trip + no raw control byte (S11 rule 2)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `a backup full of special characters round trips with no raw control byte in the file`() {
        // Every character class a book can carry: the JSON quote and backslash, the whitespace escapes,
        // characters below 0x20 (NUL and the unit separator), DEL, a surrogate pair (emoji) and U+2028.
        // Its purpose is that a title or a highlighted quote can never end a string early or make the file
        // unreadable by another JSON parser.
        val nasty = "quote: \" backslash: \\ newline: \n carriage: \r tab: \t " +
            "nul: \u0000 unit-separator: \u001F delete: \u007F emoji: \uD83D\uDCDA line-separator: \u2028"
        val nastyBackup = ReadingBackup(
            exportedAtEpochDay = 20_612L,
            books = listOf(
                pdfBook.copy(
                    title = nasty,
                    author = nasty,
                    locator = nasty,
                    bookmarks = listOf(BackupBookmark(locator = nasty, label = nasty, createdAtEpochDay = 20_550L)),
                    annotations = listOf(
                        BackupAnnotation(locator = nasty, selectedText = nasty, note = nasty, createdAtEpochDay = 20_552L),
                    ),
                ),
            ),
        )

        val json = BackupJson.encode(nastyBackup)

        // No raw control byte: anything below 0x20 is invalid inside a JSON string, so the writer escapes
        // every one of them (DEL and U+2028 are legal raw and are covered by the round trip below).
        assertEquals(
            "the encoder must escape every character below 0x20",
            "",
            json.filter { it < ' ' },
        )
        // The escapes are the ones every JSON parser understands, not a private dialect.
        assertTrue("a quote is escaped: $json", json.contains("\\\""))
        assertTrue("a backslash is escaped", json.contains("\\\\"))
        assertTrue("a newline is \\n", json.contains("\\n"))
        assertTrue("NUL is \\u0000", json.contains("\\u0000"))
        assertTrue("U+001F is \\u001f", json.contains("\\u001f"))
        assertTrue("an emoji survives as its own characters", json.contains("\uD83D\uDCDA"))
        assertTrue("U+2028 survives", json.contains("\u2028"))

        // And the whole document reads back to exactly the model that was written.
        assertEquals(BackupDecode.Decoded(nastyBackup), BackupJson.decode(json))
    }

    // ---------------------------------------------------------------------------------------------
    // (e) trim-but-no-case-fold matching (ReadingRestorePlanner)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `matching trims title author and format but never folds case`() {
        val snapshot = LibraryReadingSnapshot(
            books = listOf(
                // Metadata as a scanner may have left it: padding on the author.
                CurrentLibraryBook(id = "b1", title = "Dune", author = "Frank Herbert  ", format = "EPUB"),
                // Same title and author, other format: the format is part of the identity (S11 rule 1).
                CurrentLibraryBook(id = "b3", title = "Dune", author = "Frank Herbert", format = "PDF"),
                // Padding on the title, and an accent that a case- or diacritic-folding match would blur.
                CurrentLibraryBook(id = "b2", title = "  café ", author = "Ana", format = "PDF"),
                CurrentLibraryBook(id = "b4", title = "Emma", author = "Jane Austen", format = "EPUB"),
                CurrentLibraryBook(id = "b5", title = "Middlemarch", author = "George Eliot", format = "EPUB"),
            ),
            bookmarkCount = 0,
            annotationCount = 0,
        )
        val entries = listOf(
            entry(title = " Dune ", author = "Frank Herbert", format = "EPUB"),
            entry(title = "Dune", author = "Frank Herbert", format = "PDF"),
            entry(title = "café", author = "Ana", format = "PDF"),
            entry(title = "DUNE", author = "Frank Herbert", format = "EPUB"),
            entry(title = "Emma", author = "JANE AUSTEN", format = "EPUB"),
            entry(title = "Middlemarch", author = "George Eliot", format = "epub"),
        )

        val plan = ReadingRestorePlanner.plan(
            snapshot = snapshot,
            backup = ReadingBackup(exportedAtEpochDay = 20_612L, books = entries),
        )

        // Trimmed title/author/format match (metadata is not normalized on the way in, so a trailing space
        // must not cost a book its bookmarks), and the format keeps the EPUB and the PDF apart.
        assertEquals(listOf("b1", "b3", "b2"), plan.matches.map { it.bookId })
        // Case is NOT folded and is not diacritic-folded, in any of the three fields: folding could merge
        // two genuinely different books into one, which for a replace-all means loading one book's
        // bookmarks onto another.
        assertEquals(
            listOf("DUNE", "Emma", "Middlemarch"),
            plan.unmatched.map { it.title },
        )
    }

    // ---------------------------------------------------------------------------------------------
    // (f) first-unclaimed id-order determinism
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `two books sharing one metadata triple are claimed in id order whatever the list order`() {
        // Two current rows with one metadata triple are real (two scans of two copies of the same file), and
        // a backup can carry the same triple twice. Without a rule the restored state would depend on
        // iteration order; the rule is "each entry claims the first unclaimed book by id".
        val byIdThenTitle = listOf(
            CurrentLibraryBook(id = "b2", title = "Dune", author = "Frank Herbert", format = "EPUB"),
            CurrentLibraryBook(id = "b1", title = "Dune", author = "Frank Herbert", format = "EPUB"),
        )
        val tripleEntries = listOf(
            entry(title = "Dune", author = "Frank Herbert", format = "EPUB", progressPercent = 11),
            entry(title = "Dune", author = "Frank Herbert", format = "EPUB", progressPercent = 22),
            entry(title = "Dune", author = "Frank Herbert", format = "EPUB", progressPercent = 33),
        )
        val document = ReadingBackup(exportedAtEpochDay = 20_612L, books = tripleEntries)

        fun planOf(books: List<CurrentLibraryBook>) = ReadingRestorePlanner.plan(
            snapshot = LibraryReadingSnapshot(books = books, bookmarkCount = 0, annotationCount = 0),
            backup = document,
        )

        val forward = planOf(byIdThenTitle)
        val reversed = planOf(byIdThenTitle.reversed())

        // The same assignment both times, and it is the id order: b1 takes the first entry, b2 the second.
        assertEquals(listOf("b1", "b2"), forward.matches.map { it.bookId })
        assertEquals(listOf("b1", "b2"), reversed.matches.map { it.bookId })
        assertEquals(listOf(11, 22), forward.matches.map { it.backup.progressPercent })
        assertEquals(listOf(11, 22), reversed.matches.map { it.backup.progressPercent })
        // The entry nobody could claim is skipped and reported, never stacked onto a book twice.
        assertEquals(listOf(33), forward.unmatched.map { it.progressPercent })
        assertEquals(forward, reversed)
    }

    // ---------------------------------------------------------------------------------------------
    // (g) preview.plan == applied + record-count parity
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `the previewed plan is the plan the transaction applies and its counts add up`() = runBlocking {
        val dao = library()
        val service = ReadingBackupService(dao, TestShelfDao(libraryBooks = { dao.books }))

        val preview = service.preview(BackupJson.encode(backup))
        assertTrue("a valid backup must produce a plan: $preview", preview is RestorePreview.Ready)
        val promised = (preview as RestorePreview.Ready).plan

        // The dialog's numbers: 2 books reset + 2 bookmarks + 1 annotation = 5 wiped; 1 book + 2 bookmarks +
        // 1 annotation = 4 loaded; the entry whose book is gone = 1 skipped.
        assertEquals(5, promised.wipedRecordCount)
        assertEquals(4, promised.loadedRecordCount)
        assertEquals(1, promised.skippedCount)

        val applied = service.restore(preview.backup)

        // What the user approved in the dialog is what the transaction did, field for field.
        assertEquals("the applied plan must be the previewed plan", promised, applied)
        // ...and the row counts agree with it: a plan that promised 4 loaded records and left 3 rows is a
        // dialog that lied.
        assertEquals(promised.loadedBookmarkCount, dao.bookmarkCount())
        assertEquals(promised.loadedAnnotationCount, dao.annotationCount())
        assertEquals(promised.resetBookCount, dao.books.size)
        assertEquals(42, dao.books.first { it.id == "b1" }.progressPercent)
        // The unmatched book lost its reading data too: the restore replaces everything, it does not merge.
        assertEquals(null, dao.books.first { it.id == "b2" }.lastOpenedEpochDay)
    }

    // ---------------------------------------------------------------------------------------------
    // (h) export→restore→export byte-stability + scanner-owned columns
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `export restore export is byte-identical and the scanner-owned columns survive`() = runBlocking {
        // One more annotation (a pure highlight, note = null) so both note states travel through the round
        // trip: a blank note normalizing to null on the way in must not turn into a diff on the way out.
        val dao = library().apply {
            annotations += AnnotationEntity(
                id = 2,
                bookId = "b2",
                locator = "OLD-A2",
                selectedText = "a pure highlight",
                note = null,
                createdAtEpochDay = 20_403L,
            )
        }
        val service = ReadingBackupService(dao, TestShelfDao(libraryBooks = { dao.books }))
        val scannerColumnsBefore = dao.books.associate { it.id to scannerColumns(it) }

        val first = service.exportJson(todayEpochDay = 20_612L)

        // The library moves on after the export: progress changes, rows are added and removed. The restore
        // has to bring it back to exactly what the file says.
        dao.books = dao.books.map {
            it.copy(progressPercent = 3, lastPage = 99, locator = "CHANGED", lastOpenedEpochDay = 1L, readingStatus = "FINISHED")
        }.toMutableList()
        dao.bookmarks.clear()
        dao.annotations.clear()

        val decoded = BackupJson.decode(first)
        assertTrue("our own export must decode: $decoded", decoded is BackupDecode.Decoded)
        service.restore((decoded as BackupDecode.Decoded).backup)

        val second = service.exportJson(todayEpochDay = 20_612L)

        // Byte-identical: the file is the reading state, so re-exporting a restored state must give the file
        // that was restored. A backup the user keeps should not churn, and byte-stability is what makes
        // "restore gave me back exactly what I had" checkable at all.
        assertEquals("export -> restore -> export must be byte-identical", first, second)
        // And every column the SCANNER owns (never reading data) came through untouched: the books live in
        // the SAF folder, so a restore must not rewrite who they are or where they are.
        assertEquals(
            "the scanner-owned book columns must survive the restore unchanged",
            scannerColumnsBefore,
            dao.books.associate { it.id to scannerColumns(it) },
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    /**
     * The files a restore can be handed, and the reason each must be refused (S11 rule 2: an unknown
     * format/version or malformed JSON is rejected WITHOUT touching stored data).
     */
    private val hostileFiles: List<Pair<String, BackupRejection>> = listOf(
        // Another app's JSON (or ours renamed): the format tag is the only thing that says these fields mean
        // what this build thinks they mean.
        """{"format":"other-app-backup","version":1,"exportedAtEpochDay":1,"books":[]}""" to
            BackupRejection.UNKNOWN_FORMAT,
        // A backup from another version of the app in either direction: a newer file may hold fields this
        // build would silently drop, an older one may lack fields it requires. M9/T2 (S7) made version 2
        // readable (reading data + shelves), so the "newer" case is version 3.
        """{"format":"ereader-backup","version":3,"exportedAtEpochDay":1,"books":[],"shelves":[]}""" to
            BackupRejection.UNKNOWN_VERSION,
        """{"format":"ereader-backup","version":0,"exportedAtEpochDay":1,"books":[]}""" to
            BackupRejection.UNKNOWN_VERSION,
        // Not this document at all: an empty file, a text file, a PDF renamed to .json, a truncated export.
        "" to BackupRejection.MALFORMED,
        "   " to BackupRejection.MALFORMED,
        "not json at all" to BackupRejection.MALFORMED,
        "{" to BackupRejection.MALFORMED,
        "[]" to BackupRejection.MALFORMED,
        "null" to BackupRejection.MALFORMED,
        """{"format":"ereader-backup","version":1,"exportedAtEpochDay":1,"books":[]} trailing""" to
            BackupRejection.MALFORMED,
        // Our envelope with the wrong shape: a field present but not the type the document names.
        """{"format":"ereader-backup","version":"1","exportedAtEpochDay":1,"books":[]}""" to
            BackupRejection.MALFORMED,
        """{"format":7,"version":1,"exportedAtEpochDay":1,"books":[]}""" to BackupRejection.MALFORMED,
        """{"format":"ereader-backup","version":1,"exportedAtEpochDay":1,"books":{}}""" to
            BackupRejection.MALFORMED,
        """{"format":"ereader-backup","version":1,"exportedAtEpochDay":1,"books":["book"]}""" to
            BackupRejection.MALFORMED,
        // Entries that would write a value this build's own writers refuse.
        backupWithBook(pdfBook.copy(format = "MOBI")) to BackupRejection.MALFORMED,
        backupWithBook(pdfBook.copy(progressPercent = 101)) to BackupRejection.MALFORMED,
        backupWithBook(pdfBook.copy(readingStatus = "SHELVED")) to BackupRejection.MALFORMED,
    )

    private fun entry(
        title: String,
        author: String,
        format: String,
        progressPercent: Int = 0,
    ) = BackupBookReading(
        title = title,
        author = author,
        format = format,
        progressPercent = progressPercent,
        lastPage = 0,
        locator = null,
        lastOpenedEpochDay = null,
        readingStatus = null,
        bookmarks = emptyList(),
        annotations = emptyList(),
    )

    private fun backupWithBook(book: BackupBookReading): String =
        BackupJson.encode(ReadingBackup(exportedAtEpochDay = 20_612L, books = listOf(book)))

    /** A hand-written book entry, for the values the model cannot hold (an out-of-range long, blank locators). */
    private fun rawBook(
        lastPage: String = "0",
        bookmarks: String = "[]",
        annotations: String = "[]",
    ): String = """{"format":"ereader-backup","version":1,"exportedAtEpochDay":0,"books":[
        {"title":"Dune","author":"Frank Herbert","format":"PDF","progressPercent":0,"lastPage":$lastPage,
        "locator":null,"lastOpenedEpochDay":null,"readingStatus":null,
        "bookmarks":$bookmarks,"annotations":$annotations}]}"""

    /**
     * The columns the scanner owns, in the S11 scope list's own order (uri, title, author, format, size,
     * cover, supported, added day) plus the per-book anti-spoiler mask height, which the DAO's reset
     * deliberately leaves alone (it is a display preference, not reading data).
     */
    private fun scannerColumns(book: BookEntity): List<Any?> = listOf(
        book.uri,
        book.title,
        book.author,
        book.format,
        book.fileSizeBytes,
        book.coverPath,
        book.supported,
        book.addedAtEpochDay,
        book.spoilerHeightFraction,
    )

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xFF) }
}

/**
 * [BackupRestoreDao] with its statements executed in memory and counted.
 *
 * The primitives below are the abstract queries; the concrete `@Transaction replaceAllReadingData` is
 * deliberately NOT overridden, so the production plan/reset/wipe/apply body runs in every test above. Reads
 * are counted separately from writes because a refusal must do neither — the preview is the only door into
 * the wipe, and "it read the tables" is the first half of it being about to write them.
 */
private class ProbeBackupRestoreDao(
    var books: MutableList<BookEntity> = mutableListOf(),
    var bookmarks: MutableList<BookmarkEntity> = mutableListOf(),
    var annotations: MutableList<AnnotationEntity> = mutableListOf(),
) : BackupRestoreDao() {

    var reads: Int = 0
        private set

    val writes = mutableListOf<String>()

    // SQLite's AUTOINCREMENT keeps handing out fresh ids after a DELETE FROM, so a restored row never lands
    // where the wiped one used to be (the annotation sheet addresses rows by id).
    private var bookmarkSequence: Long = bookmarks.maxOfOrNull { it.id } ?: 0L
    private var annotationSequence: Long = annotations.maxOfOrNull { it.id } ?: 0L

    override suspend fun allBooks(): List<BookEntity> {
        reads++
        return books.toList()
    }

    override suspend fun allBookmarks(): List<BookmarkEntity> {
        reads++
        return bookmarks.toList()
    }

    override suspend fun allAnnotations(): List<AnnotationEntity> {
        reads++
        return annotations.toList()
    }

    override suspend fun bookmarkCount(): Int {
        reads++
        return bookmarks.size
    }

    override suspend fun annotationCount(): Int {
        reads++
        return annotations.size
    }

    override suspend fun resetAllBookReadingData() {
        writes += "reset-all-books"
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
        writes += "wipe-bookmarks"
        bookmarks.clear()
    }

    override suspend fun deleteAllAnnotations() {
        writes += "wipe-annotations"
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
        writes += "apply:$bookId"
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
        writes += "insert-bookmarks:${bookmarks.size}"
        this.bookmarks += bookmarks.map { it.copy(id = ++bookmarkSequence) }
    }

    override suspend fun insertAnnotations(annotations: List<AnnotationEntity>) {
        writes += "insert-annotations:${annotations.size}"
        this.annotations += annotations.map { it.copy(id = ++annotationSequence) }
    }
}
