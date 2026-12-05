package dev.carlos.ereader.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/**
 * Tripwires for the v1→v2 migration contract (risk item 1: data migration).
 *
 * The migration is also exercised on a real device in T5 (the emulator keeps its
 * v1 database across the install). These tests fail fast in CI when someone bumps
 * the schema without a migration, changes the migration SQL to something destructive,
 * or lets the exported schema drift from the entity.
 */
class MigrationContractTest {

    @Test
    fun `migration covers exactly version 1 to 2`() {
        assertEquals(1, MIGRATION_1_2.startVersion)
        assertEquals(2, MIGRATION_1_2.endVersion)
    }

    @Test
    fun `migration only adds the lastPage column`() {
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

        MIGRATION_1_2.migrate(recordingDb)

        assertEquals(
            listOf("ALTER TABLE books ADD COLUMN lastPage INTEGER NOT NULL DEFAULT 0"),
            statements,
        )
    }

    @Test
    fun `exported schema v2 matches the entity`() {
        val schemaFile = File("schemas/dev.carlos.ereader.data.local.EreaderDatabase/2.json")
        assertTrue("schema export missing: $schemaFile", schemaFile.exists())

        val text = schemaFile.readText()
        assertTrue("version 2 not found in export", text.contains("\"version\": 2") || text.contains("\"version\":2"))
        assertTrue("lastPage column not found in export", text.contains("\"lastPage\""))
    }
}
