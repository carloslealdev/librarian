package dev.carlos.ereader.ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for how the library screen wires the search field (M6/T8, S8/R8 "Search by title/author in
 * library").
 *
 * WHAT is pinned: the matching rule and the state transitions are JVM-tested (`LibrarySearchTest`,
 * `LibrarySearchStateTest`), so what no JVM test can see is the seam in between — a field left composed
 * while the search is closed (an invisible text input over the library), a query that filters through a
 * second scan next to `visibleBooks`, a `remember` whose keys miss the query (typing would then never
 * repaint the list), or a second copy of the matcher in the screen. Compose UI tests need a device, so the
 * wiring is pinned here from the source text — the same pattern `LibrarySortFilterContractTest` uses for
 * the R7 sheet.
 */
class LibrarySearchContractTest {

    private fun source(relativePath: String): String {
        val file = File("src/main/java/dev/carlos/ereader/ui/library/$relativePath")
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private fun String.count(needle: String): Int = windowed(needle.length).count { it == needle }

    @Test
    fun `the top bar offers a search action that opens the field`() {
        val screen = source("LibraryScreen.kt")

        assertEquals(
            "the library top bar must add exactly one search action",
            1,
            screen.count("R.string.library_search)"),
        )
        assertTrue(
            "the action must open the search field",
            screen.contains("search = search.open()"),
        )
    }

    @Test
    fun `the search field is composed only while the search is active`() {
        val screen = source("LibraryScreen.kt")

        // Two occurrences: the one call site and the composable's own declaration.
        assertEquals("the field must be defined once", 1, screen.count("private fun LibrarySearchField("))
        assertEquals("the field must be composed exactly once", 2, screen.count("LibrarySearchField("))
        val gate = screen.indexOf("if (search.isActive)")
        assertTrue("the field must be gated on its own state", gate >= 0)
        assertTrue(
            "the field must sit inside the open gate, so no text input exists while the search is closed",
            gate < screen.indexOf("LibrarySearchField("),
        )
    }

    @Test
    fun `the search can be dismissed with an affordance that clears the query`() {
        val screen = source("LibraryScreen.kt")

        assertEquals(
            "the bar must show exactly one close affordance while the field is up",
            1,
            screen.count("R.string.library_search_close)"),
        )
        assertTrue(
            "closing must go through the state transition that also clears the query",
            screen.contains("search = search.close()"),
        )
        // A "close" that only hides the field would leave the library filtered by invisible text.
        assertFalse(
            "the close affordance must never just flip the flag",
            screen.contains("search = search.copy(isActive = false)"),
        )
    }

    @Test
    fun `typing drives the one query state and the IME offers a search action`() {
        val screen = source("LibraryScreen.kt")

        assertTrue(
            "the field must write the query through the state transition",
            screen.contains("search = search.onQueryChange(it)"),
        )
        assertEquals(
            "one query state for the whole screen",
            1,
            screen.count("rememberSaveable(stateSaver = LibrarySearchStateSaver)"),
        )
        assertEquals(
            "the keyboard must show the search IME action",
            1,
            screen.count("imeAction = ImeAction.Search"),
        )
        // Session state only: no DataStore key, no stored preference, no Room column (S8). Checked on the
        // imports because the KDoc legitimately names what it does not use.
        assertFalse("the search must not be persisted", screen.contains("import androidx.datastore"))
        assertFalse("the search must not be persisted in Room", screen.contains("import androidx.room"))
    }

    @Test
    fun `the query joins the one visible-books query and its remember keys`() {
        val screen = source("LibraryScreen.kt")
        val state = source("LibrarySortFilter.kt")

        // ONE call site, the same one the R7 order and chips go through: a second scan for the query
        // would be a second library, and the two layouts could disagree about what matched.
        assertEquals(
            "the visible list must be produced by exactly one query",
            1,
            screen.count("uiState.visibleBooks("),
        )
        assertTrue(
            "the query must reach that single query",
            screen.contains("uiState.visibleBooks(sort, filters, query)"),
        )
        assertEquals("the query must be defined exactly once", 1, state.count("fun LibraryUiState.visibleBooks("))
        assertTrue(
            "the visible list must be keyed on books, status overrides, sort, filters and query",
            screen.contains("remember(uiState.books, uiState.readingStatusOverrides, sort, filters, query)"),
        )
        assertTrue(
            "both layouts must still render the queried list",
            screen.count("books = visibleBooks") == 2,
        )
    }

    @Test
    fun `there is only one implementation of the matching rule`() {
        val libraryFiles = listOf(
            "LibraryScreen.kt",
            "LibrarySortFilter.kt",
            "LibrarySortFilterSheet.kt",
            "LibrarySearch.kt",
        )

        // The rule is the case-insensitive `contains`, so the only case folding in the library UI must
        // live in its own file: a matcher grown inside the screen would be a second answer the list
        // could not see.
        assertEquals(
            "the matching rule may only be implemented in LibrarySearch.kt",
            listOf("LibrarySearch.kt"),
            libraryFiles.filter { source(it).contains("ignoreCase") },
        )
        val screen = source("LibraryScreen.kt")
        assertFalse("the screen must not implement matching", screen.contains("matchesSearchQuery"))
        assertFalse("the screen must not compare titles itself", screen.contains(".contains("))
        assertTrue(
            "the pipeline must apply the rule defined once",
            source("LibrarySortFilter.kt").contains("matchesSearchQuery(query)"),
        )
    }

    @Test
    fun `the empty state explains the search it cannot satisfy`() {
        val screen = source("LibraryScreen.kt")

        assertTrue("the over-filtered state is still T7's affordance", screen.contains("NoMatchingBooks("))
        assertTrue(
            "a search that matches nothing must say so instead of blaming the chips",
            screen.contains("if (query.isNotBlank()) R.string.library_search_empty else R.string.library_filter_empty"),
        )
    }
}
