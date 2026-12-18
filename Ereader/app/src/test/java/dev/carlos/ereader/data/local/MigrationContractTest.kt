package dev.carlos.ereader.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/**
 * Tripwires for the Room migration contract (risk item 1: data migration).
 *
 * The migrations are also exercised on a real device (the emulator keeps its existing database
 * across installs). These tests fail fast in CI when someone bumps the schema without a migration,
 * changes a migration's SQL to something destructive, or lets an exported schema drift from the
 * entity.
 *
 * The SQL assertions are exact on purpose. A migration is the one code path that can destroy data
 * the user already has, and "ADD COLUMN" is only safe because it copies nothing: every row keeps
 * every value it had. Asserting the full statement list (rather than looking for a substring) is
 * what makes any second statement — a table rebuild, a DROP, a DELETE — fail this test instead of
 * shipping.
 */
class MigrationContractTest {

    private companion object {
        /**
         * One column entry of an exported schema: `columnName`, then `affinity`, then an optional
         * `notNull`.
         *
         * The export pretty-prints one key per line, so the pattern has to tolerate whitespace between
         * the keys. It deliberately does not match the `createSql` string, which carries no JSON keys.
         */
        val COLUMN_PATTERN = Regex(
            "\"columnName\": \"([^\"]+)\",\\s*\"affinity\": \"([A-Z]+)\"(?:,\\s*\"notNull\": (true|false))?",
        )
    }

    @Test
    fun `migration covers exactly version 1 to 2`() {
        assertEquals(1, MIGRATION_1_2.startVersion)
        assertEquals(2, MIGRATION_1_2.endVersion)
    }

    @Test
    fun `migration only adds the lastPage column`() {
        assertEquals(
            listOf("ALTER TABLE books ADD COLUMN lastPage INTEGER NOT NULL DEFAULT 0"),
            recordedSql { MIGRATION_1_2.migrate(it) },
        )
    }

    @Test
    fun `migration covers exactly version 2 to 3`() {
        assertEquals(2, MIGRATION_2_3.startVersion)
        assertEquals(3, MIGRATION_2_3.endVersion)
    }

    @Test
    fun `migration only adds the locator column`() {
        // Nullable and without DEFAULT (M4/T3): "no stored position" is a real state, and the
        // reader must be able to tell it apart from "position 0" (see EpubLocatorJson). A nullable
        // ADD COLUMN also leaves every existing row's value untouched — SQLite fills it with NULL.
        assertEquals(
            listOf("ALTER TABLE books ADD COLUMN locator TEXT"),
            recordedSql { MIGRATION_2_3.migrate(it) },
        )
    }

    @Test
    fun `migration covers exactly version 3 to 4`() {
        assertEquals(3, MIGRATION_3_4.startVersion)
        assertEquals(4, MIGRATION_3_4.endVersion)
    }

    @Test
    fun `migration creates only the bookmarks table`() {
        // M4/T6, S6: bookmarks are a *new* table, so the migration is one additive CREATE TABLE. The
        // exact statement is compared against the exported v4 schema in the test below, which is what
        // makes this tripwire catch a real bug: Room validates the table shape after migrating, so a
        // column that disagrees with the entity turns into a crash on the user's device on the next
        // app start — not here.
        assertEquals(
            listOf(exportedCreateSql(version = 4, table = "bookmarks")),
            recordedSql { MIGRATION_3_4.migrate(it) },
        )
    }

    @Test
    fun `exported schema v4 carries the bookmarks table`() {
        val text = exportedSchema(version = 4)

        // The export is what the *next* migration is reviewed against, so v4 has to be in git with
        // both tables and every column the entity declares.
        assertTrue(
            "bookmarks table not found in export",
            text.contains("\"tableName\": \"bookmarks\""),
        )
        listOf("id", "bookId", "locator", "label", "createdAtEpochDay").forEach { column ->
            assertTrue(
                "column $column missing from the bookmarks export",
                text.contains("\"columnName\": \"$column\""),
            )
        }
        // The books table must survive a version bump untouched: bookmarks are a sibling table, not a
        // reason to rebuild the library.
        assertTrue("books table lost from export", text.contains("\"tableName\": \"books\""))
        assertTrue("locator column lost from export", text.contains("\"columnName\": \"locator\""))
    }

