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
 * Executes the real [MIGRATION_7_8] against a real SQLite engine (M9/T1, S3/S6/S8, Risk item 1).
 *
 * WHY this exists next to [MigrationContractTest]: that test proves the *statement list* by recording
 * what the migration says. This one proves what SQLite *does* with it: a v7 database (books,
 * bookmarks, annotations) keeps every value byte for byte, gains the `shelves` and `shelf_books`
 * tables with exactly the exported v8 shape and indices, and the foreign-key cascades hold — deleting
 * a shelf deletes only its links, deleting a book deletes only its link, no shelf operation ever
 * deletes a book, and a dangling link (a book row that no longer exists) is refused by the engine and
 * excluded by the shelf-books inner join that is the visibility rule (S3).
 *
 * Needs `testImplementation("org.xerial:sqlite-jdbc:3.41.2.2")` on the unit-test classpath (JVM, no
 * device, never packaged in the APK).
 */
class Migration78RealSqliteProbeTest {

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
    fun `the migration runs against real sqlite as exactly the additive statements`() {
        createVersion7Tables()

        assertEquals(expectedMigrationStatements(), runMigration(MIGRATION_7_8))
        assertEquals(0L, scalar("SELECT COUNT(*) FROM shelves"))
        assertEquals(0L, scalar("SELECT COUNT(*) FROM shelf_books"))
    }

    @Test
    fun `every v7 row keeps every value and the new tables start empty`() {
        createVersion7Tables()
        val bookColumns = exportedFields(version = 7, table = "books").map { it.name }
        val bookmarkColumns = exportedFields(version = 7, table = "bookmarks").map { it.name }
        val annotationColumns = exportedFields(version = 7, table = "annotations").map { it.name }

        exec(
            "INSERT INTO books (id, uri, title, author, language, format, fileSizeBytes, coverPath, " +
                "progressPercent, lastOpenedEpochDay, lastPage, locator, spoilerHeightFraction, " +
                "supported, addedAtEpochDay, readingStatus) VALUES " +
                "('b1', 'content://tree/books/one.epub', 'Book One', 'Author A', 'en', 'EPUB', 2048, " +
                "'/covers/one.jpg', 100, 20400, 42, 'JSON-LOCATOR', 0.4, 1, 20000, 'FINISHED'), " +
                "('b2', 'content://tree/books/two.pdf', 'Book Two', 'Author B', 'es', 'PDF', 999999, " +
                "NULL, 0, NULL, 0, NULL, NULL, 1, 20001, NULL)",
        )
        exec(
            "INSERT INTO bookmarks (id, bookId, locator, label, createdAtEpochDay) VALUES " +
                "(1, 'b1', 'BOOKMARK-LOCATOR-1', 'Chapter 3', 20600)",
        )
        exec(
            "INSERT INTO annotations (id, bookId, locator, selectedText, note, createdAtEpochDay) VALUES " +
                "(1, 'b1', 'ANNOTATION-LOCATOR-1', 'the sea was calm', NULL, 20612)",
        )
        val booksBefore = rows("books", bookColumns)
        val bookmarksBefore = rows("bookmarks", bookmarkColumns)
        val annotationsBefore = rows("annotations", annotationColumns)

        runMigration(MIGRATION_7_8)

        assertEquals("every pre-migration book must survive byte for byte", booksBefore, rows("books", bookColumns))
        assertEquals(
            "every pre-migration bookmark must survive byte for byte",
            bookmarksBefore,
            rows("bookmarks", bookmarkColumns),
        )
        assertEquals(
            "every pre-migration annotation must survive byte for byte",
            annotationsBefore,
            rows("annotations", annotationColumns),
        )
        assertEquals(0L, scalar("SELECT COUNT(*) FROM shelves"))
        assertEquals(0L, scalar("SELECT COUNT(*) FROM shelf_books"))
    }

    @Test
    fun `the new tables match the exported v8 schema column for column`() {
        createVersion7Tables()
        runMigration(MIGRATION_7_8)

        listOf("shelves", "shelf_books").forEach { table ->
            val expected = exportedFields(version = 8, table = table)
            val actual = tableInfo(table)

            assertEquals("$table column names", expected.map { it.name }, actual.map { it.name })
            assertEquals("$table affinities", expected.map { it.affinity }, actual.map { it.type })
            assertEquals("$table nullability", expected.map { it.notNull }, actual.map { it.notNull })
            // 8.json carries no `defaultValue`: the migration must not have invented one.
            actual.forEach { column -> assertNull("$table.${column.name} gained a DEFAULT", column.defaultValue) }
            // `id` stays the only primary key column.
            assertEquals("$table primary keys", listOf("id"), actual.filter { it.primaryKey > 0 }.map { it.name })
        }

        // The unique (shelfId, bookId) index enforces one link per book per shelf, and the bookId
        // index keeps the book deletion cascade off a full table scan.
        val indices = indexList("shelf_books").associateBy { it.name }
        assertTrue(
            "the unique shelf/book index is missing: ${indices.keys}",
            indices["index_shelf_books_shelfId_bookId"]?.unique == true,
        )
        assertTrue(
            "the bookId index is missing: ${indices.keys}",
            indices.containsKey("index_shelf_books_bookId"),
        )

        // Both foreign keys are explicit in the entity, so the cascade is the engine's (and never a
        // Kotlin loop): a shelf delete drops links, a book delete drops links.
        val foreignKeys = foreignKeys("shelf_books").associateBy { it.from }
        assertEquals(
            listOf("bookId" to "books", "shelfId" to "shelves"),
            foreignKeys.values.map { it.from to it.table }.sortedBy { it.first },
        )
        foreignKeys.values.forEach { fk ->
            assertEquals("onDelete of ${fk.from} must cascade", "CASCADE", fk.onDelete)
        }
    }

