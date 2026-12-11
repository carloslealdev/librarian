package dev.carlos.ereader.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.carlos.ereader.data.BookRepository
import java.io.File
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Verifier's independent probes for T10a (S10, L22 parent schema), derived from the request:
 *  - a dense, hostile-content v6 library survives MIGRATION_6_7 byte for byte;
 *  - the executed SQL is byte-identical to the committed KSP 7.json createSql;
 *  - the created table is EXACTLY the L22 pinned schema (names, types, notnull, single pk, no DEFAULT)
 *    and carries NO foreign key even with PRAGMA foreign_keys = ON;
 *  - ids never repeat across delete/insert cycles; selectedText is mandatory; note accepts NULL;
 *  - the repository normalizes a whitespace-only note on EDIT too (the shipped suite feeds "" there).
 */
class T10aVerifierIndependentProbeTest {

    private lateinit var connection: Connection

    @Before
    fun open() {
        Class.forName("org.sqlite.JDBC")
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
    }

    @After
    fun close() = connection.close()

    private fun exec(sql: String) = connection.createStatement().use { it.execute(sql) }

    private fun scalar(sql: String): Long = connection.createStatement().use { st ->
        st.executeQuery(sql).use { rs ->
            assertTrue("no row for $sql", rs.next())
            rs.getLong(1)
        }
    }

    private fun dump(table: String, columns: List<String>): List<List<String?>> =
        connection.createStatement().use { st ->
            st.executeQuery("SELECT ${columns.joinToString(", ")} FROM `$table` ORDER BY rowid").use { rs ->
                val out = mutableListOf<List<String?>>()
                while (rs.next()) out += columns.map { rs.getString(it) }
                out
            }
        }

    private fun columnNames(version: Int, table: String): List<String> {
        val text = File("schemas/dev.carlos.ereader.data.local.EreaderDatabase/$version.json").readText()
        val start = text.indexOf("\"tableName\": \"$table\"")
        assertTrue("table $table missing in v$version", start >= 0)
        val next = text.indexOf("\"tableName\": \"", startIndex = start + 1)
        val block = if (next < 0) text.substring(start) else text.substring(start, next)
        return Regex("\"columnName\": \"([^\"]+)\"").findAll(block).map { it.groupValues[1] }.toList()
    }

