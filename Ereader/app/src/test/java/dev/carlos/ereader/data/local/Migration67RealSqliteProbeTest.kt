package dev.carlos.ereader.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Executes the real [MIGRATION_6_7] against a real SQLite engine (M6/T10, S10, Risk item 1).
 *
 * WHY this exists next to [MigrationContractTest]: that test proves the *statement list* by recording
 * what the migration says. This one proves what SQLite *does* with it: the v6 database the user
 * actually has (created from the exported 6.json `createSql`) keeps every value of every column of
 * both `books` and `bookmarks`, gains an empty `annotations` table whose shape matches the exported
 * 7.json column for column (affinity, nullability, no invented DEFAULT, `id` as the only primary key,
 * AUTOINCREMENT), and that the table actually behaves as the entity documents — a NULL note is a
 * pure highlight, `selectedText` cannot be missing, and ids are never reused. A statement list can be
 * right while the SQL is wrong; a real engine cannot.
 *
 * The v5 -> v7 test covers the other upgrade path a real device can take: a user who never installed
 * the T9 build jumps two versions, so both migrations have to chain.
 *
 * Needs `testImplementation("org.xerial:sqlite-jdbc:3.41.2.2")` on the unit-test classpath (JVM, no
 * device, never packaged in the APK).
 */
class Migration67RealSqliteProbeTest {

    private lateinit var connection: Connection

    @Before
    fun openDatabase() {
        Class.forName("org.sqlite.JDBC")
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
    }

    @After
    fun closeDatabase() {
        connection.close()
    }

    @Test
    fun `the migration runs against real sqlite as exactly one additive statement`() {
        createVersion6Tables()

        assertEquals(
            listOf(exportedCreateSql(version = 7, table = "annotations")),
            runMigration(MIGRATION_6_7),
        )
        // ...and the engine really has the table afterwards: a statement that "ran" without creating
        // anything would still satisfy the recording above.
        assertEquals(0L, scalar("SELECT COUNT(*) FROM annotations"))
    }

    @Test
    fun `every v6 row keeps every value and the annotations table starts empty`() {
        createVersion6Tables()
        val v6BookColumns = exportedFields(version = 6, table = "books").map { it.name }
        val v6BookmarkColumns = exportedFields(version = 6, table = "bookmarks").map { it.name }

        // Three realistic books (a fully-read EPUB with every reading-state field set, a never-opened
        // PDF whose state is all NULL, a mid-read book with a manual status) and two bookmarks.
        exec(
            "INSERT INTO books (id, uri, title, author, language, format, fileSizeBytes, coverPath, " +
                "progressPercent, lastOpenedEpochDay, lastPage, locator, spoilerHeightFraction, " +
                "supported, addedAtEpochDay, readingStatus) VALUES " +
                "('b1', 'content://tree/books/one.epub', 'Book One', 'Author A', 'en', 'EPUB', 2048, " +
                "'/covers/one.jpg', 100, 20400, 42, 'JSON-LOCATOR', 0.4, 1, 20000, 'FINISHED'), " +
                "('b2', 'content://tree/books/two.pdf', 'Book Two', 'Author B', 'es', 'PDF', 999999, NULL, " +
                "0, NULL, 0, NULL, NULL, 1, 20001, NULL), " +
                "('b3', 'content://tree/books/three.pdf', 'Book Three', 'Author C', 'de', 'PDF', 512, " +
                "'/covers/three.jpg', 42, 20612, 7, NULL, 0.25, 0, 20002, 'READING')",
        )
        exec(
            "INSERT INTO bookmarks (id, bookId, locator, label, createdAtEpochDay) VALUES " +
                "(1, 'b1', 'BOOKMARK-LOCATOR-1', 'Chapter 3', 20600), " +
                "(2, 'b1', 'BOOKMARK-LOCATOR-2', 'Chapter 7', 20601)",
        )
        val booksBefore = rows("books", v6BookColumns)
        val bookmarksBefore = rows("bookmarks", v6BookmarkColumns)

        runMigration(MIGRATION_6_7)

        assertEquals("every pre-migration book value must survive byte for byte", booksBefore, rows("books", v6BookColumns))
        assertEquals(
            "every pre-migration bookmark must survive byte for byte",
            bookmarksBefore,
            rows("bookmarks", v6BookmarkColumns),
        )
        // A new table is born empty: a migration that seeded it (or worse, moved bookmark rows into it)
        // would be inventing annotations the user never made.
        assertEquals(0L, scalar("SELECT COUNT(*) FROM annotations"))
    }

