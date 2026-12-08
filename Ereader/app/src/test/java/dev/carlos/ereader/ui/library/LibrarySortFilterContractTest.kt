package dev.carlos.ereader.ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for how the library screen wires the sort & filter sheet (M6/T7, S7/R7).
 *
 * WHAT is pinned: the rules themselves are JVM-tested (`LibrarySortTest`, `LibraryFilterTest`,
 * `LibraryFiltersStateTest`, `LibraryContinueReadingTest`), so what no test can see is the seam in
 * between — one screen could hold two sort states, sort in the grid *and* in the list (two orders on
 * one screen), filter on a second copy of the status threshold (the filter disagreeing with the badge),
 * or leave the sheet composed while it is closed (an invisible surface eating taps over the library).
 * Compose UI tests need a device, so the wiring is pinned here from the source text, the same way
 * `LibraryReadingStatusContractTest` pins the status menu.
 */
class LibrarySortFilterContractTest {

    private fun source(relativePath: String): String {
        val file = File("src/main/java/dev/carlos/ereader/ui/library/$relativePath")
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private fun String.count(needle: String): Int = windowed(needle.length).count { it == needle }

    @Test
    fun `the top bar offers one sort and filter action that opens the sheet`() {
        val screen = source("LibraryScreen.kt")

        assertEquals(
            "the library top bar must add exactly one sort & filter action",
            1,
            screen.count("R.string.library_sort_filter)"),
        )
        assertTrue(
            "the action must open the sheet",
            screen.contains("onClick = { sortFilterOpen = true }"),
        )
    }

    @Test
    fun `the screen holds exactly one sort state and one filter state, saved across rotation`() {
        val screen = source("LibraryScreen.kt")

        // Two sort states would let the radio group and the list disagree; the same for the chips.
        assertEquals("one sort state", 1, screen.count("mutableStateOf(LibrarySort.RECENT)"))
        assertEquals(
            "one filter state, saved through its own saver",
            1,
            screen.count("rememberSaveable(stateSaver = LibraryFiltersSaver)"),
        )
        assertTrue(
            "the chip selection must start empty, which S7 defines as 'no filter'",
            screen.contains("mutableStateOf(LibraryFilters())"),
        )
    }

    @Test
    fun `sorting and filtering happen in one place before both layouts render`() {
        val screen = source("LibraryScreen.kt")
        val state = source("LibrarySortFilter.kt")

        // ONE call site: the single order the screen renders.
        assertEquals(
            "the visible list must be produced by exactly one query",
            1,
            screen.count("uiState.visibleBooks("),
        )
        // …and that one list is what BOTH layouts are handed.
        assertEquals("both layouts render the queried list", 2, screen.count("books = visibleBooks"))
        assertEquals("both layouts page through that list", 2, screen.count("items(books, key = { it.id })"))
        // A lazy layout must never re-sort or re-filter its own items: that is the second order.
        assertFalse("the screen must not sort anywhere else", screen.contains("sortedWith"))
        assertFalse("the screen must not sort anywhere else", screen.contains("sortedBy "))
        assertFalse("the screen must not filter anywhere else", screen.contains(".filter { it.supported && "))
        // The query is defined once, in the state whose status resolution it reuses.
        assertEquals(
            "the query must be defined exactly once",
            1,
            state.count("fun LibraryUiState.visibleBooks("),
        )
    }

    @Test
    fun `the status filter reuses the effective status, with no second threshold`() {
        val state = source("LibrarySortFilter.kt")

        assertTrue(
            "the filter must read the status through the state's T9 resolution",
            state.contains("readingStatusOf("),
        )
        // The threshold lives in ReadingStatusRules only (S9): a comparison here would be a second
        // answer the card could disagree with, which is exactly what T9's tripwire forbids.
        assertFalse(
            "the filter must not re-implement the finish threshold",
            state.contains("FINISHED_AT_PROGRESS_PERCENT"),
        )
        assertFalse(
            "the filter must not read the raw progress",
            state.contains("progressPercent >="),
        )
        assertFalse(
            "the effective status must come from the state, not from a second rules object",
            state.contains("import dev.carlos.ereader.data.ReadingStatusRules"),
        )
    }

    @Test
    fun `the sheet is composed only while it is open`() {
        val screen = source("LibraryScreen.kt")
        val sheet = source("LibrarySortFilterSheet.kt")

        assertEquals(
            "the sheet composable must be invoked exactly once",
            1,
            screen.count("LibrarySortFilterSheet("),
        )
        val gate = screen.indexOf("if (sortFilterOpen)")
        assertTrue("the sheet must be gated on its own state", gate >= 0)
        assertTrue(
            "the sheet must sit inside the open gate, so nothing is composed over the library when closed",
            gate < screen.indexOf("LibrarySortFilterSheet("),
        )
        // Composing it while closed would leave a hit-testable surface over the library (the M5 rule for
        // reader overlays, applied here for the same reason).
        assertFalse("only the sheet file may build a bottom sheet", screen.contains("ModalBottomSheet"))
        assertTrue("the sheet is a modal bottom sheet", sheet.contains("ModalBottomSheet"))
    }

    @Test
    fun `the sheet drives the one sort state and the one filter state`() {
        val screen = source("LibraryScreen.kt")
        val sheet = source("LibrarySortFilterSheet.kt")

        // The callbacks are what make the sheet a driver instead of a decoration.
        assertTrue("sort choices reach the state", screen.contains("onSortSelected = { sort = it }"))
        assertTrue("format chips reach the state", screen.contains("onFormatToggled = { filters = filters.toggleFormat(it) }"))
        assertTrue("status chips reach the state", screen.contains("onStatusToggled = { filters = filters.toggleStatus(it) }"))
        assertTrue("clear reaches the state", screen.contains("onClear = { filters = LibraryFilters() }"))
        // The choices come from the enums, so a new format or status cannot ship without appearing in the
        // sheet — and the sheet hard-codes no second list of them.
        assertTrue("the sort options come from the enum", sheet.contains("LibrarySort.entries"))
        assertTrue("the format chips come from the enum", sheet.contains("BookFormat.entries"))
        assertTrue("the status chips come from the enum", sheet.contains("ReadingStatus.entries"))
        assertFalse(
            "the status chips must reuse the card's label mapping",
            sheet.contains("R.string.library_reading_status_"),
        )
    }

    @Test
    fun `the visible list recomputes when a status override changes`() {
        // Advisory (a) of T7's independent verification: the memo keys of visibleBooks are the only
        // thing that makes a long-press status change repaint the FILTERED list. Dropping
        // `readingStatusOverrides` from them would keep a stale, wrong list on screen while the card
        // itself already shows the new status — a bug no other test can see.
        //
        // M6/T8 (S8) extended the query with the library search, so the needle grew a fifth key: the
        // keys are still pinned as one exact list instead of one assertion per key, because a list that
        // is only asserted piecewise cannot notice a key the memo silently gained or lost.
        val screen = source("LibraryScreen.kt")
        assertTrue(
            "the visible list must be keyed on books, status overrides, sort, filters and the search query",
            screen.contains("remember(uiState.books, uiState.readingStatusOverrides, sort, filters, query)"),
        )
    }
}