    @Test
    fun `migration covers exactly version 4 to 5`() {
        assertEquals(4, MIGRATION_4_5.startVersion)
        assertEquals(5, MIGRATION_4_5.endVersion)
    }

    @Test
    fun `migration only adds the spoilerHeightFraction column`() {
        // M5/T3, S3: the anti-spoiler height is per book, so it is a column on the book row. Nullable
        // and without DEFAULT (same reasoning as `locator` above): "never adjusted" is a real state
        // distinct from "set to 0", and a nullable ADD COLUMN leaves every existing row untouched.
        assertEquals(
            listOf("ALTER TABLE books ADD COLUMN spoilerHeightFraction REAL"),
            recordedSql { MIGRATION_4_5.migrate(it) },
        )
    }

    @Test
    fun `exported schema v5 carries the spoilerHeightFraction column`() {
        val text = exportedSchema(version = 5)

        assertTrue("books table lost from export", text.contains("\"tableName\": \"books\""))
        assertTrue(
            "spoilerHeightFraction column missing from the v5 export",
            text.contains("\"columnName\": \"spoilerHeightFraction\""),
        )
    }

    @Test
    fun `migration covers exactly version 5 to 6`() {
        assertEquals(5, MIGRATION_5_6.startVersion)
        assertEquals(6, MIGRATION_5_6.endVersion)
    }

    @Test
    fun `migration only adds the readingStatus column`() {
        // M6/T9, S9: the reading-status override is per book, so it is one nullable column on the book
        // row. Nullable and without DEFAULT (same reasoning as `locator` and `spoilerHeightFraction`):
        // NULL is "no override, derive the status", which is a real state distinct from any chosen
        // status, and a nullable ADD COLUMN leaves every existing row's values untouched.
        assertEquals(
            listOf("ALTER TABLE books ADD COLUMN readingStatus TEXT"),
            recordedSql { MIGRATION_5_6.migrate(it) },
        )
    }

    @Test
    fun `migration 5 to 6 cannot rewrite the rows it keeps`() {
        // The "every row and every reading-state field survives" proof, as far as a statement list can
        // carry it: an ADD COLUMN is the only form of ALTER that copies no rows (SQLite appends NULL to
        // the existing records), so a single additive statement is what makes the v5 data structurally
        // unlosable. Any UPDATE, DELETE, INSERT or table rebuild would mean the migration touches rows
        // it was never asked to touch, and this test refuses that even if the exact-SQL test above were
        // ever relaxed to a prefix match.
        val statements = recordedSql { MIGRATION_5_6.migrate(it) }

        assertEquals("a second statement is how a migration starts destroying data", 1, statements.size)
        val statement = statements.single()
        assertEquals("ALTER TABLE books ADD COLUMN readingStatus TEXT", statement)
        listOf("DELETE", "UPDATE", "INSERT", "REPLACE", "DROP", "RENAME", "CREATE", "PRAGMA")
            .forEach { forbidden ->
                assertTrue(
                    "statement '$statement' can touch existing rows ($forbidden)",
                    !statement.contains(forbidden, ignoreCase = true),
                )
            }
    }

    @Test
    fun `exported schema v6 keeps every version 5 book column untouched`() {
        // The second half of the preservation proof, on the shape instead of the statements: the table
        // v6 produces is the v5 table plus one nullable TEXT column at the end. Nothing is dropped and
        // nothing is retyped — so progressPercent, lastOpenedEpochDay, lastPage, locator and
        // spoilerHeightFraction keep both their names and their affinities, and a NULL readingStatus is
        // the only value an existing row can gain.
        val v5Columns = tableColumns(version = 5, table = "books")
        val v6Columns = tableColumns(version = 6, table = "books")

        assertEquals(
            "the books table must be v5 plus one column, in the same order",
            v5Columns,
            v6Columns.dropLast(1),
        )
        assertEquals(ExportedColumn(name = "readingStatus", affinity = "TEXT", notNull = false), v6Columns.last())
        // Named explicitly because these are the reading state a failed migration would cost the user.
        listOf("progressPercent", "lastOpenedEpochDay", "lastPage", "locator", "spoilerHeightFraction")
            .forEach { column ->
                assertTrue(
                    "reading-state column $column lost in the v6 export",
                    v6Columns.any { it.name == column },
                )
            }
    }

