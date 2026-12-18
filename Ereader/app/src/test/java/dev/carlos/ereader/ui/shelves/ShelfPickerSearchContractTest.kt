package dev.carlos.ereader.ui.shelves

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wiring tripwires for the add-books picker's search bar (M9/T8, S9), in the house pattern of
 * `LibrarySearchContractTest` and `BookshelvesContractTest`.
 *
 * WHAT is pinned: the rules themselves are JVM-tested (`ShelfPickerSearchTest`), so what no JVM test can
 * see is the seam in between —
 *  - the filtered list and the Add count live in pure rules in `ShelvesState.kt` and reuse the Library's
 *    one matcher (`ui/library/LibrarySearch.kt`) instead of growing a second copy in `ui/shelves`;
 *  - the add-books dialog has a search field whose query is dialog-local session state, so closing the
 *    dialog discards it and reopening starts from the whole pickable list;
 *  - the list renders the pure filter of the candidates (never the unfiltered candidates, never a second
 *    scan of the library), the Add count is fed from the picked set and never the visible rows, and a
 *    query matching nothing shows its own no-matches copy.
 *
 * Compose UI needs a device, so the wiring is pinned from the source text.
 */
class ShelfPickerSearchContractTest {

    private fun source(relativePath: String): String {
        val file = File("src/main/java/dev/carlos/ereader/$relativePath")
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText().replace("\r\n", "\n")
    }

