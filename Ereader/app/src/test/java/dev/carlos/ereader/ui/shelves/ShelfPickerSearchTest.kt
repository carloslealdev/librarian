package dev.carlos.ereader.ui.shelves

import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import dev.carlos.ereader.model.ShelfBook
import dev.carlos.ereader.model.ShelfDisplayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The add-books picker's search rules (M9/T8, S9): what the query narrows, what it can never change,
 * how a tick survives typing and what the Add action counts.
 *
 * WHY these are pure functions in `ShelvesState`: the dialog composable only draws what the rules say,
 * so this is where a JVM test holds down S9 without a device — the picker matches with the Library's own
 * semantics (title and author, trimmed, case-insensitive substring, no diacritic folding), the search
 * only ever narrows `pickableBooks` (so a book already on the shelf can never appear through a query),
 * the ticked set lives apart from the visible rows, and the Add count follows the ticks, not the rows.
 *
 * Everything goes through the public surface — [filterPickerBooks], [pickerAddCount] and the T5 rules
 * they compose with — never a private copy of the matcher.
 */
class ShelfPickerSearchTest {

    private fun book(id: String, title: String, author: String = "Someone"): Book = Book(
        id = id,
        title = title,
        author = author,
        language = "English",
        format = BookFormat.EPUB,
        fileSizeLabel = "1.0 MB",
    )

    private val dune = book(id = "dune", title = "Dune", author = "Frank Herbert")
    private val messiah = book(id = "messiah", title = "Dune Messiah", author = "Frank Herbert")
    private val cookbook = book(id = "cookbook", title = "Anonymous Cookbook", author = "")
    private val cafe = book(id = "cafe", title = "Café Society", author = "Ana")

    private val candidates = listOf(dune, messiah, cookbook)

    private fun ids(books: List<Book>): List<String> = books.map { it.id }

    @Test
    fun `an empty or blank query keeps the whole pickable list`() {
        assertEquals(ids(candidates), ids(filterPickerBooks(candidates, "")))
        assertEquals(
            "a stray space is what an empty field produces, not a search for a space",
            ids(candidates),
            ids(filterPickerBooks(candidates, "   ")),
        )
        assertEquals(ids(candidates), ids(filterPickerBooks(candidates, "\t ")))
    }

    @Test
    fun `the search matches title and author case-insensitively as substrings`() {
        assertEquals(listOf("dune", "messiah"), ids(filterPickerBooks(candidates, "dune")))
        assertEquals(listOf("dune", "messiah"), ids(filterPickerBooks(candidates, "DUNE")))
        assertEquals(listOf("dune", "messiah"), ids(filterPickerBooks(candidates, "herbert")))
        assertEquals(listOf("dune", "messiah"), ids(filterPickerBooks(candidates, "HERBERT")))
        assertEquals("substring anywhere, not a prefix", listOf("dune", "messiah"), ids(filterPickerBooks(candidates, "erbe")))
        assertEquals(listOf("messiah"), ids(filterPickerBooks(candidates, "essi")))
        assertEquals(listOf("cookbook"), ids(filterPickerBooks(candidates, "cOoKbOoK")))
    }

    @Test
    fun `the query is trimmed so a trailing space while typing still matches`() {
        // "Dune " is what the field holds one keystroke before "Dune M"; matching nothing there would
        // read as the search being broken mid-word.
        assertEquals(listOf("dune", "messiah"), ids(filterPickerBooks(candidates, "dune ")))
        assertEquals(listOf("dune", "messiah"), ids(filterPickerBooks(candidates, "  herbert  ")))
    }

    @Test
    fun `case is the only folding - diacritics are not`() {
        // Parity with the Library's documented limitation, pinned here so the picker cannot silently
        // grow a friendlier matcher than the Library has.
        assertEquals(emptyList<String>(), ids(filterPickerBooks(listOf(cafe), "cafe")))
        assertEquals(listOf("cafe"), ids(filterPickerBooks(listOf(cafe), "café")))
        assertEquals(listOf("cafe"), ids(filterPickerBooks(listOf(cafe), "CAFÉ")))
    }

    @Test
    fun `a book with no author matches on its title only and never crashes`() {
        assertEquals(listOf("cookbook"), ids(filterPickerBooks(candidates, "anonymous")))
        assertEquals(
            "a blank author simply fails the author side",
            emptyList<String>(),
            ids(filterPickerBooks(listOf(cookbook), "herbert")),
        )
    }