    @Test
    fun `the annotations table matches the exported v7 schema column for column`() {
        createVersion6Tables()

        runMigration(MIGRATION_6_7)

        val expected = exportedFields(version = 7, table = "annotations")
        val actual = tableInfo("annotations")

        assertEquals(expected.map { it.name }, actual.map { it.name })
        assertEquals(expected.map { it.affinity }, actual.map { it.type })
        assertEquals(expected.map { it.notNull }, actual.map { it.notNull })
        // 7.json carries no `defaultValue` for any annotations column: the migration must not have
        // invented one, or "no note" would read as an empty note forever.
        actual.forEach { column -> assertNull("column ${column.name} gained a DEFAULT", column.defaultValue) }
        // ...and `id` stays the only primary key column.
        assertEquals(listOf("id"), actual.filter { it.primaryKey > 0 }.map { it.name })
        // The one nullable column is the note: S10's "a note = highlight + free text", so NULL is the
        // pure highlight and must stay storable.
        assertEquals(listOf("note"), actual.filter { !it.notNull }.map { it.name })
    }

    @Test
    fun `an annotation stores a null note, needs its selected text and never reuses ids`() {
        createVersion6Tables()
        runMigration(MIGRATION_6_7)

        // A pure highlight (no note) and a highlight with a note: the two shapes S10 describes.
        exec(
            "INSERT INTO annotations (bookId, locator, selectedText, note, createdAtEpochDay) VALUES " +
                "('b1', 'LOCATOR-1', 'the sea was calm', NULL, 20612)",
        )
        exec(
            "INSERT INTO annotations (bookId, locator, selectedText, note, createdAtEpochDay) VALUES " +
                "('b1', 'LOCATOR-2', 'and the wind rose', 'reminds me of chapter one', 20613)",
        )

        assertEquals(
            listOf(
                listOf("1", "b1", "LOCATOR-1", "the sea was calm", null, "20612"),
                listOf("2", "b1", "LOCATOR-2", "and the wind rose", "reminds me of chapter one", "20613"),
            ),
            rows("annotations", listOf("id", "bookId", "locator", "selectedText", "note", "createdAtEpochDay")),
        )

        // Deleting the note row and annotating again must not reuse id 2: the sheet addresses rows by id
        // (delete, edit the note), so a reused id would edit an annotation the user is not looking at.
        exec("DELETE FROM annotations WHERE id = 2")
        exec(
            "INSERT INTO annotations (bookId, locator, selectedText, note, createdAtEpochDay) VALUES " +
                "('b1', 'LOCATOR-3', 'the wind fell', NULL, 20614)",
        )
        assertEquals(3L, scalar("SELECT id FROM annotations WHERE locator = 'LOCATOR-3'"))

        // `selectedText` is the annotation's reason to exist (the export prints it), so the schema must
        // refuse an annotation without it instead of storing a nameless row.
        assertThrows(SQLException::class.java) {
            exec(
                "INSERT INTO annotations (bookId, locator, note, createdAtEpochDay) VALUES " +
                    "('b1', 'LOCATOR-4', 'nameless', 20615)",
            )
        }
        assertEquals(2L, scalar("SELECT COUNT(*) FROM annotations"))

        // The foreign-key-less design (bookmarks precedent): a row for a book the library no longer has
        // is still storable, because deleting a book is a later flow (T15) and nothing else writes here.
        exec(
            "INSERT INTO annotations (bookId, locator, selectedText, note, createdAtEpochDay) VALUES " +
                "('gone-book', 'LOCATOR-5', 'dangling', NULL, 20616)",
        )
        assertEquals(3L, scalar("SELECT COUNT(*) FROM annotations"))
    }

    @Test
    fun `the bookmarks table is untouched by the migration`() {
        createVersion6Tables()
        val before = tableInfo("bookmarks")

        runMigration(MIGRATION_6_7)

        assertEquals(before, tableInfo("bookmarks"))
    }