    @Test
    fun `exported schema v6 leaves the bookmarks table unchanged`() {
        // T9 touches `books` only: bookmarks live in a sibling table (M4/T6) and a reading-status column
        // is no reason to rebuild them.
        assertEquals(
            exportedCreateSql(version = 5, table = "bookmarks"),
            exportedCreateSql(version = 6, table = "bookmarks"),
        )
    }

    @Test
    fun `migration covers exactly version 6 to 7`() {
        assertEquals(6, MIGRATION_6_7.startVersion)
        assertEquals(7, MIGRATION_6_7.endVersion)
    }

    @Test
    fun `migration creates only the annotations table`() {
        // M6/T10, S10/R19: annotations are a *new* table, so the migration is one additive CREATE TABLE
        // and the comparison is against the exported v7 schema — the same tripwire bookmarks have (v3 ->
        // v4). Room validates the table against the entity right after migrating, so a column that
        // disagrees with the export turns into a crash on the user's device, not into a red test here.
        assertEquals(
            listOf(exportedCreateSql(version = 7, table = "annotations")),
            recordedSql { MIGRATION_6_7.migrate(it) },
        )
    }

    @Test
    fun `migration 6 to 7 cannot rewrite the rows it keeps`() {
        // The preservation proof for a new table: creating one reads no row, copies no row and rewrites
        // no row, so a library that is already on the device survives byte for byte. Any UPDATE, DELETE,
        // INSERT, ALTER, DROP or rebuild of the two existing tables would mean the migration touches data
        // it was never asked to touch, and this test refuses that even if the exact-SQL test above were
        // ever relaxed to a prefix match.
        val statements = recordedSql { MIGRATION_6_7.migrate(it) }

        assertEquals("a second statement is how a migration starts destroying data", 1, statements.size)
        val statement = statements.single()
        assertTrue(
            "the migration must only create the annotations table, was: $statement",
            statement.startsWith("CREATE TABLE IF NOT EXISTS `annotations`"),
        )
        listOf("DELETE", "UPDATE", "INSERT", "REPLACE", "DROP", "RENAME", "ALTER", "PRAGMA")
            .forEach { forbidden ->
                assertTrue(
                    "statement '$statement' can touch existing rows ($forbidden)",
                    !statement.contains(forbidden, ignoreCase = true),
                )
            }
    }

    @Test
    fun `exported schema v7 carries the annotations table`() {
        // The parent design pinned at M6/L22, in the order the columns are declared: an autoincrement
        // row id, the book it belongs to, the Readium Locator JSON (the bookmarks convention), the text
        // the user selected, an OPTIONAL note (NULL = pure highlight, which is why it is the only
        // nullable column) and the day it was made.
        assertEquals(
            listOf(
                ExportedColumn(name = "id", affinity = "INTEGER", notNull = true),
                ExportedColumn(name = "bookId", affinity = "TEXT", notNull = true),
                ExportedColumn(name = "locator", affinity = "TEXT", notNull = true),
                ExportedColumn(name = "selectedText", affinity = "TEXT", notNull = true),
                ExportedColumn(name = "note", affinity = "TEXT", notNull = false),
                ExportedColumn(name = "createdAtEpochDay", affinity = "INTEGER", notNull = true),
            ),
            tableColumns(version = 7, table = "annotations"),
        )
        // AUTOINCREMENT is not visible in `fields`, so it is asserted on the statement Room exported:
        // a plain INTEGER PRIMARY KEY would reuse the ids of deleted rows, and the sheet addresses rows
        // by id (delete / edit a note), so a reused id could edit the wrong annotation.
        assertTrue(
            "the annotations id must be an AUTOINCREMENT primary key",
            exportedCreateSql(version = 7, table = "annotations")
                .contains("`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL"),
        )
    }

