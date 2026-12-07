package dev.carlos.ereader.ui.reader.epub

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the EPUB top bar's layout contract (M6/T6, S6).
 *
 * S6 is a layout defect, not a rule: "the title stops clipping mid-glyph" has no JVM-observable
 * behaviour, because the clipping happens inside Compose's text layout and Material3's bar measure
 * policy — neither of which runs in a JVM unit test (stated per S17). What *is* observable is the
 * source contract that fixes it, so these tests read [EpubReaderScreen] as source text, exactly like
 * [EpubChromeWiringContractTest] reads the chrome wiring.
 *
 * The contract they pin (the `TopAppBar` measure policy in Material3 1.4.0 measures the title with
 * `barWidth - navigationIcon - actions`, so the bar itself already bounds the title's claim):
 * 1. the title truncates with an ellipsis instead of being clipped — the actual S6 defect;
 * 2. none of the seven controls (back + six actions) was dropped or shrunk to make room;
 * 3. the title never claims width with `weight(...)`/`fillMaxWidth()`, which is what would squeeze
 *    the actions below their 48dp touch targets.
 */
class EpubReaderTopBarLayoutContractTest {

    private val screenFile =
        File("src/main/java/dev/carlos/ereader/ui/reader/epub/EpubReaderScreen.kt")

    private val screenText: String by lazy {
        assertTrue("source not found at ${screenFile.absolutePath}", screenFile.exists())
        screenFile.readText()
    }

    /** Only [EpubReaderScreen]'s `EpubReaderTopBar`: the rest of the file is other layouts. */
    private val barText: String by lazy {
        val start = screenText.indexOf("private fun EpubReaderTopBar(")
        assertTrue("EpubReaderTopBar not found in ${screenFile.name}", start >= 0)
        // The bar is followed by the KDoc of the next declaration: slice up to it.
        val end = screenText.indexOf("/**", start)
        assertTrue("could not isolate EpubReaderTopBar's body", end > start)
        screenText.substring(start, end)
    }

    /** Whitespace-insensitive form, so re-wrapping the arguments cannot break a tripwire. */
    private fun squashed(text: String): String = text.replace(Regex("\\s+"), "")

    @Test
    fun `the title truncates with an ellipsis instead of being clipped`() {
        // `TextOverflow.Clip` is Text's default and is exactly the reported bug: on a narrow bar the
        // single-line title is cut in the middle of a glyph. Ellipsis is the only value that reads as
        // "there is more title here" instead of as a rendering fault.
        assertTrue(
            "the bar title must be single-line and ellipsized, found: $barText",
            squashed(barText).contains(
                "Text(text=title,maxLines=1,overflow=TextOverflow.Ellipsis",
            ),
        )
        assertTrue(
            "TextOverflow must be imported for the bar title to ellipsize",
            screenText.contains("import androidx.compose.ui.text.style.TextOverflow"),
        )
    }

    @Test
    fun `none of the seven controls was dropped to make room for the title`() {
        // Six actions + back, each an IconButton (48dp). S6 is fixed inside the space the bar has:
        // removing or shrinking a control is a UX decision, not a layout fix.
        assertEquals(
            "the bar must keep back + six actions, one IconButton each",
            7,
            Regex("IconButton\\(").findAll(barText).count(),
        )
        listOf(
            "Icons.AutoMirrored.Filled.ArrowBack" to "back",
            "Icons.AutoMirrored.Filled.List" to "table of contents",
            "Icons.Filled.Bookmark" to "bookmark toggle",
            "Icons.Filled.Bookmarks" to "bookmark list",
            "Icons.Filled.Search" to "in-book search",
            "Icons.Filled.FormatSize" to "reading settings",
            "Icons.Filled.SwapHoriz" to "reading mode",
            "Icons.Filled.SwapVert" to "reading mode",
        ).forEach { (icon, action) ->
            assertTrue("the $action action must stay in the bar", barText.contains(icon))
        }
    }

    @Test
    fun `the title never claims width from the actions`() {
        // Material3 gives the title the width the controls leave over. A weight/fillMaxWidth on the
        // title would invert that: the controls would be squeezed under their 48dp targets.
        assertFalse(
            "the bar title must not use weight(...): the actions keep their 48dp slots",
            squashed(barText).contains("weight("),
        )
        assertFalse(
            "the bar title must not use fillMaxWidth(): that is what squeezes the actions",
            squashed(barText).contains("fillMaxWidth()"),
        )
    }
}