    @Test
    fun `deleting a shelf drops only its links and deleting a book drops only its link`() {
        exec("PRAGMA foreign_keys = ON")
        createVersion7Tables()
        exec(
            "INSERT INTO books (id, uri, title, author, language, format, fileSizeBytes, coverPath, " +
                "progressPercent, lastOpenedEpochDay, lastPage, locator, spoilerHeightFraction, " +
                "supported, addedAtEpochDay, readingStatus) VALUES " +
                "('b1', 'content://tree/books/one.epub', 'Book One', 'Author A', 'en', 'EPUB', 2048, " +
                "'/covers/one.jpg', 100, 20400, 42, 'JSON-LOCATOR', 0.4, 1, 20000, 'FINISHED'), " +
                "('b2', 'content://tree/books/two.pdf', 'Book Two', 'Author B', 'es', 'PDF', 999999, " +
                "NULL, 0, NULL, 0, NULL, NULL, 1, 20001, NULL)",
        )
        exec(
            "INSERT INTO bookmarks (id, bookId, locator, label, createdAtEpochDay) VALUES " +
                "(1, 'b1', 'BOOKMARK-LOCATOR-1', 'Chapter 3', 20600)",
        )
        exec(
            "INSERT INTO annotations (id, bookId, locator, selectedText, note, createdAtEpochDay) VALUES " +
                "(1, 'b1', 'ANNOTATION-LOCATOR-1', 'the sea was calm', NULL, 20612)",
        )
        runMigration(MIGRATION_7_8)
        exec("INSERT INTO shelves (id, name, paletteKey, createdAtEpochDay) VALUES (1, 'Classics', 'oak', 20700)")
        exec("INSERT INTO shelves (id, name, paletteKey, createdAtEpochDay) VALUES (2, 'Sci-Fi', 'slate', 20701)")
        exec(
            "INSERT INTO shelf_books (shelfId, bookId, displayMode) VALUES " +
                "(1, 'b1', 'SPINE'), (1, 'b2', 'COVER'), (2, 'b1', 'COVER')",
        )

        // S3: deleting a shelf removes its links and nothing else — the books, their progress,
        // bookmarks and annotations stay, and the other shelf's link stays.
        exec("DELETE FROM shelves WHERE id = 1")
        assertEquals(2L, scalar("SELECT COUNT(*) FROM books"))
        assertEquals(1L, scalar("SELECT COUNT(*) FROM bookmarks"))
        assertEquals(1L, scalar("SELECT COUNT(*) FROM annotations"))
        assertEquals(
            listOf(listOf("2", "b1", "COVER")),
            rows("shelf_books", listOf("shelfId", "bookId", "displayMode")),
        )

        // Deleting a book removes its link, never the shelf, and never another book's link.
        exec("INSERT INTO shelf_books (shelfId, bookId, displayMode) VALUES (2, 'b2', 'SPINE')")
        exec("DELETE FROM books WHERE id = 'b2'")
        assertEquals(1L, scalar("SELECT COUNT(*) FROM shelves"))
        assertEquals(
            listOf(listOf("2", "b1", "COVER")),
            rows("shelf_books", listOf("shelfId", "bookId", "displayMode")),
        )

        // ...and deleting a shelf never deletes a book.
        exec("DELETE FROM shelf_books WHERE shelfId = 2")
        exec("DELETE FROM shelves WHERE id = 2")
        assertEquals(1L, scalar("SELECT COUNT(*) FROM books"))
        assertEquals(0L, scalar("SELECT COUNT(*) FROM shelves"))
        assertEquals(0L, scalar("SELECT COUNT(*) FROM shelf_books"))
    }

