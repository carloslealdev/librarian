package dev.carlos.ereader.ui.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the Settings screen and its entry point (M6/T12, spec S19).
 *
 * WHAT is pinned elsewhere: the stored mode (`ThemeModeTest`, `AppThemePreferencesContractTest`), the
 * mode-to-scheme rule (`ThemeResolutionTest`, `ThemeWiringContractTest`) and the backup rules themselves
 * (T11's suites). What no JVM test can see is the seam S19 decided:
 *
 *  - the picker offers exactly the three modes and writes the ONE preference. A picker that renders two
 *    rows, or that keeps its choice in `remember`, looks right until the app restarts;
 *  - the library top bar has exactly one Settings entry — the T12 decision replaced the T11 ⋮ menu with a
 *    gear, because the ⋮ existed only to host the backup entry (S11 rule 5's own migration clause);
 *  - the screen keeps a documented seam for About/licenses (T17), so the next settings surface joins a
 *    section instead of inventing a second screen.
 *
 * The backup section's own wiring (the sheet, the SAF actions, the confirmation gate) is pinned in
 * `LibraryBackupContractTest`, where T11's tripwires live; those were updated deliberately for the move.
 */
class SettingsContractTest {

    private val sourceRoot = File("src/main/java/dev/carlos/ereader")

    private fun text(relativePath: String): String {
        val file = File(sourceRoot, relativePath)
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private fun mainSources(): Map<String, String> {
        assertTrue("source root not found at ${sourceRoot.absolutePath}", sourceRoot.isDirectory)
        return sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .associate { it.path.replace('\\', '/') to it.readText() }
    }

    private fun String.count(needle: String): Int = windowed(needle.length).count { it == needle }

    @Test
    fun `the theme picker offers exactly the three modes and checks the current one`() {
        val screen = text("ui/settings/SettingsScreen.kt")

        // S19: three modes, rendered from the enum itself so "exactly the three" cannot drift from the
        // model (a fourth mode would appear here for free — and the label resolver below would not
        // compile until it was given words).
        assertEquals("the picker renders the enum", 1, screen.count("ThemeMode.entries.forEach"))
        listOf(
            "ThemeMode.LIGHT ->",
            "ThemeMode.DARK ->",
            "ThemeMode.SYSTEM ->",
        ).forEach { branch ->
            assertEquals("one label per mode: $branch", 1, screen.count(branch))
        }
        // A single-choice group, not three independent toggles: the Row carries the radio role and the tap,
        // the button is the visual state (one tap target per mode).
        assertTrue("the rows are one selectable group", screen.contains("Modifier.selectableGroup()"))
        assertTrue(
            "the row is the radio button's tap target",
            screen.contains("selectable(selected = selected, role = Role.RadioButton"),
        )
        assertTrue(
            "the current mode is the checked one",
            screen.contains("RadioButton(selected = selected") && screen.contains("selected = mode == themeMode"),
        )
    }

    @Test
    fun `choosing a mode writes the one stored preference`() {
        val screen = text("ui/settings/SettingsScreen.kt")
        val navHost = text("navigation/EreaderNavHost.kt")

        // The screen reports the choice and owns no storage: one picker, one writer, one key
        // (AppThemePreferencesContractTest pins the key itself).
        assertEquals("the row reports the chosen mode", 1, screen.count("onThemeModeChange(mode)"))
        assertFalse("the screen must not talk to DataStore", screen.contains("import androidx.datastore"))
        assertFalse("the screen must not own a writer", screen.contains("AppThemePreferences"))
        assertFalse("the choice must not live in remember", screen.contains("rememberSaveable"))

        assertTrue(
            "the picker's value is written to the app-theme store",
            navHost.contains("app.appContainer.appThemePreferences.setThemeMode(mode)"),
        )
        assertEquals("one writer in the graph", 1, navHost.count("setThemeMode("))
        // …and the same flow feeds the picker, so the checkmark reads the stored value and not a local copy.
        assertTrue(
            "the picker shows the stored mode",
            navHost.contains("app.appContainer.appThemePreferences.themeMode"),
        )
        assertTrue("the Settings destination renders the screen", navHost.contains("SettingsScreen("))
        assertEquals("one Settings destination", 1, navHost.count("SettingsScreen("))
    }

    @Test
    fun `the library top bar has exactly one Settings entry`() {
        val screen = text("ui/library/LibraryScreen.kt")
        val navHost = text("navigation/EreaderNavHost.kt")

        // S19 (entry point decided at T12 start): "a Settings gear action in the library top bar REPLACES
        // the T11 ⋮ overflow menu". One entry, one destination.
        assertEquals("one Settings action", 1, screen.count("R.string.library_settings)"))
        assertEquals("one gear icon", 1, screen.count("Icons.Filled.Settings"))
        assertTrue("the action reports the tap", screen.contains("onClick = onOpenSettings"))
        assertEquals(
            "the screen receives the entry point once",
            1,
            screen.count("onOpenSettings: () -> Unit"),
        )
        assertTrue(
            "the gear navigates to the Settings destination",
            navHost.contains("onOpenSettings = { navController.navigate(Routes.SETTINGS) }"),
        )
        assertTrue("the route is declared", navHost.contains("const val SETTINGS = \"settings\""))
        assertTrue("the route is registered", navHost.contains("composable(Routes.SETTINGS)"))
    }

    @Test
    fun `the library bar has no overflow menu left`() {
        val screen = text("ui/library/LibraryScreen.kt")

        // The T11 ⋮ existed only to host the backup entry (S11 rule 5, "it migrates into the Settings
        // screen when T12 creates it"), so with the gear in place every piece of it must be gone: a leftover
        // trigger, a leftover dropdown or a leftover string is a second entry point to maintain. The
        // reading-status long-press menu is a DIFFERENT dropdown and stays (it is a card affordance, not a
        // bar action), so the pin is on the overflow's own state, not on the word "DropdownMenu".
        assertFalse("no ⋮ trigger may remain", screen.contains("Icons.Filled.MoreVert"))
        assertFalse("no overflow dropdown may remain", screen.contains("expanded = moreOpen"))
        assertFalse("the overflow state must be gone", screen.contains("moreOpen"))
        assertFalse("the ⋮ description is unreferenced", screen.contains("R.string.library_more_options"))
        assertFalse("the backup entry left the bar", screen.contains("R.string.library_backup)"))
        // The flow itself moved wholesale: composing (or even holding the state of) the backup sheet in the
        // library would be the old entry point wearing a new icon.
        assertFalse("the sheet moved to Settings", screen.contains("LibraryBackupSheet("))
        assertFalse("the SAF glue must not be resolved by the library", screen.contains("rememberLibraryBackup("))
        assertFalse("the sheet state moved to Settings", screen.contains("backupSheetOpen"))
        assertEquals(
            "the backup flow is resolved in exactly one screen",
            listOf("ui/settings/SettingsScreen.kt"),
            mainSources()
                .filterValues { it.contains("rememberLibraryBackup(") }
                .keys
                .map { it.substringAfter("/dev/carlos/ereader/") }
                .filter { it != "ui/library/LibraryBackup.kt" }
                .sorted(),
        )
    }

    @Test
    fun `the settings screen navigates back and keeps a documented About seam`() {
        val screen = text("ui/settings/SettingsScreen.kt")

        // A top-level screen needs the same way out every other full screen has, and it must not depend on
        // the system back gesture alone.
        assertTrue("the bar has a navigation icon", screen.contains("navigationIcon = {"))
        assertTrue(
            "the icon is the app's back affordance",
            screen.contains("Icons.AutoMirrored.Filled.ArrowBack"),
        )
        assertTrue("back is wired to the caller", screen.contains("onClick = onBack"))
        // T17: About/licenses joined this screen (S16/S19 "later hosting About/licenses"). The seam this
        // test pinned as a documentation marker is now real content, so the pin moved with it — and it got
        // STRICTER: the section must render the notice itself, not just be announced in a comment.
        // DELIBERATELY UPDATED at M6/T17 (S20 precedent): the previous assertion required the literal
        // "T17 seam" text, which described work that is now done. No other assertion in this test changed.
        assertTrue(
            "the About section is missing from the settings screen",
            screen.contains("R.string.settings_about_title"),
        )
        assertTrue(
            "the About section does not render the Readium notice it exists for",
            screen.contains("READIUM_LICENSE_TEXT"),
        )
    }

    @Test
    fun `every string the settings screen references exists`() {
        val strings = File("src/main/res/values/strings.xml")
        assertTrue("strings.xml not found", strings.exists())
        val xml = strings.readText()
        val screen = text("ui/settings/SettingsScreen.kt")
        val library = text("ui/library/LibraryScreen.kt")

        // English, per project convention (S19). Every key the screen reads must exist, and the backup keys
        // it reuses are counted here too so a later rename cannot leave the section silent.
        val keys = setOf(
            "settings_title",
            "settings_theme_title",
            "settings_theme_explanation",
            "settings_theme_light",
            "settings_theme_dark",
            "settings_theme_system",
            "settings_backup_explanation",
        )
        keys.forEach { key ->
            assertTrue("missing <string name=\"$key\">", xml.contains("<string name=\"$key\">"))
            assertTrue("the settings screen never reads $key", screen.contains("R.string.$key"))
        }
        assertTrue(
            "the settings screen reuses the T11 backup copy",
            screen.contains("R.string.library_backup_title") && screen.contains("R.string.library_backup)"),
        )
        // The gear's own key belongs to the bar, not to the screen.
        assertTrue("missing <string name=\"library_settings\">", xml.contains("<string name=\"library_settings\">"))
        assertTrue("the bar never reads library_settings", library.contains("R.string.library_settings)"))
        // The ⋮ and its reason are gone (see the test above).
        assertFalse(
            "the retired  string must not linger",
            xml.contains("<string name=\"library_more_options\">"),
        )
    }

    @Test
    fun `the library screen carries exactly the known icons`() {
        // ADV-2 pin (T12 verification): the gear could be joined by another action unnoticed (a sixth bar
        // action does not fit 360dp — the T6b/S20 lesson). The bar's persistent action set is exactly:
        // search, filter, rescan, layout toggle (ViewList/GridView) and the Settings gear; Close/Clear
        // belong to the search field, Check to the status long-press menu, and Warning/MenuBook/FolderOpen
        // to the empty/error states. Any new icon forces a deliberate update of this set (S20 precedent).
        val library = text("ui/library/LibraryScreen.kt")
        val icons = Regex("Icons\\.Filled\\.[A-Za-z]+").findAll(library).map { it.value.substringAfter("Icons.Filled.") }
            .toSortedSet()
        assertEquals(
            "the icon set changed — update this tripwire deliberately if the UI really grew",
            sortedSetOf(
                "Check", "Clear", "Close", "FilterList", "FolderOpen", "GridView",
                "MenuBook", "Refresh", "Search", "Settings", "ViewList", "Warning",
            ),
            icons,
        )
    }
}