    @Test
    fun `the picker search matches exactly what the Library search matches`() {
        // S9 asks for "the same matching semantics the Library search already uses (LibrarySearch.kt)".
        // These are `LibrarySearchTest`'s own documented expectations replayed over the whole pickable
        // list in Library order: any divergence is a second search the user cannot predict.
        val expectations = mapOf(
            "" to listOf("dune", "messiah", "cookbook"),
            "   " to listOf("dune", "messiah", "cookbook"),
            "dune" to listOf("dune", "messiah"),
            "DUNE" to listOf("dune", "messiah"),
            "herbert" to listOf("dune", "messiah"),
            "HERBERT" to listOf("dune", "messiah"),
            "erbe" to listOf("dune", "messiah"),
            "essi" to listOf("messiah"),
            "dune " to listOf("dune", "messiah"),
            "  herbert  " to listOf("dune", "messiah"),
            "anonymous" to listOf("cookbook"),
            "cOoKbOoK" to listOf("cookbook"),
            "zzz" to emptyList(),
        )
        expectations.forEach { (query, expected) ->
            assertEquals("query '$query' must match the Library's rule", expected, ids(filterPickerBooks(candidates, query)))
        }
    }

    @Test
    fun `an absent query leaves the picker exactly as T5 left it`() {
        // PRESERVE (M9/T5, S3): without a search the picker offers `pickableBooks` unchanged — the
        // library's own order and visibility, minus the books already standing on the shelf.
        val library = listOf(cookbook, dune, messiah, dune)
        val onShelf = listOf(ShelfBook(book = messiah, displayMode = ShelfDisplayMode.SPINE))

        val pickable = pickableBooks(library, onShelf)

        assertEquals(listOf("cookbook", "dune"), ids(pickable))
        assertEquals(
            "the blank query is the no-search picker T5 shipped",
            ids(pickable),
            ids(filterPickerBooks(pickable, "")),
        )
    }

    @Test
    fun `a book already on the shelf never appears because of a query`() {
        // S9: "the search never changes what 'already on this shelf' means, and a book already on the
        // shelf never appears because of a query". The filter runs on the pickable candidates, so a
        // query matching the shelved book's own title can only surface the other pickable matches.
        val library = listOf(dune, messiah, cookbook)
        val onShelf = listOf(ShelfBook(book = dune, displayMode = ShelfDisplayMode.COVER))
        val pickable = pickableBooks(library, onShelf)

        assertEquals(
            "the shelved Dune is absent while the pickable Dune Messiah still matches 'dune'",
            listOf("messiah"),
            ids(filterPickerBooks(pickable, "dune")),
        )
        assertTrue(
            "no query (not even the title itself) can bring back a shelved book",
            filterPickerBooks(pickable, "dune").none { it.id == "dune" } &&
                filterPickerBooks(pickable, "").none { it.id == "dune" },
        )
    }

    @Test
    fun `clearing the query restores the whole pickable list`() {
        assertEquals(listOf("dune", "messiah"), ids(filterPickerBooks(candidates, "herbert")))
        assertEquals(
            "clearing the field (empty query) is the full list again",
            ids(candidates),
            ids(filterPickerBooks(candidates, "")),
        )
    }

    @Test
    fun `selection survives filtering and the picked book is still added`() {
        val picked = toggleBookPick(emptySet(), "dune")
        val rows = filterPickerBooks(candidates, "anonymous")

        assertEquals("typing narrows only what is visible", listOf("cookbook"), ids(rows))
        assertEquals("the ticked book stays ticked though its row is filtered out", setOf("dune"), picked)
        assertEquals(
            "the confirm still adds the book picked before typing, not only the visible row",
            listOf("dune"),
            ids(pickedBooksForAdd(candidates, picked)),
        )
    }

    @Test
    fun `a book ticked while filtered stays added after the query is cleared`() {
        val rows = filterPickerBooks(candidates, "anonymous")
        val picked = toggleBookPick(emptySet(), rows.single().id)

        assertEquals(
            "ticking a filtered row and clearing the search adds exactly that book",
            listOf("cookbook"),
            ids(pickedBooksForAdd(candidates, picked)),
        )
    }

    @Test
    fun `the add count follows the picked set and never the visible rows`() {
        val rows = filterPickerBooks(candidates, "anonymous")
        val picked = setOf("dune", "messiah")

        assertEquals("the query leaves one visible row", 1, rows.size)
        assertEquals(
            "two books are ticked, so the Add action counts two despite one visible row",
            2,
            pickerAddCount(candidates, picked),
        )
        assertEquals("nothing ticked counts zero", 0, pickerAddCount(candidates, emptySet()))
        assertEquals(
            "a stale id (already added or removed meanwhile) is not counted",
            1,
            pickerAddCount(candidates, setOf("dune", "gone")),
        )
        assertEquals(
            "the count always equals what confirm will actually add",
            pickedBooksForAdd(candidates, picked).size,
            pickerAddCount(candidates, picked),
        )
    }
}