    @Test
    fun `exported schema v7 leaves the books and bookmarks tables untouched`() {
        // Adding a sibling table is no reason to rebuild either existing one: every book column and the
        // whole bookmarks statement must be byte-identical between v6 and v7.
        assertEquals(
            tableColumns(version = 6, table = "books"),
            tableColumns(version = 7, table = "books"),
        )
        assertEquals(
            exportedCreateSql(version = 6, table = "bookmarks"),
            exportedCreateSql(version = 7, table = "bookmarks"),
        )
    }

    @Test
    fun `migration covers exactly version 7 to 8`() {
        assertEquals(7, MIGRATION_7_8.startVersion)
        assertEquals(8, MIGRATION_7_8.endVersion)
    }

    @Test
    fun `migration creates only the shelves and shelf_books tables and their indices`() {
        // M9/T1, S3/S6/S8: both are *new* tables and their indices, so the migration is additive and
        // the statement list is compared against the exported v8 schema — the same tripwire bookmarks
        // (v3 -> v4) and annotations (v6 -> v7) have. Room validates tables and indices right after
        // migrating, so any disagreement here turns into a crash on the user's next app start.
        assertEquals(
            listOf(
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
            ),
            recordedSql { MIGRATION_7_8.migrate(it) },
        )
    }

    @Test
    fun `migration 7 to 8 cannot rewrite the rows it keeps`() {
        // The preservation proof for two new tables: creating them reads no row, copies no row and
        // rewrites no row, so the library, bookmarks and annotations already on the device survive
        // byte for byte. Any UPDATE, DELETE, INSERT, REPLACE, DROP, ALTER or PRAGMA would mean the
        // migration touches data it was never asked to touch.
        val statements = recordedSql { MIGRATION_7_8.migrate(it) }

        assertTrue("the migration must create the new tables and indices", statements.isNotEmpty())
        statements.forEach { statement ->
            assertTrue(
                "the migration must only create tables/indices, was: $statement",
                statement.startsWith("CREATE TABLE IF NOT EXISTS `") ||
                    statement.startsWith("CREATE UNIQUE INDEX IF NOT EXISTS `") ||
                    statement.startsWith("CREATE INDEX IF NOT EXISTS `"),
            )
            // The foreign-key clause carries `ON UPDATE NO ACTION` and `ON DELETE CASCADE`; those are
            // referential-action declarations, not row-mutating statements, so strip them before
            // checking for the row-mutating keywords.
            val touchingRows = statement
                .replace("ON UPDATE NO ACTION", "", ignoreCase = true)
                .replace("ON DELETE CASCADE", "", ignoreCase = true)
            listOf("DELETE", "UPDATE", "INSERT", "REPLACE", "DROP", "ALTER", "PRAGMA")
                .forEach { forbidden ->
                    assertTrue(
                        "statement '$statement' can touch existing rows ($forbidden)",
                        !touchingRows.contains(forbidden, ignoreCase = true),
                    )
                }
        }
    }

    @Test
    fun `exported schema v8 carries the shelves table`() {
        // A user-created shelf (S2/S3): stable autoincrement id, user-given name (duplicates allowed,
        // so no unique constraint), the stable palette key string and the creation day for ordering.
        assertEquals(
            listOf(
                ExportedColumn(name = "id", affinity = "INTEGER", notNull = true),
                ExportedColumn(name = "name", affinity = "TEXT", notNull = true),
                ExportedColumn(name = "paletteKey", affinity = "TEXT", notNull = true),
                ExportedColumn(name = "createdAtEpochDay", affinity = "INTEGER", notNull = true),
            ),
            tableColumns(version = 8, table = "shelves"),
        )
        assertTrue(
            "the shelves id must be an AUTOINCREMENT primary key",
            exportedCreateSql(version = 8, table = "shelves")
                .contains("`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL"),
        )
    }

