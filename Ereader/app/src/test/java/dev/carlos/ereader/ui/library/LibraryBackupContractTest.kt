package dev.carlos.ereader.ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for how the library screen wires the backup/restore entry point (M6/T11, S11 rules 4 and 5).
 *
 * WHAT is pinned: the rules are JVM-tested — the file format in `BackupJsonTest`, the replace-all
 * decision in `ReadingRestorePlannerTest`, the statement order in `ReadingBackupServiceTest` and the SQL
 * itself in `RestoreRealSqliteProbeTest`. What no JVM test can see is the *seam*: one screen could ship
 * the sheet without the promise it makes (a restore reachable with no confirmation), two surfaces could
 * open backup flows, or the destructive statements could be restated somewhere else. Compose UI tests need
 * a device, so the wiring is pinned from the source text, the same way `LibrarySortFilterContractTest`
 * pins the sort & filter sheet.
 */
class LibraryBackupContractTest {

    private fun source(relativePath: String): String {
        val file = File("src/main/java/dev/carlos/ereader/$relativePath")
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private fun String.count(needle: String): Int = windowed(needle.length).count { it == needle }

    private fun mainSources(): Map<String, String> {
        val root = File("src/main/java/dev/carlos/ereader")
        assertTrue("main sources not found at ${root.absolutePath}", root.exists())
        return root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .associate { it.path.replace('\\', '/') to it.readText() }
    }

    @Test
    fun `the library top bar has one overflow menu holding the backup entry`() {
        val screen = source("ui/library/LibraryScreen.kt")

        // S11 rule 5: "the entry point is a new ⋮ overflow menu in the LIBRARY top bar". One trigger and
        // one entry: a second path into the backup flow would be a second place to keep consistent.
        assertEquals("one overflow trigger", 1, screen.count("R.string.library_more_options)"))
        assertEquals("one backup entry", 1, screen.count("R.string.library_backup)"))
        assertTrue("the ⋮ menu is a Material3 dropdown", screen.contains("DropdownMenu("))
        assertTrue(
            "the entry opens the sheet",
            screen.contains("onClick = {") && screen.contains("backupSheetOpen = true"),
        )
    }

    @Test
    fun `the backup sheet holds exactly the two actions and opens only while it is up`() {
        val screen = source("ui/library/LibraryScreen.kt")
        val sheet = source("ui/library/LibraryBackupSheet.kt")

        assertTrue("the export action is in the sheet", sheet.contains("R.string.library_backup_export"))
        assertTrue("the restore action is in the sheet", sheet.contains("R.string.library_backup_restore"))
        assertEquals("the sheet composable is invoked once", 1, screen.count("LibraryBackupSheet("))
        val gate = screen.indexOf("if (backupSheetOpen)")
        assertTrue("the sheet must be gated on its own state", gate >= 0)
        assertTrue("the sheet must sit inside the open gate", gate < screen.indexOf("LibraryBackupSheet("))
        // Composing it while closed would leave a hit-testable surface over the library (the M5 rule, the
        // same one the sort & filter sheet follows).
        assertTrue("the sheet is a modal bottom sheet", sheet.contains("ModalBottomSheet"))
        assertTrue(
            "only the sheet file may build a bottom sheet",
            screen.count("ModalBottomSheet") == 0,
        )
    }

    @Test
    fun `the confirmation dialog shows the plan counts and is the only way into the write`() {
        val screen = source("ui/library/LibraryScreen.kt")
        val sheet = source("ui/library/LibraryBackupSheet.kt")
        val controller = source("ui/library/LibraryBackup.kt")

        // S11 rule 3: the dialog shows how many records get wiped and how many load. It reads those from
        // the plan, so the words and the numbers cannot drift apart.
        assertTrue("the dialog shows the wiped count", sheet.contains("plan.wipedRecordCount"))
        assertTrue("the dialog shows the loaded count", sheet.contains("plan.loadedRecordCount"))
        assertTrue("the dialog reports skipped entries", sheet.contains("plan.skippedCount"))
        // The dialog appears only when a restore is actually planned (a rejected file has no plan, so it
        // must never raise the confirmation), and it is the only caller of the confirm callback.
        assertTrue("the dialog is composed only for a ready plan", screen.contains("backup.prompt?.let"))
        assertEquals("the dialog is composed once", 1, screen.count("LibraryBackupRestoreDialog("))
        assertTrue("the dialog is gated on the prompt", screen.contains("onConfirm = backup.onConfirm"))
        assertEquals(
            "the write happens in exactly one place",
            1,
            controller.count("service.restore("),
        )
        assertTrue(
            "the plan only ever comes from a decoded backup",
            controller.contains("is RestorePreview.Ready ->"),
        )
        assertTrue(
            "a rejected backup shows a message instead of a plan",
            controller.contains("is RestorePreview.Rejected ->"),
        )
    }

    @Test
    fun `the backup JSON is handled by the pure JVM core, not by Android or org json`() {
        // The codec is hand-written over Kotlin strings on purpose: `org.json` is a stub in JVM unit
        // tests, so a codec built on it could only be proven on a device (see EpubLocatorJson). These
        // files must stay free of Android so BackupJsonTest and ReadingRestorePlannerTest keep meaning
        // something.
        val core = mainSources().filterKeys { it.contains("/data/backup/") }

        assertTrue("the pure core must exist", core.isNotEmpty())
        core.forEach { (path, text) ->
            // Imports, not mentions: the KDoc explains *why* the codec does not use `org.json`, and that
            // sentence is the point of the design, not a violation of it.
            listOf("import android.", "import androidx.", "import org.json").forEach { forbidden ->
                assertTrue(
                    "$path must stay pure JVM (found $forbidden)",
                    !text.contains(forbidden),
                )
            }
        }
    }

    @Test
    fun `the destructive restore statements exist exactly once, in the DAO`() {
        // A whole-table wipe is the most dangerous SQL in the app. Exactly one constant each, used by the
        // Room @Query annotations AND by the real-SQLite probe: two copies of "DELETE FROM bookmarks" is
        // how a restore starts deleting rows it did not plan to.
        val sources = mainSources()
        val bookmarkWipes = sources.filterValues { it.count("\"DELETE FROM bookmarks\"") > 0 }.keys
        val annotationWipes = sources.filterValues { it.count("\"DELETE FROM annotations\"") > 0 }.keys

        assertEquals(
            "the whole-table bookmark wipe must live in exactly one file",
            listOf("data/local/BackupRestoreDao.kt"),
            bookmarkWipes.map { it.substringAfter("/dev/carlos/ereader/") },
        )
        assertEquals(
            "the whole-table annotation wipe must live in exactly one file",
            listOf("data/local/BackupRestoreDao.kt"),
            annotationWipes.map { it.substringAfter("/dev/carlos/ereader/") },
        )
        val dao = source("data/local/BackupRestoreDao.kt")
        // Room must execute the exact constants the probe runs, or the probe is testing a copy.
        assertTrue(
            "the reset query uses the shared statement",
            dao.contains("@Query(RestoreSql.RESET_ALL_BOOK_READING)"),
        )
        assertTrue(
            "the bookmark wipe uses the shared statement",
            dao.contains("@Query(RestoreSql.DELETE_ALL_BOOKMARKS)"),
        )
        assertTrue(
            "the annotation wipe uses the shared statement",
            dao.contains("@Query(RestoreSql.DELETE_ALL_ANNOTATIONS)"),
        )
        assertTrue(
            "the reading-data write uses the shared statement",
            dao.contains("@Query(RestoreSql.APPLY_BOOK_READING)"),
        )
    }

    @Test
    fun `every string the backup UI references exists`() {
        val strings = File("src/main/res/values/strings.xml")
        assertTrue("strings.xml not found", strings.exists())
        val xml = strings.readText()
        val keys = setOf(
            "library_more_options",
            "library_backup",
            "library_backup_title",
            "library_backup_export_explanation",
            "library_backup_export",
            "library_backup_restore_explanation",
            "library_backup_restore",
            "library_backup_export_done",
            "library_backup_export_failed",
            "library_backup_read_failed",
            "library_backup_rejected_format",
            "library_backup_rejected_version",
            "library_backup_rejected_malformed",
            "library_backup_restore_confirm_title",
            "library_backup_restore_confirm_message",
            "library_backup_restore_confirm",
            "library_backup_restore_cancel",
        )
        val plurals = setOf(
            "library_backup_restore_wiped",
            "library_backup_restore_loaded",
            "library_backup_restore_skipped",
            "library_backup_restored",
        )

        keys.forEach { key ->
            assertTrue("missing <string name=\"$key\">", xml.contains("<string name=\"$key\">"))
        }
        plurals.forEach { key ->
            assertTrue("missing <plurals name=\"$key\">", xml.contains("<plurals name=\"$key\">"))
        }
        // …and the UI really reads them (a key defined but never referenced is the other half of the same
        // bug: a screen that silently prints nothing).
        val ui = source("ui/library/LibraryBackup.kt") + source("ui/library/LibraryBackupSheet.kt") +
            source("ui/library/LibraryScreen.kt")
        (keys + plurals).forEach { key ->
            assertTrue(
                "the backup UI never reads $key",
                ui.contains("R.string.$key") || ui.contains("R.plurals.$key"),
            )
        }
    }
}