    @Test
    fun `a v5 database reaches v7 through both migrations`() {
        // A device that skipped the T9 build upgrades v5 -> v6 -> v7 in one open, so the two migrations
        // have to chain: the appended column of the first must not confuse the table creation of the
        // second.
        exec(exportedCreateSql(version = 5, table = "books"))
        exec(exportedCreateSql(version = 5, table = "bookmarks"))
        exec(
            "INSERT INTO books (id, uri, title, author, language, format, fileSizeBytes, coverPath, " +
                "progressPercent, lastOpenedEpochDay, lastPage, locator, spoilerHeightFraction, " +
                "supported, addedAtEpochDay) VALUES " +
                "('b1', 'content://tree/books/one.epub', 'Book One', 'Author A', 'en', 'EPUB', 2048, " +
                "'/covers/one.jpg', 73, 20400, 42, 'JSON-LOCATOR', 0.4, 1, 20000)",
        )

        runMigration(MIGRATION_5_6)
        runMigration(MIGRATION_6_7)

        assertEquals(
            listOf(
                listOf(
                    "b1", "content://tree/books/one.epub", "Book One", "Author A", "en", "EPUB", "2048",
                    "/covers/one.jpg", "73", "20400", "42", "JSON-LOCATOR", "0.4", "1", "20000", null,
                ),
            ),
            rows("books", exportedFields(version = 7, table = "books").map { it.name }),
        )
        assertTrue("the annotations table must exist after both migrations", tableInfo("annotations").isNotEmpty())
        assertEquals(0L, scalar("SELECT COUNT(*) FROM annotations"))
    }

    /** Runs [migration] against the live connection, recording every statement it executes. */
    private fun runMigration(migration: Migration): List<String> {
        val statements = mutableListOf<String>()
        val db = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            when (method.name) {
                "execSQL" -> {
                    val sql = args!![0] as String
                    statements += sql
                    exec(sql)
                    null
                }
                else -> throw UnsupportedOperationException(
                    "the migration called ${method.name}, which this probe does not forward",
                )
            }
        } as SupportSQLiteDatabase

        migration.migrate(db)
        return statements
    }

    /** The tables of [version]'s export, so a probe works on the shape the user really has. */
    private fun createVersion6Tables() {
        exec(exportedCreateSql(version = 6, table = "books"))
        exec(exportedCreateSql(version = 6, table = "bookmarks"))
    }

    private fun exec(sql: String) {
        connection.createStatement().use { it.execute(sql) }
    }

    private fun scalar(sql: String): Long {
        connection.createStatement().use { st ->
            st.executeQuery(sql).use { rs ->
                assertTrue("no row for query: $sql", rs.next())
                return rs.getLong(1)
            }
        }
    }

    /**
     * [table] as text, one row per record, [columns] in order.
     *
     * Text and not driver-typed objects: sqlite-jdbc hands back Integer or Long depending on the value
     * and the column, and a "the value survived" assertion must not hinge on which one it picked.
     */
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

    private data class ExportedField(val name: String, val affinity: String, val notNull: Boolean)

    private data class TableInfoColumn(
        val name: String,
        val type: String,
        val notNull: Boolean,
        val defaultValue: String?,
        val primaryKey: Int,
    )

    private fun tableInfo(table: String): List<TableInfoColumn> =
        connection.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
                val out = mutableListOf<TableInfoColumn>()
                while (rs.next()) {
                    out += TableInfoColumn(
                        name = rs.getString("name"),
                        type = rs.getString("type"),
                        notNull = rs.getInt("notnull") == 1,
                        defaultValue = rs.getString("dflt_value"),
                        primaryKey = rs.getInt("pk"),
                    )
                }
                out
            }
        }

    private fun exportedCreateSql(version: Int, table: String): String {
        val text = exportedSchema(version)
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

    private fun exportedFields(version: Int, table: String): List<ExportedField> {
        val text = exportedSchema(version)
        val blockStart = text.indexOf("\"tableName\": \"$table\"")
        assertTrue("table $table not found in schema v$version", blockStart >= 0)
        val nextTable = text.indexOf("\"tableName\": \"", startIndex = blockStart + 1)
        val block = if (nextTable < 0) text.substring(blockStart) else text.substring(blockStart, nextTable)
        val pattern = Regex(
            """columnName": "([^"]+)",\s*"affinity": "([A-Z]+)"(?:,\s*"notNull": (true|false))?""",
        )
        val fields = pattern.findAll(block).map { match ->
            ExportedField(
                name = match.groupValues[1],
                affinity = match.groupValues[2],
                notNull = match.groupValues[3] == "true",
            )
        }.toList()
        assertTrue("no fields parsed from the $table table of schema v$version", fields.isNotEmpty())
        return fields
    }

    private fun exportedSchema(version: Int): String {
        val schemaFile = File("schemas/dev.carlos.ereader.data.local.EreaderDatabase/$version.json")
        assertTrue("schema export missing: $schemaFile", schemaFile.exists())
        return schemaFile.readText()
    }
}
