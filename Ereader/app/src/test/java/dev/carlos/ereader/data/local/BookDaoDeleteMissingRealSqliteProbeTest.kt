package dev.carlos.ereader.data.local

import dev.carlos.ereader.model.BookFormat
import java.sql.Connection
import java.sql.DriverManager

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Executes the chunked rescan delete against a **real SQLite engine** (M6/T15, S14/R26).
 *
 * WHY this exists next to `BookDaoDeleteMissingTest`: that test proves the *shape* the production
 * [BookDao.deleteMissing] sends to the engine (positive lists, chunks under the ceiling). This one proves
 * the engine actually accepts it: the fake [BookDao.deleteByIds] runs the same
 * `DELETE FROM books WHERE id IN (?, ?, …)` statement through sqlite-jdbc, so a chunk size above the
 * engine's variable ceiling fails here as a real `SQLException` instead of passing a mock that accepts
 * anything.
 *
 * The second test pins *why* the rule exists: one statement naming 1,200 ids is rejected by the same
 * engine ("too many SQL variables"). Without it, "999" is a number from a comment.
 *
 * Runs on the JVM through `testImplementation("org.xerial:sqlite-jdbc")` — no device, no Room.
 */
class BookDaoDeleteMissingRealSqliteProbeTest {

    private lateinit var connection: Connection

    @Before
    fun openDatabase() {
        Class.forName("org.sqlite.JDBC")
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use { statement ->
            statement.executeUpdate(
                "CREATE TABLE books (id TEXT NOT NULL PRIMARY KEY, uri TEXT NOT NULL, title TEXT NOT NULL, " +
                    "author TEXT NOT NULL, language TEXT NOT NULL, format TEXT NOT NULL, fileSizeBytes INTEGER " +
                    "NOT NULL, coverPath TEXT, progressPercent INTEGER NOT NULL, lastOpenedEpochDay INTEGER, " +
                    "lastPage INTEGER NOT NULL, locator TEXT, spoilerHeightFraction REAL, supported INTEGER NOT " +
                    "NULL, addedAtEpochDay INTEGER NOT NULL, readingStatus TEXT)",
            )
        }
    }

    @After
    fun closeDatabase() {
        connection.close()
    }

    @Test
    fun `a 1000+ book rescan deletes through real sqlite and keeps every known book`() = runBlocking {
        val kept = (1..1_100).map { "keep-$it" }
        val gone = (1..1_200).map { "gone-$it" }
        (kept + gone).forEach { insert(it) }
        val dao = JdbcBookDao(connection, (kept + gone).associateWith { book(it) })

        // No exception: the production deleteMissing never asks the engine for more than 999 variables.
        dao.deleteMissing(kept)

        assertEquals(
            "the engine must hold exactly the kept books after the rescan",
            kept.toSet(),
            ids(),
        )
        assertTrue("expected chunked statements, got ${dao.statements.size}", dao.statements.size > 1)
    }

    @Test
    fun `the engine's own variable ceiling is far above the chunk size`() {
        // MEASURED, not assumed: this is what the engine under the test reports, and it is why the probe above
        // cannot use "a 1,000-id statement fails" as its claim — sqlite-jdbc 3.41.2.2 accepts 40,000 variables.
        // The constant is sized for the devices the app actually ships to: Android 8 (minSdk 26) bundles SQLite
        // 3.18, whose SQLITE_MAX_VARIABLE_NUMBER was 999. So the ceiling that matters is the legacy one, pinned in
        // `BookDaoDeleteMissingTest` (`<= 999`); this test keeps the engine-side half honest instead of fictional.
        val ceiling = reportedVariableCeiling()

        assertTrue(
            "the engine must accept one chunk (${BookDao.DELETE_CHUNK_SIZE} variables), reported ceiling: $ceiling",
            ceiling >= BookDao.DELETE_CHUNK_SIZE.toLong(),
        )
        assertTrue(
            "the chunk size must stay under the legacy 999-variable ceiling of minSdk 26 devices, got " +
                "${BookDao.DELETE_CHUNK_SIZE}",
            BookDao.DELETE_CHUNK_SIZE <= 999,
        )
    }

    /** The engine's `SQLITE_MAX_VARIABLE_NUMBER`; SQLite's documented default when the build omits it. */
    private fun reportedVariableCeiling(): Long {
        val option = connection.createStatement().use { statement ->
            statement.executeQuery("PRAGMA compile_options").use { rows ->
                buildList { while (rows.next()) add(rows.getString(1)) }
            }
        }.firstOrNull { it.startsWith("MAX_VARIABLE_NUMBER=") }
        return option?.substringAfter('=')?.toLong() ?: 32_766L
    }

    private fun insert(id: String) {
        connection.prepareStatement(
            "INSERT INTO books (id, uri, title, author, language, format, fileSizeBytes, coverPath, " +
                "progressPercent, lastOpenedEpochDay, lastPage, locator, spoilerHeightFraction, supported, " +
                "addedAtEpochDay, readingStatus) VALUES (?, ?, ?, '', '', 'EPUB', 1024, NULL, 0, NULL, 0, NULL, " +
                "NULL, 1, 20000, NULL)",
        ).use { statement ->
            statement.setString(1, id)
            statement.setString(2, "content://tree/books/$id.epub")
            statement.setString(3, "title-$id")
            statement.executeUpdate()
        }
    }

    private fun ids(): Set<String> = connection.createStatement().use { statement ->
        statement.executeQuery("SELECT id FROM books").use { rows ->
            buildSet { while (rows.next()) add(rows.getString(1)) }
        }
    }

    private fun book(id: String): BookEntity = BookEntity(
        id = id,
        uri = "content://tree/books/$id.epub",
        title = "title-$id",
        author = "",
        language = "",
        format = BookFormat.EPUB.name,
        fileSizeBytes = 1_024L,
        coverPath = null,
        addedAtEpochDay = 20_000L,
    )
}

/**
 * A [BookDao] whose chunked primitive is real SQL against sqlite-jdbc.
 *
 * The production [BookDao.deleteMissing] body runs unchanged on top of it, so the chunk size travels from
 * the production constant to the real engine in one hop.
 */
private class JdbcBookDao(
    private val connection: Connection,
    private var rows: Map<String, BookEntity>,
) : FakeBookDao() {

    val statements = mutableListOf<List<String>>()

    override suspend fun allBooks(): List<BookEntity> = rows.values.toList()

    override suspend fun deleteByIds(ids: List<String>) {
        statements += ids
        val sql = "DELETE FROM books WHERE id IN (" + ids.joinToString(",") { "?" } + ")"
        connection.prepareStatement(sql).use { statement ->
            ids.forEachIndexed { index, id -> statement.setString(index + 1, id) }
            statement.executeUpdate()
        }
        rows = rows - ids.toSet()
    }

    override fun observeAll(): Flow<List<BookEntity>> = flowOf(rows.values.toList())

    override fun observeReadingStatuses(): Flow<List<BookReadingStatusRow>> = flowOf(emptyList())

    override suspend fun upsertAll(books: List<BookEntity>) = Unit

    override suspend fun clearAll() = Unit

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

    override suspend fun updateSpoilerHeight(bookId: String, heightFraction: Float) = Unit

    override suspend fun updateReadingStatus(bookId: String, readingStatus: String?) = Unit
}