    @Test
    fun `exported schema v8 carries the shelf_books table`() {
        // The N:M link (S3) with its own per-link display mode (S6): stable autoincrement link id,
        // the shelf and book it joins, and the stored `SPINE`/`COVER` name in plain TEXT so an enum
        // refactor cannot corrupt it.
        assertEquals(
            listOf(
                ExportedColumn(name = "id", affinity = "INTEGER", notNull = true),
                ExportedColumn(name = "shelfId", affinity = "INTEGER", notNull = true),
                ExportedColumn(name = "bookId", affinity = "TEXT", notNull = true),
                ExportedColumn(name = "displayMode", affinity = "TEXT", notNull = true),
            ),
            tableColumns(version = 8, table = "shelf_books"),
        )
        assertTrue(
            "the shelf_books id must be an AUTOINCREMENT primary key",
            exportedCreateSql(version = 8, table = "shelf_books")
                .contains("`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL"),
        )
        val text = exportedSchema(version = 8)
        assertTrue(
            "the unique shelf/book link index must be exported",
            text.contains("\"name\": \"index_shelf_books_shelfId_bookId\""),
        )
        assertTrue(
            "the bookId index must be exported",
            text.contains("\"name\": \"index_shelf_books_bookId\""),
        )
        // S3: the links are owned by their shelf and by their book; room's FK actions are pinned in
        // the real-SQLite probe, and their presence here proves the migration's CREATE TABLE carries
        // them from the entity.
        assertTrue(
            "shelf_books must declare foreign keys",
            text.contains("\"foreignKeys\""),
        )
    }

    @Test
    fun `exported schema v8 leaves the books, bookmarks and annotations tables untouched`() {
        // Adding sibling tables is no reason to rebuild any existing one: every book column and the
        // whole createSql of bookmarks and annotations must be byte-identical between v7 and v8.
        assertEquals(
            tableColumns(version = 7, table = "books"),
            tableColumns(version = 8, table = "books"),
        )
        assertEquals(
            exportedCreateSql(version = 7, table = "bookmarks"),
            exportedCreateSql(version = 8, table = "bookmarks"),
        )
        assertEquals(
            exportedCreateSql(version = 7, table = "annotations"),
            exportedCreateSql(version = 8, table = "annotations"),
        )
    }

    @Test
    fun `historical exports never gain the shelves tables`() {
        // Versions 1-7 shipped without shelves. If one of those files ever contains the tables, the
        // exports were regenerated rather than extended — and the migration written against them
        // describes a database no user has.
        (1..7).forEach { version ->
            val text = exportedSchema(version)
            assertFalse(
                "schema v$version was rewritten with shelves",
                text.contains("shelves") || text.contains("shelf_books"),
            )
        }
    }

    @Test
    fun `historical exports never gain the annotations table`() {
        // Versions 1-6 shipped without annotations. If one of those files ever contains the table, the
        // exports were regenerated rather than extended — and the migration written against them
        // describes a database no user has.
        (1..6).forEach { version ->
            val text = exportedSchema(version)
            assertFalse(
                "schema v$version was rewritten with the annotations table",
                text.contains("annotations"),
            )
        }
    }

    @Test
    fun `historical exports never gain the readingStatus column`() {
        // Versions 1-5 shipped without a reading status. If one of those files ever contains the
        // column, the exports were regenerated rather than extended — and the migration written against
        // them describes a database no user has.
        (1..5).forEach { version ->
            val text = exportedSchema(version)
            assertFalse(
                "schema v$version was rewritten with the readingStatus column",
                text.contains("readingStatus"),
            )
        }
    }

    @Test
    fun `historical exports never gain the spoilerHeightFraction column`() {
        // Versions 1-4 shipped without the anti-spoiler height. If one of those files ever contains
        // the column, the exports were regenerated rather than extended — and the migrations written
        // against them describe a database that no user has.
        (1..4).forEach { version ->
            val text = exportedSchema(version)
            assertTrue(
                "schema v$version was rewritten with the spoilerHeightFraction column",
                !text.contains("spoilerHeightFraction"),
            )
        }
    }

    @Test
    fun `historical exports never gain the bookmarks table`() {
        // Versions 1-3 shipped without bookmarks. If one of those files ever contains the new table,
        // the exports have been regenerated rather than extended — and every migration written
        // against them describes a database that no user has.
        (1..3).forEach { version ->
            val text = exportedSchema(version)
            assertTrue(
                "schema v$version was rewritten with the bookmarks table",
                !text.contains("bookmarks"),
            )
        }
    }

    @Test
    fun `exported schema v2 matches the entity`() {
        val text = exportedSchema(version = 2)

        assertTrue("lastPage column not found in export", text.contains("\"lastPage\""))
    }

