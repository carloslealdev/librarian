package dev.carlos.ereader.data.local

import dev.carlos.ereader.data.BookRepository
import dev.carlos.ereader.data.ReadingStatus
import dev.carlos.ereader.data.formatFileSize
import dev.carlos.ereader.data.toUiModel
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The 1,200-book scale probe for the two paths a rescan and a library open actually run (M6/T16, S15/R26
 * "Performance: 1,000+ books open smoothly; covers cached on disk").
 *
 * WHY this exists: S15 asks for a benchmark past 1,000 books, and the honest answer needs counts, not a
 * stopwatch on one laptop. Everything below runs against a **real SQLite engine** (`sqlite-jdbc`, JVM,
 * `testImplementation` only — never packaged in the APK), on the v7 schema Room exported, with the SQL the
 * generated DAOs execute. Wall-clock numbers are printed; they are never asserted (a busy machine must not
 * turn the suite red). What IS asserted is arithmetic on statements and bound variables — deterministic on
 * any machine, and the half of "does this scale" that survives the trip to a phone.
 *
 * ASSERTED (each test says which):
 *  - a steady-state rescan of 1,200 books issues exactly **3 full-table reads** plus **2 statements per
 *    book** (what Room's `@Upsert` costs: one INSERT that the primary key rejects, then one UPDATE — verified
 *    against the KSP output by `the measured per-book statements are the ones Room generates`), and the
 *    fixed 3 reads do not grow with the library;
 *  - the stale-id delete is ONE statement per 900 ids, never one variable per book;
 *  - the child cascade is **ONE chunked statement per child table**, never one per disappeared book (so the
 *    cascade costs at most 2 statements per 900 disappeared books, not 2 per book);
 *  - the library read path is **1 SELECT for the whole table** (no per-row query, no N+1) and the entity →
 *    UI-model mapping costs exactly one pass.
 *
 * ONLY REPORTED (printed with a `T16-SCALE` prefix): wall-clock milliseconds for each operation.
 *
 * WHAT IS O(n) AND WHAT IS O(1), plainly: the row work is linear — 2 statements per book, each an attempted
 * INSERT plus an UPDATE, with one caught `SQLException` per already-stored book. The number of full-table
 * scans is constant (3 per rescan, 2 when the scan returns nothing). So a steady-state rescan at 1,200 books
 * is 2,403 statements and 39,600 bound variables inside ONE transaction; nothing here is quadratic, but none
 * of it is free on flash either.
 *
 * THE ONE ACCEPTED O(n) COST ON THE WRITE PATH (do not "optimize" it without a separate decision): Room's
 * `@Upsert` attempts the INSERT first, so every already-stored row costs one rejected INSERT (a caught
 * `SQLException`) plus one UPDATE — 1,200 + 1,200 statements and 1,200 caught exceptions per steady-state
 * rescan at this size. That is framework behaviour on the write path, verified since M2 and measured at
 * 50-118 ms in memory here; replacing it is a separate decision, not a scale fix.
 *
 * DELIBERATELY NOT MEASURED: (a) the scan itself — `LibraryScanner` needs a `Context`/SAF `Uri` per file, so
 * cover extraction and metadata parsing are device-only; (b) Room's invalidation tracker re-running
 * `observeAll` after every write, plus the Compose re-composition of the grid — both are framework behaviour
 * on a real device; (c) the Android engine (ART, SQLite 3.18 on minSdk 26, flash I/O, the 999-variable
 * ceiling); (d) cold start, which is dominated by DataStore and SAF, not by any query measured here.
 *
 * WHAT THESE NUMBERS ARE NOT: this is JVM + sqlite-jdbc, not Android. The engine differs (sqlite-jdbc
 * 3.41.2.2 accepts 32,766 bound variables; Android 8's bundled SQLite caps at 999), the storage is an
 * in-memory database instead of flash, and there is no Binder, no Room invalidation tracker re-reading the
 * table for every observer, no UI frame budget. "Opens smoothly" is a device claim; T18 is where it gets
 * checked with a thumb.
 */
class LibraryScaleRealSqliteProbeTest {

    private lateinit var connection: Connection
    private lateinit var db: RecordingSqlite
    private lateinit var books: SqliteBookDao
    private lateinit var bookmarks: SqliteBookmarkDao
    private lateinit var annotations: SqliteAnnotationDao
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prunedWith = mutableListOf<Set<String>>()

    @Before
    fun openDatabase() {
        Class.forName("org.sqlite.JDBC")
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        db = RecordingSqlite(connection)
        // The tables every user has after T10: the exported v7 schema, not a hand-written copy of it.
        db.raw(exportedCreateSql(version = 7, table = "books"))
        db.raw(exportedCreateSql(version = 7, table = "bookmarks"))
        db.raw(exportedCreateSql(version = 7, table = "annotations"))
        books = SqliteBookDao(db)
        bookmarks = SqliteBookmarkDao(db)
        annotations = SqliteAnnotationDao(db)
    }

    @After
    fun closeDatabase() {
        writeScope.cancel()
        connection.close()
    }

    /**
     * ASSERTS the steady-state cost: 3 full-table reads + 2 statements per book, with reading state preserved.
     * REPORTS the wall-clock time of the whole rescan.
     *
     * WHY 3 reads: `BookRepository.replaceAll` reads the id set before the replace, `BookDao.replaceAll` reads
     * the whole table to merge reading state, and the repository reads the surviving ids once more for the
     * cascade and the cover prune. It used to be 4: `BookDao.deleteMissing` re-read every id to compute the
     * stale difference that `replaceAll` already held in its merge map (T16's FIX 2) — that second full scan is
     * gone, which is what `BookDao.deleteStale(knownIds, keepIds)` exists for.
     */
    @Test
    fun `a steady state 1200 book rescan reads the table three times and writes two statements per book`() =
        runBlocking {
            seedBooks(LIBRARY_SIZE)
            // The folder still holds every file: the steady state after every scan.
            val scan = (0 until LIBRARY_SIZE).map { scannedBook(it) }

            val elapsed = measure { repository().replaceAll(scan) }

            report("rescan 1200 found 1200", elapsed)
            assertEquals("3 fixed reads + 2 statements per book", 3 + LIBRARY_SIZE * 2, db.statements.size)
            // FIX 2: the stale ids come from the merge map `replaceAll` already built, so the rescan does ONE
            // fewer full-table read than the four T15 measured.
            assertEquals("3 reads of the whole table", 3, db.selects)
            assertEquals("nothing to delete", 0, db.bookDeletes)
            assertEquals("no book disappeared, so the child cascade sends no statement at all", 0, db.childDeletes())
            assertEquals("the prune is handed the whole surviving library", LIBRARY_SIZE, prunedWith.last().size)
            // Room's @Upsert attempts the INSERT first, so every existing row costs one rejected insert.
            assertEquals("one rejected INSERT per existing row", LIBRARY_SIZE, db.rejectedInserts)
            assertEquals(
                "16 variables per INSERT + 17 per UPDATE",
                LIBRARY_SIZE * (BOOK_COLUMNS + BOOK_COLUMNS + 1),
                db.variables(),
            )
            // PRESERVE: the merge still kept what the user read at 1,200 rows (index 42 opened on day 19,442).
            val preserved = db.findBook(bookId(42))!!
            assertEquals(42, preserved.progressPercent)
            assertEquals(19_400L + 42, preserved.lastOpenedEpochDay)
        }

    /**
     * ASSERTS that the *fixed* cost of a rescan is the same at 60 books and at 1,200 — only the per-book half
     * grows — and that both fixed halves are exactly 3 reads.
     * REPORTS both wall-clock times.
     *
     * The claim under test is the one that decides whether this is a phone problem: the number of table scans
     * is O(1) in the library size, while the row work is O(n). 1,200 rows in one transaction is a real cost on
     * flash, but it is a linear cost, not a quadratic blow-up hiding behind a "merge".
     */
    @Test
    fun `the fixed cost of a rescan does not grow with the library`() = runBlocking {
        seedBooks(SMALL_LIBRARY_SIZE)
        val smallElapsed = measure { repository().replaceAll((0 until SMALL_LIBRARY_SIZE).map { scannedBook(it) }) }
        val smallStatements = db.statements.size
        val smallSelects = db.selects
        report("rescan 60 found 60", smallElapsed)

        db.clearRecording()
        db.raw("DELETE FROM bookmarks")
        db.raw("DELETE FROM books")
        seedBooks(LIBRARY_SIZE)
        val bigElapsed = measure { repository().replaceAll((0 until LIBRARY_SIZE).map { scannedBook(it) }) }
        val bigStatements = db.statements.size
        val bigSelects = db.selects
        report("rescan 1200 found 1200 (repeat)", bigElapsed)

        assertEquals("one read per known code path, independent of n", 3, smallSelects)
        assertEquals("and the same three at 1,200", 3, bigSelects)
        assertEquals(
            "the difference is exactly the per-book work",
            LIBRARY_SIZE * 2 - SMALL_LIBRARY_SIZE * 2,
            bigStatements - smallStatements,
        )
    }

    /**
     * ASSERTS the shape a rescan takes when 200 files disappeared: one chunked DELETE for the 200 stale ids and
     * ONE chunked DELETE per child table for the cascade — not two per book — all inside the same transaction,
     * with the survivors keeping their reading state, bookmarks and annotations.
     * REPORTS the wall-clock time.
     */
    @Test
    fun `a rescan that drops 200 of 1200 books deletes in one chunk and cascades in two`() =
        runBlocking {
            seedBooks(LIBRARY_SIZE)
            seedBookmarks(LIBRARY_SIZE)
            seedAnnotations(LIBRARY_SIZE)
            db.clearRecording()
            val survivors = (200 until LIBRARY_SIZE).map { scannedBook(it) }

            val elapsed = measure { repository().replaceAll(survivors) }

            report("rescan 1200 found 1000", elapsed)
            // 3 reads + 2 statements per found book + 1 DELETE + 1 chunked child delete per child table.
            assertEquals(
                "3 reads + upserts of the survivors + one chunked delete + two chunked child deletes",
                3 + 1_000 * 2 + 1 + 2,
                db.statements.size,
            )
            assertEquals("one DELETE statement for 200 ids, not 200 statements", 1, db.bookDeletes)
            assertEquals(
                "the cascade is one statement per child table, not 400 statements",
                2,
                db.childDeletes(),
            )
            assertEquals(
                "the delete chunk binds exactly the stale ids",
                1_000 * (BOOK_COLUMNS + BOOK_COLUMNS + 1) + 200 + 200 * 2,
                db.variables(),
            )
            // PRESERVE: a survivor is untouched, a disappeared book took its children with it.
            assertEquals(1_000L, db.count("bookmarks"))
            assertEquals(1_000L, db.count("annotations"))
            assertEquals(
                "the deleted book's bookmark is the one that went",
                0L,
                db.scalarLong("SELECT COUNT(*) FROM bookmarks WHERE bookId = '${bookId(7)}'"),
            )
            assertEquals(1L, db.scalarLong("SELECT COUNT(*) FROM bookmarks WHERE bookId = '${bookId(207)}'"))
            // A survivor keeps what it read: indices 200..1199 were found, 0..199 disappeared.
            assertEquals(42, db.findBook(bookId(242))?.progressPercent)
        }

    /**
     * ASSERTS the T15 chunk boundary at scale: 1,000 stale ids go in **two** statements (900 + 100), no single
     * statement binds more than SQLite's legacy 999-variable ceiling, and the cascade for those 1,000 disappeared
     * books is chunked the same way (900 + 100 in each child table). REPORTS the wall-clock time.
     *
     * WHY the ceiling matters here: this JVM engine takes 32,766 variables, so an unchunked delete would pass
     * here and crash on an Android 8 phone. The assertion is written against 999, the number the devices
     * impose — the same discipline `BookDaoDeleteMissingRealSqliteProbeTest` uses.
     */
    @Test
    fun `1000 stale ids are deleted in two statements of at most 999 variables`() = runBlocking {
        seedBooks(2_000)
        val survivors = (1_000 until 2_000).map { scannedBook(it) }

        val elapsed = measure { repository().replaceAll(survivors) }

        report("rescan 2000 found 1000", elapsed)
        val deletes = db.statements.filter { it.sql.startsWith("DELETE FROM books") }
        assertEquals("900 + 100", 2, deletes.size)
        assertEquals("chunk sizes", listOf(900, 100), deletes.map { it.variables })
        assertEquals("no statement may exceed the minSdk 26 ceiling", true, db.maxVariables() <= 999)
        // The books delete and both child deletes all bind 900 ids first: the chunk size is shared, not copied.
        assertEquals("every one of those statements bound at most 900 ids", 900, db.maxVariables())
        assertEquals(
            "two chunked child deletions of 900 + 100 per child table, not 2,000 statements",
            4,
            db.childDeletes(),
        )
    }

    /**
     * ASSERTS T15's cascade at full library size: 1,200 books x 5 bookmarks (and 2 annotations each) that all
     * disappear cost a **constant** 4 statements (900 + 300 in each child table) instead of 2,400, and leave
     * both child tables empty.
     * REPORTS the wall-clock time.
     *
     * This is the number T16 was measured on: the cascade used to be a per-book loop of single-variable deletes
     * because `deleteForBook` takes ONE book id, so emptying a 1,200-book library cost 2,400 child statements
     * inside the transaction that also holds the library write (the slowest data-layer operation measured, 248
     * ms in memory). `BookmarkDao.deleteForBooks` / `AnnotationDao.deleteForBooks` take the disappeared ids in
     * chunks of [BookDao.DELETE_CHUNK_SIZE], so the count no longer depends on the library size.
     */
    @Test
    fun `a rescan that drops every book cascades in a constant number of statements`() = runBlocking {
        seedBooks(LIBRARY_SIZE)
        seedBookmarks(LIBRARY_SIZE, perBook = 5)
        seedAnnotations(LIBRARY_SIZE, perBook = 2)
        db.clearRecording()

        val elapsed = measure { repository().replaceAll(emptyList()) }

        report("rescan 1200 found 0", elapsed)
        // The empty-scan branch is clearAll inside the DAO: one DELETE, then the repository's two id reads.
        assertEquals("2 id reads + clearAll + 4 chunked child deletes", 3 + 4, db.statements.size)
        assertEquals("the books table goes in one statement", 1, db.bookDeletes)
        assertEquals(
            "2 chunked child deletes per child table, whatever the library size",
            4,
            db.childDeletes(),
        )
        assertEquals("one bound book id per vanished book, per child table", LIBRARY_SIZE * 2, db.variables())
        assertEquals("and no child statement exceeds the minSdk 26 ceiling", true, db.maxVariables() <= 999)
        assertEquals(0L, db.count("bookmarks"))
        assertEquals(0L, db.count("annotations"))
    }

    /**
     * ASSERTS the library read path (PRD R26 "opens smoothly"): a library open at 1,200 rows issues **two**
     * SQL statements (the whole-table `observeAll` and the narrow `observeReadingStatuses`), each binding zero
     * variables, and **no** other DAO function — there is no per-row query, i.e. no N+1 — and the mapping
     * produces one UI model per row.
     * REPORTS the query+map time and the pure mapping time.
     *
     * The one remaining cost that a JVM test cannot show is Room's invalidation tracker: every write to `books`
     * re-runs BOTH queries and re-maps all 1,200 rows for the library screen. The statement count here says the
     * read is two full scans and nothing else; how often it fires is a device behaviour.
     */
    @Test
    fun `the library read path is two statements for 1200 rows and issues no per row query`() = runBlocking {
        seedBooks(LIBRARY_SIZE)
        db.clearRecording()
        // One repository, as the app has: the screen collects both of its flows.
        val repository = repository()

        var models: List<Book> = emptyList()
        var overrides: Map<String, ReadingStatus> = emptyMap()
        val elapsed = measure {
            models = repository.books.first()
            overrides = repository.readingStatusOverrides.first()
        }

        report("library read 1200 rows (both flows)", elapsed)
        assertEquals("one columns-wide scan + one narrow status scan", 2, db.statements.size)
        assertEquals("both are SELECTs", 2, db.selects)
        assertEquals("and neither binds anything", 0, db.variables())
        assertEquals(
            "no other DAO call is part of the read path",
            listOf("observeAll", "observeReadingStatuses"),
            books.calls,
        )
        assertEquals(LIBRARY_SIZE, models.size)
        assertEquals("every row maps to exactly one model", LIBRARY_SIZE, models.map { it.id }.toSet().size)
        // Every eleventh seeded row carries a stored override; the repository parses the column into the enum.
        assertEquals(110, overrides.size)
        assertEquals(ReadingStatus.FINISHED, overrides[bookId(0)])

        // The mapping did real work, not a pass-through: spot-check the two format branches.
        val pdf = models.first { it.id == bookId(0) }
        assertEquals(BookFormat.PDF, pdf.format)
        // The label comes from the shared formatter. It is NOT asserted as the literal "1.0 MB": that formatter
        // uses the default locale, so an es-locale device (this JVM included) prints "1,0 MB". Locale-dependent
        // user-facing text, and a pre-existing behaviour — reported, not a scale finding.
        assertEquals("the mapping routes through the shared size formatter", formatFileSize(1_048_576L), pdf.fileSizeLabel)
        assertTrue("the label must still be a megabyte", pdf.fileSizeLabel.endsWith(" MB"))
        assertNull("a PDF has no EPUB locator", pdf.locator)
        val epub = models.first { it.id == bookId(1) }
        assertEquals(BookFormat.EPUB, epub.format)
        assertEquals(LOCATOR, epub.locator)

        // The mapping half on its own, measured over the same 1,200 entities (20 passes, averaged).
        db.clearRecording()
        val entities = db.selectAllBooks()
        val mapStart = System.nanoTime()
        repeat(20) { entities.map { it.toUiModel() } }
        val mapMillis = (System.nanoTime() - mapStart) / 1_000_000.0 / 20
        println(
            "T16-SCALE map 1200 entities to UI models | statements=0 variables=0 " +
                "ms_per_pass=${millis(mapMillis)}",
        )
    }

    /**
     * ASSERTS that the SQL this probe measures is the SQL Room generates — the INSERT+UPDATE pair of
     * `@Upsert` (16 and 17 bound variables) and the chunked `DELETE ... IN (...)`.
     * REPORTS nothing.
     *
     * WHY this test exists: the statement/variable counts above are only meaningful if the statements are the
     * production ones. Room emits them at compile time, so the check reads the KSP output of this build
     * (`build/generated/ksp/.../BookDao_Impl.kt`), the same "pin the real artifact, not a copy of it" rule T14
     * used for the merged manifest. If AGP relocates the generated sources this fails with a readable message
     * instead of silently measuring hand-written SQL.
     *
     * Env note: the file exists because `compileDebugKotlin` runs before the unit tests.
     */
    @Test
    fun `the measured per-book statements are the ones Room generates`() {
        val generated = generatedDaoImpl("BookDao_Impl.kt").readText()
        val literals = generated.lines()
            .filter { it.contains("createQuery(): String = \"") }
            .map { it.substringAfter("createQuery(): String = \"").substringBeforeLast("\"") }

        assertEquals(INSERT_BOOK, literals.single { it.startsWith("INSERT INTO `books`") })
        assertEquals(UPDATE_BOOK, literals.single { it.startsWith("UPDATE `books`") })
        // The variable counts the assertions use (16 insert, 17 update) are the placeholders in that text.
        assertEquals(BOOK_COLUMNS, INSERT_BOOK.count { it == '?' })
        assertEquals(BOOK_COLUMNS + 1, UPDATE_BOOK.count { it == '?' })
        assertTrue(
            "the chunked delete must keep Room's shape: one placeholder per id",
            generated.contains("_stringBuilder.append(\"DELETE FROM books WHERE id IN (\")"),
        )
    }

    /**
     * ASSERTS that BOTH new child cascade statements are the ones Room generates (M6/T16, FIX 1): one chunked
     * `DELETE ... WHERE bookId IN (...)` per child table, plus the single-book delete each table already had.
     * REPORTS nothing.
     *
     * WHY this is its own assertion and not an inference from the counts: the cascade tests run against fakes, so
     * a `deleteForBookIds` that Room generated no SQL for would only surface on a device. This reads the KSP
     * output of this build (`BookmarkDao_Impl.kt`, `AnnotationDao_Impl.kt`) — the T15 lesson, where a concrete
     * `@Query` function silently emitted nothing — so "the chunked DELETE exists" is a fact about the shipped
     * statement, not about the Kotlin declaration.
     */
    @Test
    fun `both chunked child cascade deletes are the ones Room generates`() {
        val bookmarksGenerated = generatedDaoImpl("BookmarkDao_Impl.kt").readText()
        val annotationsGenerated = generatedDaoImpl("AnnotationDao_Impl.kt").readText()

        assertTrue(
            "Room generated no chunked bookmarks delete: the cascade would silently delete nothing on device",
            bookmarksGenerated.contains("_stringBuilder.append(\"DELETE FROM bookmarks WHERE bookId IN (\")"),
        )
        assertTrue(
            "Room generated no chunked annotations delete: the cascade would silently delete nothing on device",
            annotationsGenerated.contains("_stringBuilder.append(\"DELETE FROM annotations WHERE bookId IN (\")"),
        )
        // The per-book delete `BookRepository.deleteBook` still uses must survive next to them.
        assertTrue(
            "the single-book bookmarks delete is gone, so deleting one book would leave its bookmarks behind",
            bookmarksGenerated.contains("\"DELETE FROM bookmarks WHERE bookId = ?\""),
        )
        assertTrue(
            "the single-book annotations delete is gone, so deleting one book would leave its highlights behind",
            annotationsGenerated.contains("\"DELETE FROM annotations WHERE bookId = ?\""),
        )
    }

    // ---------------------------------------------------------------- fixture and wiring

    private fun repository(): BookRepository = BookRepository(
        bookDao = books,
        bookmarkDao = bookmarks,
        annotationDao = annotations,
        scanLibrary = { throw UnsupportedOperationException("this probe measures the replace, not the scan") },
        writeScope = writeScope,
        runInTransaction = { block -> db.inTransaction(block) },
        deleteDocument = { false },
        pruneCovers = { keepIds ->
            prunedWith += keepIds
            0
        },
    )

    /** A row exactly as a previous scan stored it, reading state included. */
    private fun storedBook(index: Int): BookEntity = BookEntity(
        id = bookId(index),
        uri = "content://tree/scale/${bookId(index)}.epub",
        title = "${TITLES[index % TITLES.size]} ${index + 1}",
        author = AUTHORS[index % AUTHORS.size],
        language = "es",
        format = if (index % 6 == 0) BookFormat.PDF.name else BookFormat.EPUB.name,
        fileSizeBytes = 1_048_576L + index,
        coverPath = "/covers/${bookId(index)}.jpg",
        progressPercent = index % 100,
        lastOpenedEpochDay = if (index % 5 == 0) null else 19_400L + (index % 400),
        lastPage = index % 300,
        locator = if (index % 6 == 0) null else LOCATOR,
        spoilerHeightFraction = 0.3f,
        supported = true,
        addedAtEpochDay = 19_000L,
        readingStatus = if (index % 11 == 0) "FINISHED" else null,
    )

    /** The same book as the next scan finds it: fresh metadata, same stable id. */
    private fun scannedBook(index: Int): BookEntity = storedBook(index).copy(
        uri = "content://tree/scale/v2/${bookId(index)}.epub",
        title = "${TITLES[index % TITLES.size]} ${index + 1} (rescanned)",
        addedAtEpochDay = 20_600L,
    )

    private suspend fun seedBooks(count: Int) {
        db.inTransaction {
            (0 until count).forEach { db.upsertBook(storedBook(it)) }
        }
        db.clearRecording()
    }

    private suspend fun seedBookmarks(count: Int, perBook: Int = 1) {
        db.inTransaction {
            (0 until count).forEach { index ->
                repeat(perBook) { slot ->
                    db.rawPrepare(INSERT_BOOKMARK) { statement ->
                        statement.setString(1, bookId(index))
                        statement.setString(2, LOCATOR)
                        statement.setString(3, "Chapter ${slot + 1}")
                        statement.setLong(4, 20_000L + slot)
                    }
                }
            }
        }
        db.clearRecording()
    }

    private suspend fun seedAnnotations(count: Int, perBook: Int = 1) {
        db.inTransaction {
            (0 until count).forEach { index ->
                repeat(perBook) { slot ->
                    db.rawPrepare(INSERT_ANNOTATION) { statement ->
                        statement.setString(1, bookId(index))
                        statement.setString(2, LOCATOR)
                        statement.setString(3, "quote ${slot + 1}")
                        statement.setString(4, if (slot % 2 == 0) null else "note $slot")
                        statement.setLong(5, 20_000L + slot)
                    }
                }
            }
        }
        db.clearRecording()
    }

    /** Runs [block] and returns how long it took in milliseconds. Never asserted — printed for the report. */
    private suspend fun measure(block: suspend () -> Unit): Double {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000_000.0
    }

    private fun report(label: String, elapsedMillis: Double) {
        println(
            "T16-SCALE $label | statements=${db.statements.size} variables=${db.variables()} " +
                "selects=${db.selects} bookDeletes=${db.bookDeletes} " +
                "rejectedInserts=${db.rejectedInserts} " +
                "maxVariables=${db.maxVariables()} ms=${millis(elapsedMillis)}",
        )
    }

    /** Two decimals with a dot, whatever the machine's locale: the printed numbers are read by humans and tools. */
    private fun millis(value: Double): String = String.format(java.util.Locale.ROOT, "%.2f", value)

    /** The `createSql` Room exported for [table] in schema [version] — the table the user really has. */
    private fun exportedCreateSql(version: Int, table: String): String {
        val schemaFile = File("schemas/dev.carlos.ereader.data.local.EreaderDatabase/$version.json")
        assertTrue("schema export missing: $schemaFile", schemaFile.exists())
        val text = schemaFile.readText()
        val blockStart = text.indexOf("\"tableName\": \"$table\"")
        assertTrue("table $table not found in schema v$version", blockStart >= 0)
        val statementKey = "\"createSql\": \""
        val statementStart = text.indexOf(statementKey, startIndex = blockStart)
        assertTrue("createSql of $table not found in schema v$version", statementStart > blockStart)
        val sqlStart = statementStart + statementKey.length
        val sqlEnd = text.indexOf('"', startIndex = sqlStart)
        assertTrue("unterminated createSql of $table in schema v$version", sqlEnd > sqlStart)
        return text.substring(sqlStart, sqlEnd).replace("\${TABLE_NAME}", table)
    }

    /**
     * The `[fileName]` KSP generated for this build (for example `BookDao_Impl.kt`).
     *
     * Searched under `build/generated/ksp` from the module directory (and the two paths a differently rooted
     * test JVM would use) so a relocated output produces the failure below, not a silent skip.
     */
    private fun generatedDaoImpl(fileName: String): File {
        val roots = listOf("build/generated/ksp", "app/build/generated/ksp", "../app/build/generated/ksp")
            .map(::File)
            .filter { it.isDirectory }
        val impl = roots.asSequence()
            .flatMap { root -> root.walkTopDown().filter { it.isFile && it.name == fileName } }
            .firstOrNull()
        assertNotNull(
            "$fileName not found under build/generated/ksp (searched: $roots). The probe's statement " +
                "model can only be trusted against the generated code; build the debug unit-test compile first.",
            impl,
        )
        return impl!!
    }

    private companion object {
        /** Comfortably past the S15/R26 threshold of 1,000: 20% of headroom for the number to mean something. */
        const val LIBRARY_SIZE = 1_200
        const val SMALL_LIBRARY_SIZE = 60

        const val LOCATOR =
            """{"href":"/OEBPS/chapter3.xhtml","type":"application/xhtml+xml",""" +
                """"locations":{"progression":0.42,"totalProgression":0.42}}"""

        /** Realistic titles, so the 1,200 rows carry the text sizes a real library does. */
        val TITLES = listOf(
            "Cien años de soledad",
            "Crónica de una muerte anunciada",
            "El amor en los tiempos del cólera",
            "Rayuela",
            "La casa de los espíritus",
            "Pedro Páramo",
            "Ficciones",
            "El túnel",
            "Martín Fierro",
            "Cuentos de la selva",
            "La invención de Morel",
            "Sobre héroes y tumbas",
        )
        val AUTHORS = listOf(
            "García Márquez, Gabriel",
            "Cortázar, Julio",
            "Allende, Isabel",
            "Rulfo, Juan",
            "Borges, Jorge Luis",
            "Sábato, Ernesto",
            "Neruda, Pablo",
            "Quiroga, Horacio",
            "",
        )
    }
}

private fun bookId(index: Int): String = "scale-" + index.toString().padStart(4, '0')

/** One statement as the engine saw it. [variables] counts the bound `?`s (a failed statement binds its own). */
private data class Recorded(val sql: String, val variables: Int, val rejected: Boolean)

/**
 * A [Connection] that records every statement it runs, plus the helpers the probe seeds and reads with.
 *
 * The recording is the measurement: `statements`, `variables()` and friends are what the tests assert on, so
 * every SQL string here is the text Room's generated DAOs emit (pinned by
 * `the measured per-book statements are the ones Room generates`) and every bind count is its placeholder
 * count.
 */
private class RecordingSqlite(private val connection: Connection) {

    val statements = mutableListOf<Recorded>()

    val selects: Int get() = statements.count { it.sql.startsWith("SELECT") }

    /** Statements that remove `books` rows (the chunked delete or `clearAll`), not the child cascade. */
    val bookDeletes: Int get() = statements.count { it.sql.startsWith("DELETE FROM books") }
    val rejectedInserts: Int get() = statements.count { it.rejected and it.sql.startsWith("INSERT") }

    /** The per-book child deletes the cascade issues (bookmarks + annotations, one book id each). */
    fun childDeletes(): Int = statements.count {
        it.sql.startsWith("DELETE FROM bookmarks WHERE bookId") ||
            it.sql.startsWith("DELETE FROM annotations WHERE bookId")
    }

    fun variables(): Int = statements.sumOf { it.variables }

    fun maxVariables(): Int = statements.maxOfOrNull { it.variables } ?: 0

    fun clearRecording() = statements.clear()

    /** Schema and other fixture work: executed, never recorded (it is not part of any measurement). */
    fun raw(sql: String) {
        connection.createStatement().use { it.execute(sql) }
    }

    fun rawPrepare(sql: String, bind: (PreparedStatement) -> Unit) {
        connection.prepareStatement(sql).use { statement ->
            bind(statement)
            statement.executeUpdate()
        }
    }

    /**
     * Runs [block] as one engine transaction, which is what Room's `withTransaction` does in production.
     *
     * Transaction control (`BEGIN`/`COMMIT`) is not a statement in the counters: it is not row work, and the
     * production figure for it is one transaction either way.
     */
    suspend fun inTransaction(block: suspend () -> Unit) {
        connection.autoCommit = false
        try {
            block()
            connection.commit()
        } catch (error: Throwable) {
            connection.rollback()
            throw error
        } finally {
            connection.autoCommit = true
        }
    }

    fun query(sql: String, read: (ResultSet) -> Unit) {
        connection.createStatement().use { statement ->
            statement.executeQuery(sql).use { rows -> read(rows) }
            statements += Recorded(sql, 0, rejected = false)
        }
    }

    /** Runs [sql]; returns the engine's error instead of throwing when the engine rejects it. */
    fun update(sql: String, variables: Int, bind: (PreparedStatement) -> Unit): SQLException? {
        connection.prepareStatement(sql).use { statement ->
            bind(statement)
            val error = try {
                statement.executeUpdate()
                null
            } catch (rejected: SQLException) {
                rejected
            }
            statements += Recorded(sql, variables, rejected = error != null)
            return error
        }
    }

    fun selectAllBooks(): List<BookEntity> {
        val out = mutableListOf<BookEntity>()
        query(SELECT_ALL_BOOKS) { rows ->
            while (rows.next()) out += readBook(rows)
        }
        return out
    }

    fun selectReadingStatuses(): List<BookReadingStatusRow> {
        val out = mutableListOf<BookReadingStatusRow>()
        query(SELECT_READING_STATUSES) { rows ->
            while (rows.next()) {
                out += BookReadingStatusRow(
                    id = rows.getString("id"),
                    readingStatus = rows.getString("readingStatus"),
                )
            }
        }
        return out
    }

    fun findBook(id: String): BookEntity? {
        var found: BookEntity? = null
        query("SELECT * FROM books WHERE id = '$id'") { rows ->
            if (rows.next()) found = readBook(rows)
        }
        return found
    }

    /** Unrecorded count, for the fixture assertions after a measured operation. */
    fun count(table: String): Long = scalarLong("SELECT COUNT(*) FROM `$table`")

    fun scalarLong(sql: String): Long = connection.createStatement().use { statement ->
        statement.executeQuery(sql).use { rows ->
            if (!rows.next()) throw AssertionError("no row for query: $sql")
            rows.getLong(1)
        }
    }

    /**
     * One row through Room's `@Upsert` for `books`: the INSERT first, and the UPDATE adapter when the primary
     * key rejects it.
     *
     * This mirrors `EntityUpsertAdapter.upsert` (verified in the androidx.room bytecode: insert, catch
     * `SQLException`, run the update adapter), which is why an existing row costs two statements and two sets
     * of bound variables.
     */
    fun upsertBook(entity: BookEntity) {
        val rejected = update(INSERT_BOOK, BOOK_COLUMNS) { bindBook(it, entity) }
        if (rejected != null) {
            val failed = update(UPDATE_BOOK, BOOK_COLUMNS + 1) { statement ->
                bindBook(statement, entity)
                statement.setString(BOOK_COLUMNS + 1, entity.id)
            }
            if (failed != null) throw failed
        }
    }

    fun deleteBooksByIds(ids: List<String>) {
        val sql = "DELETE FROM books WHERE id IN (" + ids.joinToString(",") { "?" } + ")"
        val failed = update(sql, ids.size) { statement ->
            ids.forEachIndexed { position, id -> statement.setString(position + 1, id) }
        }
        if (failed != null) throw failed
    }

    fun clearBooks() {
        val failed = update("DELETE FROM books", 0) { }
        if (failed != null) throw failed
    }

    fun deleteBookmarksForBookIds(bookIds: List<String>) {
        val sql = "DELETE FROM bookmarks WHERE bookId IN (" + bookIds.joinToString(",") { "?" } + ")"
        val failed = update(sql, bookIds.size) { statement ->
            bookIds.forEachIndexed { position, bookId -> statement.setString(position + 1, bookId) }
        }
        if (failed != null) throw failed
    }

    fun deleteAnnotationsForBookIds(bookIds: List<String>) {
        val sql = "DELETE FROM annotations WHERE bookId IN (" + bookIds.joinToString(",") { "?" } + ")"
        val failed = update(sql, bookIds.size) { statement ->
            bookIds.forEachIndexed { position, bookId -> statement.setString(position + 1, bookId) }
        }
        if (failed != null) throw failed
    }

    private fun bindBook(statement: PreparedStatement, entity: BookEntity) {
        statement.setString(1, entity.id)
        statement.setString(2, entity.uri)
        statement.setString(3, entity.title)
        statement.setString(4, entity.author)
        statement.setString(5, entity.language)
        statement.setString(6, entity.format)
        statement.setLong(7, entity.fileSizeBytes)
        statement.setString(8, entity.coverPath)
        statement.setInt(9, entity.progressPercent)
        entity.lastOpenedEpochDay?.let { statement.setLong(10, it) } ?: statement.setNull(10, java.sql.Types.INTEGER)
        statement.setInt(11, entity.lastPage)
        statement.setString(12, entity.locator)
        entity.spoilerHeightFraction
            ?.let { statement.setDouble(13, it.toDouble()) }
            ?: statement.setNull(13, java.sql.Types.REAL)
        statement.setInt(14, if (entity.supported) 1 else 0)
        statement.setLong(15, entity.addedAtEpochDay)
        statement.setString(16, entity.readingStatus)
    }

    private fun readBook(rows: ResultSet): BookEntity {
        val lastOpened = rows.getLong("lastOpenedEpochDay").let { if (rows.wasNull()) null else it }
        val spoiler = rows.getDouble("spoilerHeightFraction").let { if (rows.wasNull()) null else it.toFloat() }
        return BookEntity(
            id = rows.getString("id"),
            uri = rows.getString("uri"),
            title = rows.getString("title"),
            author = rows.getString("author"),
            language = rows.getString("language"),
            format = rows.getString("format"),
            fileSizeBytes = rows.getLong("fileSizeBytes"),
            coverPath = rows.getString("coverPath"),
            progressPercent = rows.getInt("progressPercent"),
            lastOpenedEpochDay = lastOpened,
            lastPage = rows.getInt("lastPage"),
            locator = rows.getString("locator"),
            spoilerHeightFraction = spoiler,
            supported = rows.getInt("supported") != 0,
            addedAtEpochDay = rows.getLong("addedAtEpochDay"),
            readingStatus = rows.getString("readingStatus"),
        )
    }
}

/**
 * A [BookDao] whose every query is real SQL on the recording connection.
 *
 * The production [BookDao.replaceAll] and [BookDao.deleteMissing] bodies run unchanged on top of it, so the
 * statement sequence the probe counts is the one the app sends — nothing is re-implemented here.
 */
private class SqliteBookDao(private val db: RecordingSqlite) : FakeBookDao() {

    val calls = mutableListOf<String>()

    override fun observeAll(): Flow<List<BookEntity>> = flow {
        calls += "observeAll"
        emit(db.selectAllBooks())
    }

    override suspend fun allBooks(): List<BookEntity> {
        calls += "allBooks"
        return db.selectAllBooks()
    }

    override suspend fun upsertAll(books: List<BookEntity>) {
        calls += "upsertAll"
        books.forEach(db::upsertBook)
    }

    override suspend fun deleteByIds(ids: List<String>) {
        calls += "deleteByIds"
        db.deleteBooksByIds(ids)
    }

    override suspend fun clearAll() {
        calls += "clearAll"
        db.clearBooks()
    }

    override fun observeReadingStatuses(): Flow<List<BookReadingStatusRow>> = flow {
        calls += "observeReadingStatuses"
        emit(db.selectReadingStatuses())
    }

    // The rescan path never writes a single book's reading state; a call here means the probe is measuring
    // something other than what it documents.
    override suspend fun updateReadingPosition(
        bookId: String,
        lastPage: Int,
        progressPercent: Int,
        lastOpenedEpochDay: Long,
    ) = throw UnsupportedOperationException("not part of a rescan")

    override suspend fun updateEpubPosition(
        bookId: String,
        locator: String,
        progressPercent: Int,
        lastOpenedEpochDay: Long,
    ) = throw UnsupportedOperationException("not part of a rescan")

    override suspend fun updateSpoilerHeight(bookId: String, heightFraction: Float) =
        throw UnsupportedOperationException("not part of a rescan")

    override suspend fun updateReadingStatus(bookId: String, readingStatus: String?) =
        throw UnsupportedOperationException("not part of a rescan")
}

private class SqliteBookmarkDao(private val db: RecordingSqlite) : FakeBookmarkDao() {

    override fun observeForBook(bookId: String): Flow<List<BookmarkEntity>> = flowOf(emptyList())

    override suspend fun insert(bookmark: BookmarkEntity): Long =
        throw UnsupportedOperationException("the probe seeds bookmarks through raw SQL")

    override suspend fun delete(id: Long) = throw UnsupportedOperationException("not part of a rescan")

    override suspend fun deleteForBook(bookId: String) =
        throw UnsupportedOperationException("the cascade must not fall back to one statement per book")

    // The chunked primitive the production cascade calls (M6/T16, FIX 1): real SQL on the recording engine.
    override suspend fun deleteForBookIds(bookIds: List<String>) = db.deleteBookmarksForBookIds(bookIds)
}

private class SqliteAnnotationDao(private val db: RecordingSqlite) : FakeAnnotationDao() {

    override fun observeForBook(bookId: String): Flow<List<AnnotationEntity>> = flowOf(emptyList())

    override suspend fun insert(annotation: AnnotationEntity): Long =
        throw UnsupportedOperationException("the probe seeds annotations through raw SQL")

    override suspend fun updateNote(id: Long, note: String?) =
        throw UnsupportedOperationException("not part of a rescan")

    override suspend fun delete(id: Long) = throw UnsupportedOperationException("not part of a rescan")

    override suspend fun deleteForBook(bookId: String) =
        throw UnsupportedOperationException("the cascade must not fall back to one statement per book")

    override suspend fun deleteForBookIds(bookIds: List<String>) = db.deleteAnnotationsForBookIds(bookIds)
}

/** `allBooks()`: the whole table, no ordering (the merge only needs a map by id). */
private const val SELECT_ALL_BOOKS: String = "SELECT * FROM books"

/** `observeReadingStatuses()`: the narrow projection the library's status labels read. */
private const val SELECT_READING_STATUSES: String = "SELECT id, readingStatus FROM books"

/** The columns of `books`, i.e. the bound variables of Room's INSERT for one row. */
private const val BOOK_COLUMNS: Int = 16

private const val INSERT_BOOK: String =
    "INSERT INTO `books` (`id`,`uri`,`title`,`author`,`language`,`format`,`fileSizeBytes`,`coverPath`," +
        "`progressPercent`,`lastOpenedEpochDay`,`lastPage`,`locator`,`spoilerHeightFraction`,`supported`," +
        "`addedAtEpochDay`,`readingStatus`) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"

private const val UPDATE_BOOK: String =
    "UPDATE `books` SET `id` = ?,`uri` = ?,`title` = ?,`author` = ?,`language` = ?,`format` = ?," +
        "`fileSizeBytes` = ?,`coverPath` = ?,`progressPercent` = ?,`lastOpenedEpochDay` = ?,`lastPage` = ?," +
        "`locator` = ?,`spoilerHeightFraction` = ?,`supported` = ?,`addedAtEpochDay` = ?,`readingStatus` = ? " +
        "WHERE `id` = ?"

private const val INSERT_BOOKMARK: String =
    "INSERT INTO bookmarks (bookId, locator, label, createdAtEpochDay) VALUES (?,?,?,?)"

private const val INSERT_ANNOTATION: String =
    "INSERT INTO annotations (bookId, locator, selectedText, note, createdAtEpochDay) VALUES (?,?,?,?,?)"
