package dev.carlos.ereader.ui.shelves

import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import dev.carlos.ereader.model.ShelfBook
import dev.carlos.ereader.model.ShelfDisplayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shelf-book rules (M9/T5, S3/S6): which books the active shelf paints, what the picker may offer,
 * what a checkbox tap means and how a mode flip resolves.
 *
 * WHY these are pure functions in `ShelvesState`: the screen and the ViewModel both read them, and they
 * are the only place a JVM test can pin that the picker never offers a book already on the shelf and
 * that the loaded books of one shelf can never be painted under another shelf's name.
 */
class ShelfBooksRulesTest {

    private fun book(id: String, supported: Boolean = true): Book = Book(
        id = id,
        title = "Title $id",
        author = "Author",
        language = "en",
        format = BookFormat.EPUB,
        fileSizeLabel = "1 MB",
        supported = supported,
    )

    private fun shelfBook(id: String, mode: ShelfDisplayMode = ShelfDisplayMode.SPINE): ShelfBook =
        ShelfBook(book = book(id), displayMode = mode)

    @Test
    fun `the active shelf paints only the books loaded for that same shelf`() {
        val books = listOf(shelfBook("a"), shelfBook("b"))

        assertEquals("a matching load is painted", books, shelfBooksFor(1L, ShelfBooksLoad(1L, books)))
        assertEquals(
            "a load that belongs to the shelf the user just left is never painted under the new one",
            emptyList<ShelfBook>(),
            shelfBooksFor(2L, ShelfBooksLoad(1L, books)),
        )
        assertEquals("nothing loaded yet", emptyList<ShelfBook>(), shelfBooksFor(1L, null))
        assertEquals("no active shelf", emptyList<ShelfBook>(), shelfBooksFor(null, ShelfBooksLoad(1L, books)))
    }

    @Test
    fun `the picker offers the library's books that are not already on the shelf, in library order`() {
        val library = listOf(book("c"), book("a"), book("d"), book("b"))
        val onShelf = listOf(shelfBook("a"), shelfBook("d"))

        val candidates = pickableBooks(library, onShelf)

        assertEquals(
            "already-shelved books are not offered again, and the library's order is kept",
            listOf("c", "b"),
            candidates.map { it.id },
        )
    }

    @Test
    fun `the picker keeps a duplicate library row from appearing twice`() {
        val library = listOf(book("a"), book("a"), book("b"))

        assertEquals(listOf("a", "b"), pickableBooks(library, emptyList()).map { it.id })
    }

    @Test
    fun `the picker follows the library's own visibility and offers unsupported files too`() {
        // S3: a shelf lists the same books Library considers visible. Library lists an unsupported file
        // with a warning instead of hiding it, so the picker offers it the same way (it stays unreadable
        // until the reader refuses it, exactly like the library card).
        val library = listOf(book("ok"), book("broken", supported = false))

        assertEquals(listOf("ok", "broken"), pickableBooks(library, emptyList()).map { it.id })
    }

    @Test
    fun `a checkbox tap selects and deselects one book`() {
        val selected = setOf("a", "b")

        assertEquals(setOf("a", "b", "c"), toggleBookPick(selected, "c"))
        assertEquals(setOf("a"), toggleBookPick(selected, "b"))
        assertEquals(setOf("x"), toggleBookPick(emptySet(), "x"))
    }

    @Test
    fun `adding commits only the selected books that are still candidates, in candidate order`() {
        val candidates = listOf(book("a"), book("b"), book("c"))

        val additions = pickedBooksForAdd(candidates, selectedBookIds = setOf("c", "a", "gone"))

        assertEquals(
            "a stale id (a book already added or deleted meanwhile) is never re-added",
            listOf("a", "c"),
            additions.map { it.id },
        )
        assertTrue("nothing selected adds nothing", pickedBooksForAdd(candidates, emptySet()).isEmpty())
    }

    @Test
    fun `flipping a book swaps spine and cover`() {
        assertEquals(ShelfDisplayMode.COVER, flippedDisplayMode(ShelfDisplayMode.SPINE))
        assertEquals(ShelfDisplayMode.SPINE, flippedDisplayMode(ShelfDisplayMode.COVER))
    }

    @Test
    fun `the detail sheet resolves the live link so a flip shows without a second copy`() {
        val spine = shelfBook("a", ShelfDisplayMode.SPINE)
        val covered = spine.copy(displayMode = ShelfDisplayMode.COVER)

        assertEquals(spine, shelfBookById(listOf(spine, shelfBook("b")), "a"))
        assertEquals(
            "after the flip the sheet reads the link's new mode back",
            covered,
            shelfBookById(listOf(covered, shelfBook("b")), "a"),
        )
        assertNull(shelfBookById(listOf(spine), "gone"))
    }
}