    @Test
    fun `exported schema v3 carries the locator column`() {
        val text = exportedSchema(version = 3)

        // The export is what a future migration is reviewed against, so the v3 shape has to be in
        // git: a missing or stale export makes the *next* migration (v3 -> v4) unsafe to write.
        assertTrue("locator column not found in export", text.contains("\"columnName\": \"locator\""))
        assertTrue("lastPage column lost from export", text.contains("\"lastPage\""))
    }

    /**
     * Runs [migrate] against a [SupportSQLiteDatabase] that only records the SQL it is given.
     *
     * Why a dynamic Proxy instead of a real database: the contract under test is the statement list,
     * not SQLite's behaviour, and a real database would need an instrumented test the project does
     * not have. The [androidx.sqlite.db.SupportSQLiteDatabase] interface has ~40 members and only
     * `execSQL` matters here.
     */
    private fun recordedSql(migrate: (SupportSQLiteDatabase) -> Unit): List<String> {
        val statements = mutableListOf<String>()
        val recordingDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            if (method.name == "execSQL") {
                statements += args!![0] as String
            }
            null
        } as SupportSQLiteDatabase

        migrate(recordingDb)
        return statements
    }

    /**
     * The `CREATE TABLE` of [table] as Room exported it for [version], with Room's `${TABLE_NAME}`
     * placeholder resolved.
     *
     * WHY the migration is compared against the export instead of a hand-written copy of the
     * statement: two hand-written copies of one schema is exactly how a migration and an entity drift
     * apart. Comparing them makes any change to the entity fail this test until the migration is
     * updated to match, which is the review the risk item asks for.
     */
    private fun exportedCreateSql(version: Int, table: String): String {
        val text = exportedSchema(version)
        // Each entity in the export is a block that starts with its `tableName`, and its `createSql`
        // uses Room's `${TABLE_NAME}` placeholder instead of the name. Anchoring on the block is what
        // keeps this from silently reading the *other* table's statement.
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

    /** One column of a table, as an exported schema describes it. */
    private data class ExportedColumn(val name: String, val affinity: String, val notNull: Boolean)

    /**
     * The columns of [table] in the [version] export, in the order the export lists them.
     *
     * Parsed instead of hand-copied for the same reason [exportedCreateSql] compares against the export:
     * a hand-written copy of the schema is what lets an entity and a migration drift apart. The block is
     * anchored on the table's own `tableName` so another table's fields can never be read as its columns.
     */
    private fun tableColumns(version: Int, table: String): List<ExportedColumn> {
        val text = exportedSchema(version)
        val blockStart = text.indexOf("\"tableName\": \"$table\"")
        assertTrue("table $table not found in schema v$version", blockStart >= 0)
        val nextTable = text.indexOf("\"tableName\": \"", startIndex = blockStart + 1)
        val block = if (nextTable < 0) text.substring(blockStart) else text.substring(blockStart, nextTable)

        val columns = COLUMN_PATTERN.findAll(block).map { match ->
            ExportedColumn(
                name = match.groupValues[1],
                affinity = match.groupValues[2],
                // Room omits `notNull` for nullable columns, so "absent" is the nullable case.
                notNull = match.groupValues[3] == "true",
            )
        }.toList()
        assertTrue("no columns parsed from the $table table of schema v$version", columns.isNotEmpty())
        return columns
    }

    /**
     * The `CREATE [UNIQUE] INDEX` of [indexName] on [table] as Room exported it for [version],
     * with Room's `${TABLE_NAME}` placeholder resolved.
     *
     * Anchored on the table's block and then on the index's own name, the same way
     * [exportedCreateSql] anchors on the table name, so another table's index can never be read.
     */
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

    /** Reads an exported schema and asserts it belongs to the version the test is about. */
    private fun exportedSchema(version: Int): String {
        val schemaFile =
            File("schemas/dev.carlos.ereader.data.local.EreaderDatabase/$version.json")
        assertTrue("schema export missing: $schemaFile", schemaFile.exists())

        val text = schemaFile.readText()
        assertTrue(
            "version $version not found in export",
            text.contains("\"version\": $version") || text.contains("\"version\":$version"),
        )
        return text
    }
}