    private fun strings(): String {
        val file = File("src/main/res/values/strings.xml")
        assertTrue("strings not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private fun String.count(needle: String): Int = windowed(needle.length).count { it == needle }

    private val pickerHeader = "@Composable\nprivate fun BookPickerDialogContent("

    private fun screen(): String = source("ui/shelves/BookshelvesScreen.kt")

    /** The add-books dialog composable's own source, from its declaration to the next composable. */
    private fun pickerBlock(): String {
        val text = screen()
        assertTrue("the add-books dialog composable must exist", text.contains(pickerHeader))
        return text.substringAfter(pickerHeader).substringBefore("\n@Composable")
    }

    @Test
    fun `the picker search rules live in ShelvesState and reuse the Library's one matcher`() {
        val state = source("ui/shelves/ShelvesState.kt")

        assertTrue("the filtered list is a pure rule in ShelvesState", state.contains("fun filterPickerBooks("))
        assertTrue("the picked-set count is a pure rule in ShelvesState", state.contains("fun pickerAddCount("))
        // S9: "the same matching semantics the Library search already uses (LibrarySearch.kt)". The
        // picker calls the Library's rule instead of a second copy, so the two searches cannot drift.
        assertTrue(
            "the picker reuses the Library's matching rule",
            state.contains("import dev.carlos.ereader.ui.library.matchesSearchQuery"),
        )
        assertTrue(
            "the filtered list applies the Library's rule to each candidate",
            state.contains("matchesSearchQuery(title = book.title, author = book.author, query = query)"),
        )
        assertTrue(
            "the Library's rule is still the one implementation of the matching semantics",
            source("ui/library/LibrarySearch.kt").contains("internal fun matchesSearchQuery("),
        )
        // No second matcher grown inside ui/shelves: the only case folding there is the Library's.
        val shelvesDir = File("src/main/java/dev/carlos/ereader/ui/shelves")
        val shelvesWithFolding = shelvesDir.listFiles().orEmpty()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().replace("\r\n", "\n").contains("ignoreCase") }
            .map { it.name }
            .sorted()
        assertEquals(
            "the matching rule must not be re-implemented in ui/shelves",
            emptyList<String>(),
            shelvesWithFolding,
        )
    }

    @Test
    fun `the add-books dialog has a search field bound to its own query`() {
        val picker = pickerBlock()
        val strings = strings()

        assertTrue("the add-books dialog has a search field", picker.contains("OutlinedTextField("))
        assertTrue("the field shows the dialog's query", picker.contains("value = query,"))
        assertTrue("typing writes the query", picker.contains("onValueChange = { query = it },"))
        assertTrue(
            "the field carries a label from strings.xml",
            picker.contains("R.string.shelves_picker_search_label"),
        )
        assertTrue(
            "the field's label lives in strings.xml",
            strings.contains("<string name=\"shelves_picker_search_label\">"),
        )
        assertTrue(
            "clearing the field is a labelled affordance",
            picker.contains("R.string.shelves_picker_search_clear"),
        )
        assertTrue(
            "the clear label lives in strings.xml",
            strings.contains("<string name=\"shelves_picker_search_clear\">"),
        )
        assertTrue("clearing writes the empty query back", picker.contains("onClick = { query = \"\" }"))
    }

    @Test
    fun `closing the dialog discards the query so reopening restores the whole pickable list`() {
        val screen = screen()
        val picker = pickerBlock()
        val viewModel = source("ui/shelves/ShelvesViewModel.kt")

        // The query is dialog-local session state declared inside the picker composable itself: the
        // dialog is composed only while `bookPicker` is up, so closing it drops the query with the
        // composition, and the next open starts from the whole pickable list.
        assertTrue(
            "the query is dialog-local state with an empty default",
            picker.contains("var query by rememberSaveable { mutableStateOf(\"\") }"),
        )
        assertEquals(
            "the picker's query state is declared exactly once",
            1,
            screen.count("mutableStateOf(\"\")"),
        )
        assertTrue(
            "the dialog is composed only while the picker is open",
            screen.indexOf("uiState.bookPicker?.let") >= 0 &&
                screen.indexOf("uiState.bookPicker?.let") < screen.indexOf("BookPickerDialogContent("),
        )
        // The query is never held in the section state the close resets: a field there could survive a
        // close and filter the next open. (The ticks do live there — that is what survives typing.)
        val dialogState = viewModel
            .substringAfter("data class BookPickerDialog(")
            .substringBefore("\n)")
        assertTrue("the dialog state still carries the open shelf", dialogState.contains("val shelfId: Long"))
        assertTrue("the dialog state still carries the ticked set", dialogState.contains("val selectedBookIds: Set<String>"))
        assertFalse("the closed dialog's state does not remember a query", dialogState.contains("query"))
    }

    @Test
    fun `the rows come from the pure filter and the Add count from the picked set`() {
        val picker = pickerBlock()
        val viewModel = source("ui/shelves/ShelvesViewModel.kt")
        val strings = strings()

        assertTrue(
            "the visible rows are the pure filter of the candidates",
            picker.contains("val rows = filterPickerBooks(candidates, query)"),
        )
        assertTrue(
            "the list renders those rows, not the unfiltered candidates",
            picker.contains("items(rows, key = { book -> book.id })"),
        )
        assertTrue(
            "the Add action counts the picked set against the candidates",
            picker.contains("pickerAddCount(candidates, picker.selectedBookIds)"),
        )
        assertFalse(
            "the Add count never rides on the visible rows (typing must not change how many books are added)",
            picker.contains("rows.size"),
        )
        assertTrue(
            "the Add label shows the count from strings.xml",
            picker.contains("R.string.shelves_picker_confirm_count"),
        )
        assertTrue(
            "the counted Add label lives in strings.xml",
            strings.contains("<string name=\"shelves_picker_confirm_count\">Add (%1\$d)</string>"),
        )
        assertTrue(
            "confirm still adds the ticked books from the full candidate list, so typing drops no pick",
            viewModel.contains("pickedBooksForAdd(_uiState.value.pickerCandidates, picker.selectedBookIds)"),
        )
        // PRESERVE (M9/T5): confirm stays enabled exactly when a book is ticked, and the empty pickable
        // list keeps its own copy.
        assertTrue(
            "the confirm stays enabled on the picked set",
            picker.contains("enabled = picker.selectedBookIds.isNotEmpty()"),
        )
        assertTrue("the empty pickable list keeps its own copy", picker.contains("R.string.shelves_picker_empty"))
        assertTrue(
            "a query that matches nothing shows its own no-matches copy (S9)",
            picker.contains("R.string.shelves_picker_no_matches"),
        )
        assertTrue(
            "the no-matches copy lives in strings.xml",
            strings.contains("<string name=\"shelves_picker_no_matches\">"),
        )
    }
}
