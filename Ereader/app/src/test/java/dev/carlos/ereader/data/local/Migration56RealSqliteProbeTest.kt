package dev.carlos.ereader.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Executes the real [MIGRATION_5_6] against a real SQLite engine (M6/T9, Risk item 1).
 *
 * WHY this exists next to [MigrationContractTest]: that test proves the *statement list* by
 * recording what the migration says. This one proves what SQLite *does* with it: the v5 table the
 * user actually has (created from the exported 5.json `createSql`) keeps every value of every
 * column, gains exactly one nullable TEXT column at the end with no DEFAULT, and the sibling
 * `bookmarks` table is untouched. A statement list can be right while the SQL is wrong; a real
 * engine cannot.
 *
 * Needs `testImplementation("org.xerial:sqlite-jdbc:3.41.2.2")` on the unit-test classpath (JVM,
 * no device).
 */
class Migration56RealSqliteProbeTest {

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
        exec(exportedCreateSql(version = 5, table = "books"))

        assertEquals(
            listOf("ALTER TABLE books ADD COLUMN readingStatus TEXT"),
            runMigration(),
        )
    }

    @Test
    fun `every v5 row keeps every value and gains a null readingStatus`() {
        exec(exportedCreateSql(version = 5, table = "books"))
        val v5Columns = exportedBookColumnNames(version = 5)

        // Three realistic rows: a fully-read book with a resume locator and a mask height, a
        // never-opened book whose reading state is all NULL, and a mid-read PDF.
        exec(
            "INSERT INTO books (id, uri, title, author, language, format, fileSizeBytes, coverPath, " +
                "progressPercent, lastOpenedEpochDay, lastPage, locator, spoilerHeightFraction, " +
                "supported, addedAtEpochDay) VALUES " +
                "('b1', 'content://tree/books/one.epub', 'Book One', 'Author A', 'en', 'EPUB', 2048, " +
                "'/covers/one.jpg', 100, 20400, 42, 'JSON-LOCATOR', 0.4, 1, 20000), " +
                "('b2', 'content://tree/books/two.pdf', 'Book Two', 'Author B', 'es', 'PDF', 999999, NULL, " +
                "0, NULL, 0, NULL, NULL, 1, 20001), " +
                "('b3', 'content://tree/books/three.pdf', 'Book Three', 'Author C', 'de', 'PDF', 512, " +
                "'/covers/three.jpg', 42, 20612, 7, NULL, 0.25, 0, 20002)",
        )
        val before = rows(v5Columns)

        runMigration()

        assertEquals("every pre-migration value must survive byte for byte", before, rows(v5Columns))
        assertEquals(
            "a pre-existing row must gain NULL, never a fabricated status",
            0L,
            scalar("SELECT COUNT(*) FROM books WHERE readingStatus IS NOT NULL"),
        )
    }

    @Test
    fun `the migrated table matches the exported v6 schema column for column`() {
        exec(exportedCreateSql(version = 5, table = "books"))
        exec(exportedCreateSql(version = 5, table = "bookmarks"))

        runMigration()

        val expected = exportedBookFields(version = 6)
        val actual = tableInfo("books")

        assertEquals(expected.map { it.name }, actual.map { it.name })
        assertEquals(expected.map { it.affinity }, actual.map { it.type })
        assertEquals(expected.map { it.notNull }, actual.map { it.notNull })
        // 6.json carries no `defaultValue` for any column: the migration must not have invented one.
        actual.forEach { column -> assertNull("column ${column.name} gained a DEFAULT", column.defaultValue) }
        // ...and `id` stays the only primary key column.
        assertEquals(listOf("id"), actual.filter { it.primaryKey > 0 }.map { it.name })

        val added = actual.last()
        assertEquals("readingStatus", added.name)
        assertEquals("TEXT", added.type)
        assertTrue("readingStatus must be nullable", !added.notNull)
    }

    @Test
    fun `the bookmarks table is untouched by the migration`() {
        exec(exportedCreateSql(version = 5, table = "books"))
        exec(exportedCreateSql(version = 5, table = "bookmarks"))
        val before = tableInfo("bookmarks")

        runMigration()

        assertEquals(before, tableInfo("bookmarks"))
    }

    /** Runs the production migration against the live connection, recording every statement. */
    private fun runMigration(): List<String> {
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

        MIGRATION_5_6.migrate(db)
        return statements
    }

    private fun exec(sql: String) {
        connection.createStatement().use { it.execute(sql) }
    }

    private fun scalar(sql: String): Long {
        connection.createStatement().use { st ->
            st.executeQuery(sql).use { rs ->
                assertTrue(rs.next())
                return rs.getLong(1)
            }
        }
    }

    private fun rows(columns: List<String>): List<List<Any?>> {
        val sql = "SELECT ${columns.joinToString(", ")} FROM books ORDER BY id"
        connection.createStatement().use { st ->
            st.executeQuery(sql).use { rs ->
                val out = mutableListOf<List<Any?>>()
                while (rs.next()) out += columns.map { rs.getObject(it) }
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

    private fun exportedBookFields(version: Int): List<ExportedField> {
        val text = exportedSchema(version)
        val blockStart = text.indexOf("\"tableName\": \"books\"")
        assertTrue("books table not found in schema v$version", blockStart >= 0)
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
        assertTrue("no fields parsed from the books table of schema v$version", fields.isNotEmpty())
        return fields
    }

    private fun exportedBookColumnNames(version: Int): List<String> =
        exportedBookFields(version).map { it.name }

    private fun exportedSchema(version: Int): String {
        val schemaFile = File("schemas/dev.carlos.ereader.data.local.EreaderDatabase/$version.json")
        assertTrue("schema export missing: $schemaFile", schemaFile.exists())
        return schemaFile.readText()
    }
}
