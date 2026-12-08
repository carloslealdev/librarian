package dev.carlos.ereader.ui.reader.epub

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the EPUB top bar's action split (M6/T6b, S20).
 *
 * S20 is a decision, not a defect: the bar carried back + six actions (7 × 48dp), which on a 360dp
 * phone — the most common Android width — left the book title about 16dp after T6's ellipsis fix.
 * The decided shape is back + the three most-used actions + a `⋮` overflow holding the rest.
 *
 * Like [EpubReaderTopBarLayoutContractTest] and [EpubChromeWiringContractTest], what is observable on
 * the JVM is the *source contract*, not the rendered bar: Compose does not run in a unit test, so
 * "the title has room again" cannot be asserted here. What can be asserted, and is what the split
 * actually promises, is the partition of the six actions:
 * 1. the SPLIT — the three actions S20 names stay in the bar, the other three exist *only* behind the
 *    menu, and bar ∪ menu is exactly the six previous actions: nothing dropped, nothing duplicated;
 * 2. the `⋮` entry point exists, is described, and every menu entry shows a visible label (the menu
 *    is where a label replaces the icon, so the description alone would not be enough);
 * 3. the wiring this change sits next to — the chrome toggle, the slider/pill gate and the S6 title
 *    contract — is untouched.
 */
class EpubReaderTopBarOverflowContractTest {

    private val screenFile =
        File("src/main/java/dev/carlos/ereader/ui/reader/epub/EpubReaderScreen.kt")
    private val stringsFile = File("src/main/res/values/strings.xml")

    private val screenText: String by lazy {
        assertTrue("source not found at ${screenFile.absolutePath}", screenFile.exists())
        screenFile.readText()
    }

    private val stringsText: String by lazy {
        assertTrue("strings not found at ${stringsFile.absolutePath}", stringsFile.exists())
        stringsFile.readText()
    }

    /** Only `EpubReaderTopBar`: the rest of the file is other layouts. */
    private val barText: String by lazy { bodyOf("private fun EpubReaderTopBar(") }

    /** Only `EpubReaderTopBarOverflow`: the menu's content and its trigger. */
    private val menuText: String by lazy { bodyOf("private fun EpubReaderTopBarOverflow(") }

    /**
     * One declaration's text: from its signature to the KDoc of the next declaration. A line comment
     * inside a body is fine; a nested block comment would end the slice early, which is why the bar
     * documents itself with line comments.
     */
    private fun bodyOf(declaration: String): String {
        val start = screenText.indexOf(declaration)
        assertTrue("$declaration not found in ${screenFile.name}", start >= 0)
        val end = screenText.indexOf("/**", start)
        assertTrue("could not isolate $declaration's body", end > start)
        return screenText.substring(start, end)
    }

    /** Whitespace-insensitive form, so re-wrapping the arguments cannot break a tripwire. */
    private fun squashed(text: String): String = text.replace(Regex("\\s+"), "")

    /** The three actions S20 keeps visible, in bar order. */
    private val visibleActions = listOf(
        "onOpenTableOfContents" to "table of contents",
        "onToggleBookmark" to "bookmark add/remove",
        "onOpenSettings" to "Aa reading settings",
    )

    /** The three actions S20 moves behind the `⋮`. */
    private val movedActions = listOf(
        "onOpenSearch" to "in-book search",
        "onOpenBookmarks" to "bookmark list",
        "onToggleMode" to "paginated/scroll toggle",
    )