    @Test
    fun `a link must name a real book, is unique per shelf and a dangling link never surfaces`() {
        exec("PRAGMA foreign_keys = ON")
        createVersion7Tables()
        exec(
            "INSERT INTO books (id, uri, title, author, language, format, fileSizeBytes, coverPath, " +
                "progressPercent, lastOpenedEpochDay, lastPage, locator, spoilerHeightFraction, " +
                "supported, addedAtEpochDay, readingStatus) VALUES " +
                "('b1', 'content://tree/books/one.epub', 'Book One', 'Author A', 'en', 'EPUB', 2048, " +
                "NULL, 0, NULL, 0, NULL, NULL, 1, 20000, NULL)",
        )
        runMigration(MIGRATION_7_8)
        exec("INSERT INTO shelves (id, name, paletteKey, createdAtEpochDay) VALUES (1, 'Classics', 'oak', 20700)")

        // A link for a book that is not in `books` is refused by the engine: no phantom can be
        // created through the normal write path.
        assertThrows(SQLException::class.java) {
            exec("INSERT INTO shelf_books (shelfId, bookId, displayMode) VALUES (1, 'ghost', 'SPINE')")
        }
        assertEquals(0L, scalar("SELECT COUNT(*) FROM shelf_books"))

        exec("INSERT INTO shelf_books (shelfId, bookId, displayMode) VALUES (1, 'b1', 'SPINE')")
        // One link per shelf-book pair: the unique index refuses a duplicate, and INSERT OR IGNORE
        // leaves the user's existing mode untouched instead of resetting it.
        assertThrows(SQLException::class.java) {
            exec("INSERT INTO shelf_books (shelfId, bookId, displayMode) VALUES (1, 'b1', 'COVER')")
        }
        exec("INSERT OR IGNORE INTO shelf_books (shelfId, bookId, displayMode) VALUES (1, 'b1', 'COVER')")
        assertEquals(
            listOf(listOf("1", "b1", "SPINE")),
            rows("shelf_books", listOf("shelfId", "bookId", "displayMode")),
        )

        // Even if a dangling link exists (e.g. a database restored by an older/broken path), the
        // shelf-books join (ShelfDao.observeBooksForShelf) is an INNER JOIN on `books`, so the
        // orphan link cannot surface as a phantom book.
        exec("PRAGMA foreign_keys = OFF")
        exec("INSERT INTO shelf_books (shelfId, bookId, displayMode) VALUES (1, 'ghost', 'COVER')")
        assertEquals(2L, scalar("SELECT COUNT(*) FROM shelf_books"))
        val visible = mutableListOf<String>()
        connection.createStatement().use { st ->
            st.executeQuery(
                "SELECT books.id FROM shelf_books INNER JOIN books ON books.id = shelf_books.bookId " +
                    "WHERE shelf_books.shelfId = 1 ORDER BY shelf_books.id ASC",
            ).use { rs ->
                while (rs.next()) visible += rs.getString(1)
            }
        }
        assertEquals(listOf("b1"), visible)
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

    /** The tables of v7's export, so a probe works on the shape the user really has. */
    private fun createVersion7Tables() {
        exec(exportedCreateSql(version = 7, table = "books"))
        exec(exportedCreateSql(version = 7, table = "bookmarks"))
        exec(exportedCreateSql(version = 7, table = "annotations"))
    }

    private fun expectedMigrationStatements(): List<String> = listOf(
        exportedCreateSql(version = 8, table = "shelves"),
        exportedCreateSql(version = 8, table = "shelf_books"),
        exportedIndexCreateSql(
            version = 8,
            table = "shelf_books",
            indexName = "index_shelf_books_shelfId_bookId",
        ),
        exportedIndexCreateSql(
            version = 8,
            table = "shelf_books",
            indexName = "index_shelf_books_bookId",
        ),
    )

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

    private data class IndexInfo(val name: String, val unique: Boolean)

    private data class ForeignKeyInfo(val from: String, val table: String, val onDelete: String)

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

    private fun indexList(table: String): List<IndexInfo> =
        connection.createStatement().use { st ->
            st.executeQuery("PRAGMA index_list(`$table`)").use { rs ->
                val out = mutableListOf<IndexInfo>()
                while (rs.next()) {
                    out += IndexInfo(name = rs.getString("name"), unique = rs.getInt("unique") == 1)
                }
                out
            }
        }

    private fun foreignKeys(table: String): List<ForeignKeyInfo> =
        connection.createStatement().use { st ->
            st.executeQuery("PRAGMA foreign_key_list(`$table`)").use { rs ->
                val out = mutableListOf<ForeignKeyInfo>()
                while (rs.next()) {
                    out += ForeignKeyInfo(
                        from = rs.getString("from"),
                        table = rs.getString("table"),
                        onDelete = rs.getString("on_delete"),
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

    private fun exportedIndexCreateSql(version: Int, table: String, indexName: String): String {
        val text = exportedSchema(version)
        val blockStart = text.indexOf("\"tableName\": \"$table\"")
        assertTrue("table $table not found in schema v$version", blockStart >= 0)
        val nextTable = text.indexOf("\"tableName\": \"", startIndex = blockStart + 1)
        val block = if (nextTable < 0) text.substring(blockStart) else text.substring(blockStart, nextTable)

        val indexStart = block.indexOf("\"name\": \"$indexName\"")
        assertTrue("index $indexName not found on $table in schema v$version", indexStart >= 0)
        val statementKey = "\"createSql\": \""
        val statementStart = block.indexOf(statementKey, startIndex = indexStart)
        assertTrue("createSql of $indexName not found in schema v$version", statementStart > indexStart)
        val sqlStart = statementStart + statementKey.length
        val sqlEnd = block.indexOf('"', startIndex = sqlStart)
        assertTrue("unterminated createSql of $indexName in schema v$version", sqlEnd > sqlStart)
        return block.substring(sqlStart, sqlEnd).replace("\${TABLE_NAME}", table)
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
