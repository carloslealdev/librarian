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
 * 2. the bar still carries every control it is supposed to: back, the three actions S20 keeps
 *    visible, and the `⋮` overflow anchor. T6b (S20) deliberately moved search, the bookmark list
 *    and the reading-mode toggle behind that menu, and T10b (S10) added a seventh action (the
 *    annotations list) to that same menu, so the "every action exactly once" claim this test used to
 *    make now belongs to [EpubReaderTopBarOverflowContractTest] (which pins bar ∪ menu == all seven);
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
    fun `none of the controls the bar keeps was dropped to make room for the title`() {
        // Back + the three actions S20 keeps visible (TOC, bookmark add/remove, Aa) is four
        // IconButtons; the `⋮` anchor is the last slot. S6's own rule still holds: removing or
        // shrinking one of *these* is a UX decision, not a layout fix.
        assertEquals(
            "the bar must keep back + three visible actions, one IconButton each",
            4,
            Regex("IconButton\\(").findAll(barText).count(),
        )
        listOf(
            "Icons.AutoMirrored.Filled.ArrowBack" to "back",
            "Icons.AutoMirrored.Filled.List" to "table of contents",
            "Icons.Outlined.BookmarkBorder" to "bookmark toggle",
            "Icons.Filled.FormatSize" to "reading settings",
        ).forEach { (icon, action) ->
            assertTrue("the $action action must stay in the bar", barText.contains(icon))
        }
        assertTrue(
            "the overflow anchor must be the bar's last slot",
            barText.contains("EpubReaderTopBarOverflow("),
        )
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

    @Test
    fun `the bookmark toggle keeps both of its state icons`() {
        // T6b's narrowing swapped one branch for the other; the toggle must still render the
        // bookmarked (filled) state as well as the empty (outlined) one.
        assertTrue(
            "the bookmarked state must keep the filled bookmark glyph",
            barText.contains("Icons.Filled.Bookmark"),
        )
        assertTrue(
            "the unbookmarked state must keep the outlined bookmark glyph",
            barText.contains("Icons.Outlined.BookmarkBorder"),
        )
    }
}
