package dev.carlos.ereader.ui.theme

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for where the app theme is *applied* (M6/T12, spec S19).
 *
 * WHAT is pinned elsewhere: the stored mode (`ThemeModeTest`, `AppThemePreferencesContractTest`) and the
 * mode-to-scheme rule (`ThemeResolutionTest`). What only the source can show is the layering:
 *
 *  - the whole app is painted from ONE preference read ONCE at the root. An `EreaderTheme` call inside a
 *    screen would paint that screen from its own idea of the mode, and the navigation bar, dialogs and any
 *    future screen would disagree with it;
 *  - the rule that turns the mode into a scheme has exactly one implementation, in a pure file, so the
 *    tests above keep meaning something;
 *  - the R14 reader page theme (day / sepia / night) is an INDEPENDENT inner layer: S19 keeps it
 *    semantically unchanged, so no `ThemeMode` may reach the reader path and the engine still maps the
 *    three page themes exactly as it did.
 */
class ThemeWiringContractTest {

    private val sourceRoot = File("src/main/java/dev/carlos/ereader")

    private fun text(relativePath: String): String {
        val file = File(sourceRoot, relativePath)
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private fun mainSourcesIn(directory: String): Map<String, String> {
        return mainSources().filterKeys { it.contains("/$directory/") }
    }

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

    private fun String.count(needle: String): Int = windowed(needle.length).count { it == needle }

    @Test
    fun `the theme wrapper is applied only at the root and in previews`() {
        // ADV-1 pin (T12 verification, its mutation M9 proved the gap): a nested `EreaderTheme { }` inside a
        // screen paints that screen from its own idea of the mode — nav bar, dialogs and other screens would
        // disagree with it — and such a nesting compiled and kept the whole suite green. The wrapper may
        // appear in MainActivity.kt (the single root) and inside @Preview functions only.
        val offenders = mutableListOf<String>()
        val call = Regex("EreaderTheme\\s*[{(]") // BOTH call forms: `EreaderTheme(...)` and `EreaderTheme { }`
        mainSources()
            .filterKeys { !it.contains("/ui/theme/") }
            .forEach { (path, content) ->
                val lines = content.lines()
                lines.forEachIndexed { index, line ->
                    if (!call.containsMatchIn(line)) return@forEachIndexed
                    val funIndex = (index downTo 0).firstOrNull { lines[it].contains("fun ") } ?: -1
                    val header =
                        if (funIndex >= 0) lines.subList(maxOf(0, funIndex - 3), funIndex + 1).joinToString("\n") else ""
                    val inPreview = path.endsWith("MainActivity.kt") || header.contains("@Preview")
                    if (!inPreview) offenders += "${path.substringAfter("/dev/carlos/ereader/")}:line ${index + 1}"
                }
            }
        assertEquals("EreaderTheme( outside the root or a preview", emptyList<String>(), offenders)
    }

    @Test
    fun `the whole app is painted from one preference read at the root`() {
        val activity = text("MainActivity.kt")

        // S19: "one preference, read once at the app root". The activity collects the stored mode and hands
        // it to the one theme wrapper that encloses the navigation graph.
        assertTrue(
            "the root reads the stored mode",
            activity.contains("app.appContainer.appThemePreferences.themeMode"),
        )
        assertTrue("the root observes the preference", activity.contains("collectAsState("))
        assertEquals(
            "the theme wrapper is applied exactly once, at the root",
            1,
            activity.count("EreaderTheme("),
        )
        assertTrue(
            "the collected mode reaches the wrapper",
            activity.contains("EreaderTheme(themeMode = themeMode)"),
        )

        // The wrapper takes the MODE (not a pre-resolved boolean): the resolution is the tested rule, and a
        // caller could otherwise pass `darkTheme = false` and never follow the device.
        val theme = text("ui/theme/Theme.kt")
        assertTrue(
            "the wrapper takes the stored mode",
            theme.contains("themeMode: ThemeMode = ThemeMode.SYSTEM"),
        )
        assertTrue(
            "the wrapper resolves the mode against the device flag",
            theme.contains("themeMode.resolveDarkTheme(isSystemInDarkTheme())"),
        )
    }

    @Test
    fun `the mode becomes a scheme in exactly one pure rule`() {
        // Two implementations of "is the app dark?" is how the picker and the painted theme start
        // disagreeing in a way only a screenshot would show, so the rule lives in one non-composable file.
        assertEquals(
            "only the wrapper and the rule may resolve the mode",
            listOf("ui/theme/Theme.kt", "ui/theme/ThemeResolution.kt"),
            relativePathsWhere("resolveDarkTheme"),
        )

        val resolution = text("ui/theme/ThemeResolution.kt")
        // Every mode is decided, and the `when` is exhaustive, so a fourth mode fails to compile instead of
        // falling through to whichever branch a compiler would pick.
        listOf(
            "ThemeMode.LIGHT -> false",
            "ThemeMode.DARK -> true",
            "ThemeMode.SYSTEM -> systemInDarkTheme",
        ).forEach { branch ->
            assertTrue("the rule must decide $branch", resolution.contains(branch))
        }
    }

    @Test
    fun `the reader learns only whether the app is dark, never the mode`() {
        // S19/R14: the page theme (day / sepia / night) is applied by Readium inside the rendition and
        // stays an independent layer. M8/T1 (S1: "el tema oscuro deberia cambiar automaticamente el tema
        // de los lectores a night") adds exactly ONE rule on top: a dark app opens the reader at NIGHT,
        // and the user's own choice wins for the session (data.effectiveReaderTheme). What must still
        // not cross the boundary is the app theme *mode*: the reader consumes the already-resolved dark
        // flag (LocalAppDarkTheme) and never resolves it again, or two places would disagree about "is
        // the app dark" in a way only a screenshot would show.
        val readerSources = mainSourcesIn("ui/reader")
        assertTrue("the reader sources must exist", readerSources.isNotEmpty())
        assertEquals(
            "no reader source may read the app theme mode",
            emptyList<String>(),
            readerSources.filterValues { it.contains("ThemeMode") }.keys.toList(),
        )
        assertEquals(
            "no reader source may nest the app theme",
            emptyList<String>(),
            readerSources.filterValues { it.contains("EreaderTheme") }.keys.toList(),
        )
        assertEquals(
            "no reader source may resolve the app theme itself",
            emptyList<String>(),
            readerSources
                .filterValues { it.contains("isSystemInDarkTheme") || it.contains("resolveDarkTheme") }
                .keys
                .toList(),
        )
        assertTrue(
            "the wrapper publishes the resolved flag for the readers",
            text("ui/theme/Theme.kt").contains("LocalAppDarkTheme provides darkTheme"),
        )

        // …and the engine still maps the three page themes exactly as M4 established.
        val engine = text("ui/reader/epub/EpubReadiumPreferences.kt")
        assertTrue(
            "day is Readium's light theme",
            engine.contains("ReaderTheme.DAY -> ReflowableWebPreferences.LightTheme"),
        )
        assertTrue(
            "sepia is Readium's sepia theme",
            engine.contains("ReaderTheme.SEPIA -> ReflowableWebPreferences.SepiaTheme"),
        )
        assertTrue(
            "night is Readium's dark theme",
            engine.contains("ReaderTheme.NIGHT -> ReflowableWebPreferences.DarkTheme"),
        )
    }
}
