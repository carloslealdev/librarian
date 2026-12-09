package dev.carlos.ereader.ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for how the backup/restore entry point is wired (M6/T11, S11 rules 4 and 5).
 *
 * WHAT is pinned: the rules are JVM-tested — the file format in `BackupJsonTest`, the replace-all
 * decision in `ReadingRestorePlannerTest`, the statement order in `ReadingBackupServiceTest` and the SQL
 * itself in `RestoreRealSqliteProbeTest`. What no JVM test can see is the *seam*: one screen could ship
 * the sheet without the promise it makes (a restore reachable with no confirmation), two surfaces could
 * open backup flows, or the destructive statements could be restated somewhere else. Compose UI tests need
 * a device, so the wiring is pinned from the source text, the same way `LibrarySortFilterContractTest`
 * pins the sort & filter sheet.
 *
 * M6/T12 (S19) RELOCATED the surface these tripwires read, deliberately: the library's ⋮ overflow menu
 * existed only to host the backup entry, and the T12 decision replaces it with a Settings gear whose screen
 * hosts the entry. S11 rule 5 itself scheduled this ("it migrates into the Settings screen when T12 creates
 * it"), so the first test below is the old "the library top bar has one overflow menu holding the backup
 * entry" rewritten — same strength, new home — and the sheet/dialog assertions read `SettingsScreen.kt`
 * instead of `LibraryScreen.kt`. Every claim the old tests made is still made; only the location changed.
 * The precedent for rewriting a tripwire in the same change that invalidates it is the S20/T6b update.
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
    fun `the backup entry lives in Settings and nowhere else`() {
        // REWRITTEN from "the library top bar has one overflow menu holding the backup entry" (M6/T11) by
        // M6/T12 (S19): the ⋮ existed only to host this entry and was replaced by the Settings gear, and
        // S11 rule 5 always intended the entry to migrate here. The claim is unchanged in strength — ONE
        // entry point, ONE sheet — it just moved one screen along.
        val library = source("ui/library/LibraryScreen.kt")
        val settings = source("ui/settings/SettingsScreen.kt")

        // The old bar entry is gone: no trigger, no dropdown, no backup row. (The reading-status long-press
        // menu is a different dropdown and stays, so the pin is on the overflow's own state.)
        assertFalse("the ⋮ trigger must be gone", library.contains("R.string.library_more_options"))
        assertFalse("the overflow dropdown must be gone", library.contains("expanded = moreOpen"))
        assertEquals("no backup row left in the bar", 0, library.count("R.string.library_backup)"))
        assertEquals("the library must not open the sheet", 0, library.count("LibraryBackupSheet("))

        // …and the entry lives in the Settings screen, exactly once.
        assertEquals("one backup entry", 1, settings.count("R.string.library_backup)"))
        assertEquals("one sheet invocation", 1, settings.count("LibraryBackupSheet("))
        assertTrue(
            "the entry opens the sheet",
            settings.contains("clickable { backupSheetOpen = true }"),
        )
        // One sheet composable in the whole module, so "the same sheet" is a fact instead of a hope.
        assertEquals(
            "only the sheet file may declare the sheet",
            1,
            mainSources().filterValues { it.contains("internal fun LibraryBackupSheet(") }.size,
        )
    }

    @Test
    fun `the backup sheet holds exactly the two actions and opens only while it is up`() {
        // Read from Settings since M6/T12 moved the surface (see the class KDoc).
        val screen = source("ui/settings/SettingsScreen.kt")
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
        // Read from Settings since M6/T12 moved the surface (see the class KDoc).
        val screen = source("ui/settings/SettingsScreen.kt")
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
        // The backup copy is read from the Settings screen since M6/T12 moved the entry point there.
        val ui = source("ui/library/LibraryBackup.kt") + source("ui/library/LibraryBackupSheet.kt") +
            source("ui/settings/SettingsScreen.kt")
        (keys + plurals).forEach { key ->
            assertTrue(
                "the backup UI never reads $key",
                ui.contains("R.string.$key") || ui.contains("R.plurals.$key"),
            )
        }
    }

    @Test
    fun `the replace-all DAO function keeps its Transaction annotation`() {
        // Verifier advisory A1 (T11): removing `@Transaction` from `replaceAllReadingData` left the whole
        // suite GREEN, because every test drives the function body directly (the fake and the real-SQLite
        // probe each wrap their own transaction). Without it the reset, the two wipes and the load are
        // separate implicit transactions, so a failure half-way leaves the user's reading data wiped with
        // nothing loaded — exactly the half-applied restore S11 rule 3 forbids. The annotation is the
        // guarantee, so it is pinned literally, on the function it protects.
        val dao = source("data/local/BackupRestoreDao.kt").replace("\r\n", "\n")

        assertTrue(
            "@Transaction must sit directly on replaceAllReadingData",
            dao.contains("@Transaction\n    open suspend fun replaceAllReadingData"),
        )
        assertEquals("the replace-all is declared once", 1, dao.count("open suspend fun replaceAllReadingData"))
        assertEquals("one transaction annotation", 1, dao.count("@Transaction"))
    }

    @Test
    fun `the Rejected branch of the restore flow can never build a prompt`() {
        // Verifier advisory A2 (T11): making the `Rejected` branch also set a prompt left every test GREEN,
        // because the other needles only require the branch to exist. A prompt is what composes the
        // confirmation dialog and what `onConfirm` executes, so a rejected file that sets one is a wipe no
        // plan ever justified — the one thing S11 states absolutely ("rejected WITHOUT touching stored
        // data"). Two pins, because a branch body and the number of prompt constructions fail differently.
        val controller = source("ui/library/LibraryBackup.kt").replace("\r\n", "\n")

        // The branch is bounded by the marker and by the `return` that closes the composable, so a
        // multi-line branch body (braces around an assignment) cannot slip past the needle the way a
        // first-line-only check would let it.
        assertEquals("one rejected branch", 1, controller.count("is RestorePreview.Rejected ->"))
        val rejectedBranch = controller
            .substringAfter("is RestorePreview.Rejected ->")
            .substringBefore("return LibraryBackupActions(")
        assertTrue("the rejected branch must be bounded", rejectedBranch.isNotEmpty())
        assertFalse(
            "a rejected file must never build a prompt: <$rejectedBranch>",
            rejectedBranch.contains("prompt"),
        )
        assertTrue(
            "a rejected file reports its reason instead",
            rejectedBranch.contains("LibraryBackupMessage.Rejected"),
        )
        // The prompt has exactly one origin: the READY branch. (The type name itself appears twice — the
        // class declaration and that one construction — so the pin is on the assignment, which is what a
        // second origin would have to change.)
        assertEquals(
            "only a decoded backup may become a prompt",
            1,
            controller.count("prompt = LibraryBackupPrompt("),
        )
    }
}
