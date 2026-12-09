package dev.carlos.ereader.data.local

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.SQLException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Executes the replace-all restore statements against a real SQLite engine (M6/T11, S11 rule 3, Risk
 * item 1 — stored data).
 *
 * WHY this exists next to [ReadingBackupServiceTest] and [ReadingRestorePlannerTest]: those pin the rules
 * (which book an entry belongs to, what the counts say) and the statement *order* through a fake. This one
 * proves what SQLite *does* with the SQL the DAO actually runs: the exported v7 schema
 * (`schemas/…/7.json` `createSql`, the shape every user has after T10) is created here, seeded with real
 * rows, and the restore statements — taken from [RestoreSql], the very constants the Room `@Query`
 * annotations use — are executed. A statement list can be right while the SQL is wrong; a real engine
 * cannot.
 *
 * The two properties that only a real engine can show:
 *  1. the reset rewrites the reading columns and *nothing else* (a `SET` that forgot a column would leave
 *     one book's old locator on a book the backup never mentioned), and
 *  2. the whole replace-all is ONE transaction: a failure after the wipe rolls every row back, because a
 *     half-applied restore is the one outcome S11 forbids (the user's reading data would be gone with
 *     nothing loaded in its place).
 *
 * Needs `testImplementation("org.xerial:sqlite-jdbc:3.41.2.2")` (JVM, no device, never packaged in the APK).
 */
class RestoreRealSqliteProbeTest {

    private lateinit var connection: Connection

    private val bookColumns = listOf(
        "id", "uri", "title", "author", "language", "format", "fileSizeBytes", "coverPath",
        "progressPercent", "lastOpenedEpochDay", "lastPage", "locator", "spoilerHeightFraction",
        "supported", "addedAtEpochDay", "readingStatus",
    )

    @Before
    fun openDatabase() {
        Class.forName("org.sqlite.JDBC")
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        exec(exportedCreateSql(version = 7, table = "books"))
        exec(exportedCreateSql(version = 7, table = "bookmarks"))
        exec(exportedCreateSql(version = 7, table = "annotations"))
    }

    @After
    fun closeDatabase() {
        connection.close()
    }

    @Test
    fun `the replace-all rewrites exactly the reading data of the matched book`() {
        seedLibrary()

        executeReplaceAll()

        // The matched book carries the backup's reading data.
        assertEquals(
            listOf(
                listOf(
                    "b1", "content://tree/dune.epub", "Dune", "Frank Herbert", "en", "EPUB", "2048",
                    "/covers/dune.jpg", "42", "20600", "7", "LOCATOR-BACKUP", "0.4", "1", "20000", "READING",
                ),
                // The unmatched book is reset to the defaults — including its manual status override, which
                // is reading data (S11 scope) and would otherwise outlive the restore.
                listOf(
                    "b2", "content://tree/hobbit.pdf", "The Hobbit", "J. R. R. Tolkien", "en", "PDF", "4096",
                    null, "0", null, "0", null, null, "1", "20001", null,
                ),
            ),
            rows("books", bookColumns),
        )
        // Only the backup's rows exist, keyed to the current book id. AUTOINCREMENT carries on from the
        // wiped rows (ids are never reused): the annotation sheet addresses rows by id.
        assertEquals(
            listOf(
                listOf("3", "b1", "NEW-B1", "Chapter 2", "20550"),
                listOf("4", "b1", "NEW-B2", "Chapter 9", "20551"),
            ),
            rows("bookmarks", listOf("id", "bookId", "locator", "label", "createdAtEpochDay")),
        )
        assertEquals(
            listOf(listOf("2", "b1", "NEW-A1", "the sea", null, "20552")),
            rows("annotations", listOf("id", "bookId", "locator", "selectedText", "note", "createdAtEpochDay")),
        )
    }

    @Test
    fun `a restore that loads nothing still resets every book and wipes the lists`() {
        seedLibrary()

        exec(RestoreSql.RESET_ALL_BOOK_READING)
        exec(RestoreSql.DELETE_ALL_BOOKMARKS)
        exec(RestoreSql.DELETE_ALL_ANNOTATIONS)

        assertEquals(0L, scalar("SELECT COUNT(*) FROM bookmarks"))
        assertEquals(0L, scalar("SELECT COUNT(*) FROM annotations"))
        assertEquals(
            listOf(
                listOf(
                    "b1", "content://tree/dune.epub", "Dune", "Frank Herbert", "en", "EPUB", "2048",
                    "/covers/dune.jpg", "0", null, "0", null, "0.4", "1", "20000", null,
                ),
                listOf(
                    "b2", "content://tree/hobbit.pdf", "The Hobbit", "J. R. R. Tolkien", "en", "PDF", "4096",
                    null, "0", null, "0", null, null, "1", "20001", null,
                ),
            ),
            rows("books", bookColumns),
        )
    }

    @Test
    fun `a failure after the wipe rolls the whole replace-all back`() {
        seedLibrary()
        val booksBefore = rows("books", bookColumns)
        val bookmarksBefore = rows("bookmarks", listOf("id", "bookId", "locator", "label", "createdAtEpochDay"))
        val annotationsBefore = rows(
            "annotations",
            listOf("id", "bookId", "locator", "selectedText", "note", "createdAtEpochDay"),
        )

        connection.autoCommit = false
        try {
            // The destructive half runs first inside the transaction Room wraps around the DAO function.
            exec(RestoreSql.RESET_ALL_BOOK_READING)
            exec(RestoreSql.DELETE_ALL_BOOKMARKS)
            exec(RestoreSql.DELETE_ALL_ANNOTATIONS)
            // Then a statement fails (an annotation without its selected text: the table refuses it). In
            // production a throwing load is what Room rolls back; the engine must leave every row as it was.
            assertThrows(SQLException::class.java) {
                exec(
                    "INSERT INTO annotations (bookId, locator, note, createdAtEpochDay) " +
                        "VALUES ('b1', 'BROKEN', NULL, 20612)",
                )
            }
            connection.rollback()
        } finally {
            connection.autoCommit = true
        }

        assertEquals("every book must survive byte for byte", booksBefore, rows("books", bookColumns))
        assertEquals(
            "every bookmark must survive byte for byte",
            bookmarksBefore,
            rows("bookmarks", listOf("id", "bookId", "locator", "label", "createdAtEpochDay")),
        )
        assertEquals(
            "every annotation must survive byte for byte",
            annotationsBefore,
            rows("annotations", listOf("id", "bookId", "locator", "selectedText", "note", "createdAtEpochDay")),
        )
    }

    /**
     * The DAO's statement sequence, executed against the live engine.
     *
     * Reads [RestoreSql] instead of restating the SQL: the point of the probe is that the production
     * statements run, and the tripwire in `LibraryBackupContractTest` pins that the Room `@Query`
     * annotations use these same constants.
     */
    private fun executeReplaceAll() {
        exec(RestoreSql.RESET_ALL_BOOK_READING)
        exec(RestoreSql.DELETE_ALL_BOOKMARKS)
        exec(RestoreSql.DELETE_ALL_ANNOTATIONS)
        // Binding by position: SQLite numbers a statement's parameters in the order they first appear, so
        // the six named parameters of APPLY_BOOK_READING are 1..6 in declaration order.
        prepare(RestoreSql.APPLY_BOOK_READING).use { statement ->
            statement.setInt(1, 42)
            statement.setInt(2, 7)
            statement.setString(3, "LOCATOR-BACKUP")
            statement.setLong(4, 20_600L)
            statement.setString(5, "READING")
            statement.setString(6, "b1")
            statement.execute()
        }
        // Row inserts are the DAO's `@Insert` entities, whose generated SQL this probe cannot replay; it
        // inserts the same columns by hand (the values are the ones the mapper built).
        exec(
            "INSERT INTO bookmarks (bookId, locator, label, createdAtEpochDay) VALUES " +
                "('b1', 'NEW-B1', 'Chapter 2', 20550), ('b1', 'NEW-B2', 'Chapter 9', 20551)",
        )
        exec(
            "INSERT INTO annotations (bookId, locator, selectedText, note, createdAtEpochDay) VALUES " +
                "('b1', 'NEW-A1', 'the sea', NULL, 20552)",
        )
    }

    /** Two books with every reading column exercised, two bookmarks and one annotation. */
    private fun seedLibrary() {
        exec(
            "INSERT INTO books (id, uri, title, author, language, format, fileSizeBytes, coverPath, " +
                "progressPercent, lastOpenedEpochDay, lastPage, locator, spoilerHeightFraction, " +
                "supported, addedAtEpochDay, readingStatus) VALUES " +
                "('b1', 'content://tree/dune.epub', 'Dune', 'Frank Herbert', 'en', 'EPUB', 2048, " +
                "'/covers/dune.jpg', 12, 20500, 3, 'LOCATOR-CURRENT', 0.4, 1, 20000, 'TO_READ'), " +
                "('b2', 'content://tree/hobbit.pdf', 'The Hobbit', 'J. R. R. Tolkien', 'en', 'PDF', 4096, " +
                "NULL, 77, 20510, 88, NULL, NULL, 1, 20001, NULL)",
        )
        exec(
            "INSERT INTO bookmarks (bookId, locator, label, createdAtEpochDay) VALUES " +
                "('b1', 'OLD-B1', 'Chapter 1', 20400), ('b2', 'OLD-B2', 'Page 8', 20401)",
        )
        exec(
            "INSERT INTO annotations (bookId, locator, selectedText, note, createdAtEpochDay) VALUES " +
                "('b1', 'OLD-A1', 'an old quote', 'an old note', 20402)",
        )
    }

    private fun exec(sql: String) {
        connection.createStatement().use { it.execute(sql) }
    }

    private fun prepare(sql: String): PreparedStatement = connection.prepareStatement(sql)

    private fun scalar(sql: String): Long =
        connection.createStatement().use { st ->
            st.executeQuery(sql).use { rs ->
                assertTrue("no row for query: $sql", rs.next())
                rs.getLong(1)
            }
        }

    /** [table] as text, one row per record, [columns] in order (driver types vary; the values must not). */
    private fun rows(table: String, columns: List<String>): List<List<String?>> {
        val sql = "SELECT ${columns.joinToString(", ")} FROM `$table` ORDER BY rowid"
        connection.createStatement().use { st ->
            st.executeQuery(sql).use { rs ->
                val out = mutableListOf<List<String?>>()
                while (rs.next()) out += columns.map { rs.getString(it) }
                return out
            }
        }
    }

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
}