    @Test
    fun `the bar keeps back, the three most-used actions and the overflow control`() {
        // Back + the three visible actions is four IconButtons; the ⋮ lives in
        // EpubReaderTopBarOverflow, so it is not counted here. Seven before, four now: that is the
        // whole point of S20.
        assertEquals(
            "the bar must keep back + three visible actions, one IconButton each " +
                "(the ⋮ is EpubReaderTopBarOverflow's own trigger)",
            4,
            Regex("IconButton\\(").findAll(barText).count(),
        )
        assertTrue(
            "back must stay in the navigation slot",
            barText.contains("Icons.AutoMirrored.Filled.ArrowBack"),
        )
        visibleActions.forEach { (lambda, action) ->
            assertTrue(
                "the $action action must stay a direct bar action",
                squashed(barText).contains("IconButton(onClick=$lambda"),
            )
        }
        assertTrue(
            "the overflow must be the bar's LAST slot, after the visible actions",
            barText.indexOf("EpubReaderTopBarOverflow(") >
                barText.indexOf("IconButton(onClick = onOpenSettings"),
        )
    }

    @Test
    fun `the three moved actions are no longer direct bar actions`() {
        // The rule S20 states: "the title breathes always, but the actions are one tap further away".
        // One tap further means *not* in the row — an action rendered twice would be a tap closer and
        // would keep eating the title's space.
        movedActions.forEach { (lambda, action) ->
            assertFalse(
                "the $action action must not stay in the bar: it lives behind the overflow menu",
                squashed(barText).contains("IconButton(onClick=$lambda"),
            )
            assertTrue(
                "the $action action must be reachable from the overflow menu",
                squashed(menuText).contains("$lambda()"),
            )
        }
    }

    @Test
    fun `the bar and the menu hold exactly the six previous actions`() {
        // Nothing dropped, nothing duplicated: each of the six actions the bar carried before T6b is
        // rendered exactly once, either as a bar IconButton or as a menu entry — never both, never
        // neither. Together with the counts below this is the whole partition claim.
        val bar = squashed(barText)
        val menu = squashed(menuText)
        visibleActions.forEach { (lambda, action) ->
            assertTrue(
                "the $action action must be a bar action",
                bar.contains("IconButton(onClick=$lambda"),
            )
            assertFalse(
                "the $action action must not also be a menu entry",
                menu.contains("$lambda()"),
            )
        }
        movedActions.forEach { (lambda, action) ->
            assertTrue(
                "the $action action must be a menu entry",
                menu.contains("$lambda()"),
            )
            assertFalse(
                "the $action action must not also be a bar action",
                bar.contains("IconButton(onClick=$lambda"),
            )
        }
        // Exactly three menu entries and exactly one trigger: the split adds the ⋮ and moves the
        // three actions, it does not invent a seventh action or a second ⋮.
        assertEquals(
            "the overflow menu must hold exactly the three moved actions",
            3,
            Regex("DropdownMenuItem\\(").findAll(menuText).count(),
        )
        assertEquals(
            "the overflow must be one labelled trigger",
            1,
            Regex("IconButton\\(").findAll(menuText).count(),
        )
    }

    @Test
    fun `the overflow entry point is labelled and described`() {
        // A "⋮" with no description is an unlabelled button for TalkBack; the label is also what makes
        // the icon recognisable as "there is more here" instead of "three dots".
        assertTrue(
            "the overflow trigger must use the vertical-dots glyph",
            menuText.contains("Icons.Filled.MoreVert"),
        )
        assertTrue(
            "the overflow trigger must carry the More options description",
            squashed(menuText).contains(
                "contentDescription=stringResource(R.string.epub_reader_more_options)",
            ),
        )
        assertTrue(
            "the More options copy must live in strings.xml (English, project convention)",
            stringsText.contains(
                "<string name=\"epub_reader_more_options\">More options</string>",
            ),
        )
    }