    private fun createSqlOf(version: Int, table: String): String {
        val text = File("schemas/dev.carlos.ereader.data.local.EreaderDatabase/$version.json").readText()
        val start = text.indexOf("\"tableName\": \"$table\"")
        val key = "\"createSql\": \""
        val at = text.indexOf(key, startIndex = start) + key.length
        val end = text.indexOf('"', startIndex = at)
        return text.substring(at, end).replace("\${TABLE_NAME}", table)
    }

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
                else -> throw UnsupportedOperationException(method.name)
            }
        } as SupportSQLiteDatabase
        migration.migrate(db)
        return statements
    }

    @Test
    fun `a dense v6 library survives the migration byte for byte and the sql equals the ksp export`() {
        exec(createSqlOf(6, "books"))
        exec(createSqlOf(6, "bookmarks"))

        // Hostile realistic content: quotes, backslashes, unicode, emoji, a long blob, NULLs.
        val longText = "x".repeat(5000)
        for (i in 1..40) {
            val status = if (i % 2 == 0) "'FINISHED'" else "NULL"
            exec(
                "INSERT INTO books (id, uri, title, author, language, format, fileSizeBytes, coverPath, " +
                    "progressPercent, lastOpenedEpochDay, lastPage, locator, spoilerHeightFraction, " +
                    "supported, addedAtEpochDay, readingStatus) VALUES " +
                    "('b$i', 'content://tree/dir/$i.epub', 'Titulo \"quoted\" #$i backslash ${92.toChar()} emoji book', " +
                    "'Autor $i', 'en', 'EPUB', $i, NULL, $i, ${20000 + i}, $i, " +
                    "'LOCATOR-$longText', 0.${i % 10}, 1, 20000, $status)",
            )
        }
        for (i in 1..25) {
            exec(
                "INSERT INTO bookmarks (id, bookId, locator, label, createdAtEpochDay) VALUES " +
                    "($i, 'b$i', 'LOC-$i', 'Capitulo $i guillemets', ${20500 + i})",
            )
        }
        val booksBefore = dump("books", columnNames(6, "books"))
        val bookmarksBefore = dump("bookmarks", columnNames(6, "bookmarks"))
        assertEquals(40, booksBefore.size)
        assertEquals(25, bookmarksBefore.size)

        val statements = runMigration(MIGRATION_6_7)

        assertEquals("exactly one statement", 1, statements.size)
        assertEquals(
            "the executed SQL must be byte-identical to the committed KSP 7.json createSql",
            createSqlOf(7, "annotations"),
            statements.single(),
        )
        assertEquals("every book must survive byte for byte", booksBefore, dump("books", columnNames(6, "books")))
        assertEquals(
            "every bookmark must survive byte for byte",
            bookmarksBefore,
            dump("bookmarks", columnNames(6, "bookmarks")),
        )
        assertEquals(0L, scalar("SELECT COUNT(*) FROM annotations"))
    }

    @Test
    fun `the created table is exactly the L22 pinned schema with no foreign key even with fk enforcement on`() {
        exec(createSqlOf(6, "books"))
        exec(createSqlOf(6, "bookmarks"))
        runMigration(MIGRATION_6_7)

        // L22: id INTEGER PK AUTOINCREMENT NOT NULL, bookId TEXT NOT NULL, locator TEXT NOT NULL,
        // selectedText TEXT NOT NULL, note TEXT NULL, createdAtEpochDay INTEGER NOT NULL; no FK.
        val info = mutableListOf<Triple<String, String, Boolean>>()
        val pk = mutableListOf<String>()
        val defaults = mutableListOf<String?>()
        connection.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(`annotations`)").use { rs ->
                while (rs.next()) {
                    info += Triple(rs.getString("name"), rs.getString("type"), rs.getInt("notnull") == 1)
                    if (rs.getInt("pk") > 0) pk += rs.getString("name")
                    defaults += rs.getString("dflt_value")
                }
            }
        }
        assertEquals(
            listOf(
                Triple("id", "INTEGER", true),
                Triple("bookId", "TEXT", true),
                Triple("locator", "TEXT", true),
                Triple("selectedText", "TEXT", true),
                Triple("note", "TEXT", false),
                Triple("createdAtEpochDay", "INTEGER", true),
            ),
            info,
        )
        assertEquals(listOf("id"), pk)
        assertEquals(listOf<String?>(null, null, null, null, null, null), defaults)

        val fks = mutableListOf<String>()
        connection.createStatement().use { st ->
            st.executeQuery("PRAGMA foreign_key_list(`annotations`)").use { rs ->
                while (rs.next()) fks += rs.getString("table") ?: "?"
            }
        }
        assertEquals("no foreign key (bookmarks precedent, L22)", emptyList<String>(), fks)

        // FK enforcement really is ON in this connection: a dangling bookId must still be storable.
        exec(
            "INSERT INTO annotations (bookId, locator, selectedText, note, createdAtEpochDay) " +
                "VALUES ('gone', 'L', 'text', NULL, 1)",
        )
        assertEquals(1L, scalar("SELECT COUNT(*) FROM annotations"))
        val thrown = runCatching {
            exec("INSERT INTO annotations (bookId, locator, note, createdAtEpochDay) VALUES ('b', 'L', 'n', 1)")
        }.exceptionOrNull()
        assertTrue("selectedText must be NOT NULL, got: $thrown", thrown is SQLException)
    }

    @Test
    fun `ids never repeat across delete insert cycles after the migration`() {
        exec(createSqlOf(6, "books"))
        exec(createSqlOf(6, "bookmarks"))
        runMigration(MIGRATION_6_7)

        val seen = mutableListOf<Long>()
        repeat(5) { cycle ->
            exec(
                "INSERT INTO annotations (bookId, locator, selectedText, note, createdAtEpochDay) " +
                    "VALUES ('b', 'L$cycle', 'text', NULL, 1)",
            )
            val id = scalar("SELECT id FROM annotations ORDER BY id DESC LIMIT 1")
            seen += id
            exec("DELETE FROM annotations WHERE id = $id")
        }
        assertEquals("ids must be strictly increasing after deletes", listOf(1L, 2L, 3L, 4L, 5L), seen)
    }

    @Test
    fun `the repository normalizes a whitespace only note to null on edit too`() = runBlocking {
        val dao = ProbeAnnotationDao()
        val repository = BookRepository(
            bookDao = ProbeNoBooks(),
            bookmarkDao = ProbeNoBookmarks(),
            annotationDao = dao,
            scanLibrary = { throw UnsupportedOperationException("this test never scans") },
            writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )

        repository.updateAnnotationNote(id = 3, note = "   ")

        val edit = withTimeout(5_000) { dao.edits.receive() }
        assertEquals(3L, edit.first)
        assertEquals("whitespace must normalize to null on edit, not only on save", null, edit.second)
    }
}

private class ProbeAnnotationDao : FakeAnnotationDao() {
    val edits = Channel<Pair<Long, String?>>(Channel.UNLIMITED)
    override fun observeForBook(bookId: String): Flow<List<AnnotationEntity>> = flowOf(emptyList())
    override suspend fun insert(annotation: AnnotationEntity): Long = 1L
    override suspend fun updateNote(id: Long, note: String?) {
        edits.send(id to note)
    }
    override suspend fun delete(id: Long) = Unit
    override suspend fun deleteForBook(bookId: String) = Unit
}

private class ProbeNoBooks : FakeBookDao() {
    override fun observeAll(): Flow<List<BookEntity>> = flowOf(emptyList())
    override suspend fun allBooks(): List<BookEntity> = emptyList()
    override suspend fun upsertAll(books: List<BookEntity>) = Unit
    override suspend fun updateReadingPosition(bookId: String, lastPage: Int, progressPercent: Int, lastOpenedEpochDay: Long) = Unit
    override suspend fun updateEpubPosition(bookId: String, locator: String, progressPercent: Int, lastOpenedEpochDay: Long) = Unit
    override suspend fun deleteMissing(keepIds: List<String>) = Unit
    override suspend fun clearAll() = Unit
    override suspend fun updateSpoilerHeight(bookId: String, heightFraction: Float) = Unit
    override suspend fun updateReadingStatus(bookId: String, readingStatus: String?) = Unit
    override fun observeReadingStatuses(): Flow<List<BookReadingStatusRow>> = flowOf(emptyList())
}

private class ProbeNoBookmarks : FakeBookmarkDao() {
    override fun observeForBook(bookId: String): Flow<List<BookmarkEntity>> = flowOf(emptyList())
    override suspend fun insert(bookmark: BookmarkEntity): Long = 1L
    override suspend fun delete(id: Long) = Unit
    override suspend fun deleteForBook(bookId: String) = Unit
}
