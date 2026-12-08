package dev.carlos.ereader.ui.library

import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the four library orders (M6/T7, S7/R7 "Sort: recent, title, author, progress").
 *
 * Everything goes through the public surface — [LibraryUiState.visibleBooks] — instead of poking at a
 * comparator directly: the list the grid and the list layout render is the observable effect, and a
 * comparator that ordered correctly but was never wired into the state would keep a private test green
 * while the library still showed the wrong order.
 */
class LibrarySortTest {

    private fun book(
        id: String,
        title: String,
        author: String = "Someone",
        format: BookFormat = BookFormat.EPUB,
        progressPercent: Int = 0,
        lastOpenedEpochDay: Long? = null,
    ) = Book(
        id = id,
        title = title,
        author = author,
        language = "English",
        format = format,
        fileSizeLabel = "1.0 MB",
        progressPercent = progressPercent,
        lastOpenedEpochDay = lastOpenedEpochDay,
    )

    /** The ids the library would render, in order, for [sort] with no filter selected. */
    private fun visibleIds(sort: LibrarySort, books: List<Book>): List<String> =
        LibraryUiState(books = books).visibleBooks(sort, LibraryFilters()).map { it.id }

    @Test
    fun `recent puts the last opened book first and the never opened books last`() {
        val books = listOf(
            // Never opened twice, and the newest session in the middle of the input on purpose: input
            // order must not leak into the result.
            book(id = "untitled-1", title = "Zzz never opened", lastOpenedEpochDay = null),
            book(id = "oldest", title = "Oldest session", lastOpenedEpochDay = 20_261_101L),
            book(id = "newest", title = "Newest session", lastOpenedEpochDay = 20_261_204L),
            book(id = "middle", title = "Middle session", lastOpenedEpochDay = 20_261_150L),
            book(id = "untitled-2", title = "Aaa never opened", lastOpenedEpochDay = null),
        )

        assertEquals(
            listOf("newest", "middle", "oldest", "untitled-2", "untitled-1"),
            visibleIds(LibrarySort.RECENT, books),
        )
    }

    @Test
    fun `recent breaks a tie by title`() {
        val books = listOf(
            book(id = "zebra", title = "Zebra", lastOpenedEpochDay = 20_261_204L),
            book(id = "apple", title = "apple", lastOpenedEpochDay = 20_261_204L),
        )

        assertEquals(listOf("apple", "zebra"), visibleIds(LibrarySort.RECENT, books))
    }

    @Test
    fun `title sorts case-insensitively across the whole alphabet`() {
        val books = listOf(
            // A plain `sortedBy { it.title }` compares code points, where every capital letter sorts
            // before every lowercase one: "Zebra" would come before "apple". A reader expects the
            // dictionary order instead.
            book(id = "zebra", title = "Zebra"),
            book(id = "apple", title = "apple"),
            book(id = "banana", title = "Banana"),
        )

        assertEquals(listOf("apple", "banana", "zebra"), visibleIds(LibrarySort.TITLE, books))
    }

    @Test
    fun `author sorts case-insensitively and puts books without an author last`() {
        val books = listOf(
            book(id = "anonymous", title = "Aaa first title", author = ""),
            book(id = "borges", title = "El Aleph", author = "borges"),
            book(id = "austen", title = "Emma", author = "Austen"),
            book(id = "blank", title = "No author at all", author = "   "),
        )

        assertEquals(
            listOf("austen", "borges", "anonymous", "blank"),
            visibleIds(LibrarySort.AUTHOR, books),
        )
    }

    @Test
    fun `author breaks a tie by title`() {
        val books = listOf(
            book(id = "second", title = "Second book", author = "Martin Fowler"),
            book(id = "first", title = "First book", author = "Martin Fowler"),
        )

        assertEquals(listOf("first", "second"), visibleIds(LibrarySort.AUTHOR, books))
    }

    @Test
    fun `progress sorts from zero to a hundred, the order of the reading journey`() {
        val books = listOf(
            book(id = "finished", title = "Finished", progressPercent = 100),
            book(id = "untouched", title = "Untouched", progressPercent = 0),
            book(id = "half", title = "Half", progressPercent = 50),
        )

        assertEquals(
            listOf("untouched", "half", "finished"),
            visibleIds(LibrarySort.PROGRESS, books),
        )
    }

    @Test
    fun `progress breaks a tie by title`() {
        val books = listOf(
            book(id = "zebra", title = "Zebra", progressPercent = 40),
            book(id = "apple", title = "apple", progressPercent = 40),
        )

        assertEquals(listOf("apple", "zebra"), visibleIds(LibrarySort.PROGRESS, books))
    }
}