    @Test
    fun `every menu entry shows a label instead of an icon`() {
        // The menu is where the label replaces the icon: three dots of space no longer identifies the
        // action, so a menu entry that only carried a contentDescription would be a blank row with a
        // hidden meaning.
        assertEquals(
            "the overflow menu must hold exactly the three moved actions",
            3,
            Regex("DropdownMenuItem\\(").findAll(menuText).count(),
        )
        assertEquals(
            "every menu entry must render a visible Text label",
            3,
            Regex("text=\\{Text\\(").findAll(squashed(menuText)).count(),
        )
        listOf(
            "R.string.epub_reader_bookmarks" to "the bookmark list",
            "R.string.epub_reader_search" to "in-book search",
        ).forEach { (id, action) ->
            assertTrue(
                "the $action entry must show a visible labelled text",
                squashed(menuText).contains("text=stringResource($id)"),
            )
        }
        assertTrue(
            "the mode entry must be labelled from a string resource, not the icon alone",
            squashed(menuText).contains("text=stringResource(modeLabel)"),
        )
        listOf(
            "R.string.epub_reader_switch_to_scroll" to "scroll mode",
            "R.string.epub_reader_switch_to_paginated" to "paginated mode",
        ).forEach { (id, action) ->
            assertTrue("the $action label must come from strings.xml", menuText.contains(id))
        }
        // The only glyph here is the trigger's dots: the moved actions are labelled rows, not the
        // icon-only buttons they used to be in the bar.
        assertEquals(
            "the popup must draw no glyph of its own — only the trigger's dots",
            1,
            Regex("Icon\\(").findAll(menuText).count(),
        )
    }

    @Test
    fun `the moved actions keep their previous availability rules`() {
        // Moving an action must not change when it is enabled: search still waits for the search
        // service, and the two bar actions keep the flags they had. Otherwise S20 would have quietly
        // edited S4/S5/S6 behaviour.
        assertTrue(
            "search must stay disabled until the publication reports a search service",
            squashed(menuText).contains("enabled=searchAvailable"),
        )
        assertTrue(
            "the table of contents must stay disabled until the TOC is loaded",
            squashed(barText).contains("enabled=tableOfContentsAvailable"),
        )
        assertTrue(
            "the bookmark toggle must stay disabled until the navigator reports a position",
            squashed(barText).contains("enabled=bookmarkAvailable"),
        )
    }

    @Test
    fun `the overflow menu is a popup that only exists while open`() {
        // The M5 rule, applied to this menu: the popup is composed by DropdownMenu only while it is
        // expanded. No persistent overlay node sits over the rendition and no Compose pointer input is
        // added — such a node intercepts its whole area even when it consumes nothing (it would steal
        // the pager's swipes).
        assertTrue(
            "the menu must open through a DropdownMenu anchored to the trigger",
            squashed(menuText).contains("DropdownMenu(expanded=overflowOpen"),
        )
        assertTrue(
            "the trigger must set the open state",
            squashed(menuText).contains("overflowOpen=true"),
        )
        assertTrue(
            "every entry must close the menu before running its action",
            squashed(menuText).contains("overflowOpen=false"),
        )
        assertFalse(
            "no pointerInput may be added over the rendition: use Readium's input listener",
            screenText.contains("pointerInput("),
        )
        assertFalse(
            "no detectTapGestures may be added over the rendition: use Readium's input listener",
            screenText.contains("detectTapGestures("),
        )
    }

    @Test
    fun `the chrome wiring and the S6 title contract survive the split`() {
        // Owned by EpubChromeWiringContractTest and EpubReaderTopBarLayoutContractTest and re-asserted
        // here because S20 edits exactly the actions row those tripwires watch: the split must not
        // take the ellipsis with it, and must not touch how the bar hides.
        val bar = squashed(barText)
        assertTrue(
            "the bar title must stay single-line and ellipsized (S6)",
            bar.contains("Text(text=title,maxLines=1,overflow=TextOverflow.Ellipsis"),
        )
        assertFalse(
            "the bar title must not use weight(...): the actions keep their 48dp slots",
            bar.contains("weight("),
        )
        assertFalse(
            "the bar title must not use fillMaxWidth(): that is what squeezes the actions",
            bar.contains("fillMaxWidth()"),
        )
        assertTrue(
            "the top bar must stay gated on the chrome visibility (S1)",
            screenText.contains("if (chromeVisible)"),
        )
        assertTrue(
            "the slider must stay gated through EpubChrome.sliderValue (S1)",
            screenText.contains("EpubChrome.sliderValue("),
        )
    }
}
