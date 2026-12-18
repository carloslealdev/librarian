package dev.carlos.ereader.navigation

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the bottom navigation shell (M9/T3, S1).
 *
 * WHAT is pinned: the graph gained a second top-level destination without disturbing the Library. The
 * library must keep every callback it had (layout toggle, book tap, folder grant, rescan, settings), the
 * reader must keep its one entry point, and the bar must be hosted by the two top-level destinations only
 * — the reader and Settings are full-bleed screens that would lose their layout under a bar. Compose UI
 * tests need a device, so the wiring is pinned from the source text as the other contract tests do.
 */
class BottomNavContractTest {

    private fun source(relativePath: String): String {
        val file = File("src/main/java/dev/carlos/ereader/$relativePath")
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private fun strings(): String {
        val file = File("src/main/res/values/strings.xml")
        assertTrue("strings not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private fun String.count(needle: String): Int = windowed(needle.length).count { it == needle }

    @Test
    fun `bookshelves is a top-level destination next to library`() {
        val navHost = source("navigation/EreaderNavHost.kt")
        assertTrue(navHost.contains("const val LIBRARY = \"library\""))
        assertTrue(navHost.contains("const val BOOKSHELVES = \"bookshelves\""))
        assertTrue(navHost.contains("composable(Routes.LIBRARY)"))
        assertTrue(navHost.contains("composable(Routes.BOOKSHELVES)"))
    }

    @Test
    fun `the library destination keeps every callback it had before the bar existed`() {
        val navHost = source("navigation/EreaderNavHost.kt")
        listOf(
            "onToggleLayout = libraryViewModel::toggleLayout",
            "onBookClick = { book -> navController.navigate(Routes.reader(book.id)) }",
            "onFolderGranted = { uri ->",
            "FolderPreferences.persistReadPermission(context, uri)",
            "onRescan = libraryViewModel::onRescan",
            "onOpenSettings = { navController.navigate(Routes.SETTINGS) }",
        ).forEach { wiring ->
            assertTrue("the library destination lost: $wiring", navHost.contains(wiring))
        }
        // M9/T5 honest update: the rule was written when Library was the only way into the reader, so it
        // pinned ONE occurrence of the navigation expression. The Bookshelves section now reaches the same
        // reader (S4: "se abre el lector correspondiente" from a shelf too), and the intent of the rule is
        // that there is one reader entry point, not that only one screen may use it: the expression is
        // the same in both top-level destinations and the graph still defines the reader once.
        assertEquals(
            "both top-level destinations enter the reader through the same expression",
            2,
            navHost.count("navController.navigate(Routes.reader(book.id))"),
        )
        assertEquals("the reader route is built in one place", 1, navHost.count("fun reader(bookId: String)"))
        assertEquals("the reader destination is declared once", 1, navHost.count("route = Routes.READER"))
    }

    @Test
    fun `only the two top-level destinations host the bar`() {
        val navHost = source("navigation/EreaderNavHost.kt")
        assertEquals("exactly two destinations host the bottom bar", 2, navHost.count("EreaderBottomBar("))
        val readerBlock = navHost.substringAfter("route = Routes.READER")
        assertFalse(
            "the reader is full-bleed and must not host the bottom bar",
            readerBlock.contains("EreaderBottomBar("),
        )
        val settingsBlock = navHost
            .substringAfter("composable(Routes.SETTINGS)")
            .substringBefore("composable(")
        assertFalse(
            "the settings screen must not host the bottom bar",
            settingsBlock.contains("EreaderBottomBar("),
        )
    }

    @Test
    fun `the bar has one item per destination and selection is derived from the route`() {
        val bar = source("ui/navigation/EreaderBottomBar.kt")
        assertEquals("two items, one per top-level route", 2, bar.count("route = Routes."))
        assertTrue(bar.contains("route = Routes.LIBRARY"))
        assertTrue(bar.contains("route = Routes.BOOKSHELVES"))
        assertEquals(
            "selection is derived from the route, never stored",
            2,
            bar.count("selected = currentRoute =="),
        )
        assertTrue(bar.contains("R.string.tab_library"))
        assertTrue(bar.contains("R.string.tab_bookshelves"))
    }

    @Test
    fun `the bar labels and the section copy exist in English`() {
        val strings = strings()
        assertTrue(strings.contains("<string name=\"tab_library\">Library</string>"))
        assertTrue(strings.contains("<string name=\"tab_bookshelves\">Bookshelves</string>"))
        assertTrue(strings.contains("<string name=\"bookshelves_title\">Bookshelves</string>"))
    }
}
