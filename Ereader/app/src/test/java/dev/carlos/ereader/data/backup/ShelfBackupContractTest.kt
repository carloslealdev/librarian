package dev.carlos.ereader.data.backup

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wiring tripwires for shelves in the backup/restore path (M9/T2, S7), in the house pattern of
 * `LibraryBackupContractTest`: the rules are JVM-tested (`BackupJsonTest`, `ReadingBackupServiceTest`), and
 * what no JVM test can see is the seam — which DAO holds the shelf wipe, that the production graph wires the
 * shelf half at all, and that the copy the user reads names what the file now carries.
 *
 * WHY from the source text: Compose/Android wiring needs a device, so the guarantee is pinned where it is
 * written. A restore that forgot `shelfDao` would leave every shelf wiped with nothing loaded — a loss no
 * unit test of the service can see, because the test passes its own fake.
 */
class ShelfBackupContractTest {

    private fun source(relativePath: String): String {
        val file = File("src/main/java/dev/carlos/ereader/$relativePath")
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText().replace("\r\n", "\n")
    }

    private fun mainSources(): Map<String, String> {
        val root = File("src/main/java/dev/carlos/ereader")
        assertTrue("main sources not found at ${root.absolutePath}", root.exists())
        return root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .associate { it.path.replace('\\', '/') to it.readText().replace("\r\n", "\n") }
    }

    @Test
    fun `the backup codec is version 2 and still accepts version 1`() {
        val codec = source("data/backup/BackupJson.kt")

        assertTrue("the format version is 2 (S7)", codec.contains("const val VERSION: Int = 2"))
        assertTrue("v1 files stay readable", codec.contains("const val VERSION_1: Long = 1L"))
        // The refusal is one branch for every version that is neither 1 nor 2: unknown versions must keep
        // being refused the way they are today (S7: "unknown versions keep being refused").
        assertTrue(
            "an unknown version is still refused",
            codec.contains("if (version != VERSION.toLong() && version != VERSION_1) return BackupDecode.Rejected(BackupRejection.UNKNOWN_VERSION)"),
        )
    }

    @Test
    fun `the production graph hands the shelf DAO and the transaction to the backup service`() {
        val container = source("data/AppContainer.kt")

        assertTrue(
            "the backup service must get the shelf DAO, or every restore wipes shelves with nothing loaded",
            container.contains("shelfDao = database.shelfDao(),"),
        )
        assertTrue("it still gets the reading-data DAO", container.contains("dao = database.backupRestoreDao(),"))
        assertTrue(
            "reading data and shelves must commit in one transaction",
            container.contains("runInTransaction = { block -> database.withTransaction { block() } },"),
        )
    }

    @Test
    fun `the shelf restore replaces all shelves and rebuilds them through the shelf DAO`() {
        val service = source("data/backup/ReadingBackupService.kt")

        assertTrue("the restore wipes the current shelves first", service.contains("shelfDao.deleteAllShelves()"))
        assertTrue("then re-creates each backup shelf", service.contains("shelfDao.insertShelf("))
        assertTrue("and its links", service.contains("shelfDao.insertBookLink("))
        // The wipe must come before any insert in the source as well, so no reordering can turn the
        // replace-all into a merge at a glance.
        assertTrue(
            "the wipe is written before the inserts",
            service.indexOf("shelfDao.deleteAllShelves()") < service.indexOf("shelfDao.insertShelf("),
        )
    }

    @Test
    fun `the whole-table shelf wipe lives only in the shelf DAO`() {
        val wipes = mainSources().filterValues { it.contains("\"DELETE FROM shelves\"") }.keys

        assertEquals(
            "the shelf wipe must live in exactly one file",
            listOf("data/local/ShelfDao.kt"),
            wipes.map { it.substringAfter("/dev/carlos/ereader/") },
        )
    }

    @Test
    fun `the backup copy names the shelves the file now carries`() {
        val strings = File("src/main/res/values/strings.xml")
        assertTrue("strings.xml not found", strings.exists())
        val xml = strings.readText()

        // M9/T2 (S7): the export and restore explanations and the confirmation message would otherwise
        // understate what the file holds and what a restore replaces.
        assertTrue(
            "the export explanation names shelves",
            Regex("<string name=\"library_backup_export_explanation\">[^<]*shelves").containsMatchIn(xml),
        )
        assertTrue(
            "the restore confirmation names shelves",
            Regex("<string name=\"library_backup_restore_confirm_message\">[^<]*shelves").containsMatchIn(xml),
        )
        assertTrue(
            "the restore explanation names shelves",
            Regex("<string name=\"library_backup_restore_explanation\">[^<]*shelves").containsMatchIn(xml),
        )
    }
}
