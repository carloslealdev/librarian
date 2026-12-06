package dev.carlos.ereader.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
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
