package dev.carlos.ereader.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for how the app theme is *stored* (M6/T12, spec S19).
 *
 * The rule itself (what is a legal stored mode, what an absent or unknown one reads as) is JVM-tested in
 * `ThemeModeTest`. What no JVM test can see — DataStore needs an Android `Context`, so the real file is
 * device-only — is the seam between that rule and the file:
 *
 *  - there must be exactly ONE key. A second `stringPreferencesKey("theme_mode")` (or an `epub_theme_mode`
 *    copy) would let two writers disagree about one choice, and nothing else would fail;
 *  - the value that goes in must be the enum `name` the parser reads back, or a round trip silently
 *    degrades to the default;
 *  - a corrupt or unreadable file must read as "nothing stored" instead of crashing the app at start-up
 *    (the whole root composable depends on this Flow);
 *  - exactly one store instance, created by the process graph, the same rule the other DataStore files
 *    follow (one file, one writer).
 *
 * This is the same pattern `ReaderKeepScreenOnWiringContractTest` uses for the reader preferences: the
 * model is tested, the wiring is read out of the source text.
 */
class AppThemePreferencesContractTest {

    private val sourceRoot = File("src/main/java/dev/carlos/ereader")

    private fun text(relativePath: String): String {
        val file = File(sourceRoot, relativePath)
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    /** Every Kotlin source of the module, so "nothing else declares this key" can actually be asserted. */
    private fun mainSources(): Map<String, String> {
        assertTrue("source root not found at ${sourceRoot.absolutePath}", sourceRoot.isDirectory)
        return sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .associate { it.path.replace('\\', '/') to it.readText() }
    }

    private fun relativePathsWhere(needle: String): List<String> =
        mainSources()
            .filterValues { it.contains(needle) }
            .keys
            .map { it.substringAfter("/dev/carlos/ereader/") }
            .sorted()

    @Test
    fun `there is exactly one stored key for the whole app`() {
        // One key, one preference: the root reads it, the Settings picker writes it (S19: "one preference,
        // read once at the app root"). A second key is how a settings screen starts disagreeing with the
        // theme it is printed on.
        assertEquals(
            "the theme_mode key may only be declared in the app-theme store",
            listOf("data/AppThemePreferences.kt"),
            relativePathsWhere("\"theme_mode\""),
        )

        val store = text("data/AppThemePreferences.kt")
        assertTrue(
            "the key is DataStore's string key",
            store.contains("val THEME_MODE_KEY = stringPreferencesKey(\"theme_mode\")"),
        )
        // The Flow must go through the parser, or an unknown stored name reaches the enum directly.
        assertTrue(
            "the emitted mode is parsed, never assumed",
            store.contains("ThemeMode.fromStored(preferences[THEME_MODE_KEY])"),
        )
        // …and the writer must store the name the parser understands.
        assertTrue("the store must expose setThemeMode", store.contains("suspend fun setThemeMode("))
        assertTrue(
            "the stored value is the enum name",
            store.contains("preferences[THEME_MODE_KEY] = mode.name"),
        )
    }

    @Test
    fun `a corrupt file reads as the default instead of crashing the root`() {
        // The root composable collects this Flow before it can render anything, so a DataStore read error
        // escaping here would be an app that cannot start. Losing the choice is recoverable (pick it
        // again); the same rule ReaderPreferences and FolderPreferences follow.
        val store = text("data/AppThemePreferences.kt").replace("\r\n", "\n")

        assertTrue(
            "an IO error must emit the empty preferences",
            store.contains("if (cause is IOException) emit(emptyPreferences()) else throw cause"),
        )
        assertTrue("a non-IO error must still surface", store.contains(".catch { cause ->"))
    }

    @Test
    fun `the process graph creates exactly one theme store`() {
        // One instance per process, like the other stores in AppContainer: the DataStore delegate makes a
        // file one-per-process, and a second `AppThemePreferences(context)` elsewhere would be a second
        // writer nobody reuses.
        assertEquals(
            "the store may only be constructed by the app graph",
            listOf("data/AppContainer.kt"),
            relativePathsWhere("AppThemePreferences(appContext)"),
        )
        assertTrue(
            "the graph must expose the one store",
            text("data/AppContainer.kt")
                .contains("val appThemePreferences: AppThemePreferences = AppThemePreferences(appContext)"),
        )
    }
}
