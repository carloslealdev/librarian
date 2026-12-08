package dev.carlos.ereader.ui.library

import dev.carlos.ereader.data.ReadingStatus
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the library search (M6/T8, S8/R8 "Search by title/author in library").
 *
 * The rule is deliberately small and boring: a book matches when its **title** or its **author**
 * contains the query, case-insensitively, and everything matches an empty (or blank) query. It is
 * substring search, not fuzzy search — no diacritic folding, no token scoring, no typo tolerance — and
 * these tests pin exactly that, including the cases the rule has to survive: a book the extractor could
 * not give an author, and a query that has to compose with the R7 filters instead of replacing them.
 *
 * Everything goes through the public surface — [LibraryUiState.visibleBooks] for the pipeline and
 * `matchesSearchQuery` for the rule itself — because a matcher that was correct but never reached the
 * list would keep a private test green while the library still showed unfiltered books.
 */
class LibrarySearchTest {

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

    private val dune = book(
        id = "dune",
        title = "Dune",
        author = "Frank Herbert",
        format = BookFormat.EPUB,
        progressPercent = 40,
        lastOpenedEpochDay = 20_261_200L,
    )

    private val messiah = book(
        id = "messiah",
        title = "Dune Messiah",
        author = "Frank Herbert",
        format = BookFormat.PDF,
        // 96% + a session = the effective status is FINISHED (S9), no manual override involved.
        progressPercent = 96,
        lastOpenedEpochDay = 20_261_190L,
    )

    /** A book the extractor could not give an author: blank, which the model uses for "no author". */
    private val cookbook = book(id = "cookbook", title = "Anonymous Cookbook", author = "")

    private val library = listOf(dune, messiah, cookbook)

    private fun visibleIds(
        query: String,
        books: List<Book> = library,
        filters: LibraryFilters = LibraryFilters(),
        sort: LibrarySort = LibrarySort.TITLE,
        overrides: Map<String, ReadingStatus> = emptyMap(),
    ): List<String> = LibraryUiState(books = books, readingStatusOverrides = overrides)
        .visibleBooks(sort, filters, query)
        .map { it.id }

    @Test
    fun `an empty query matches every book`() {
        assertEquals(listOf("cookbook", "dune", "messiah"), visibleIds(""))
        assertTrue(matchesSearchQuery(title = "Dune", author = "Frank Herbert", query = ""))
    }

    @Test
    fun `a blank query matches every book`() {
        // Spaces are what a user produces by tapping the space bar in an empty field; they are not a
        // search for a space, which no title would contain.
        assertEquals(listOf("cookbook", "dune", "messiah"), visibleIds("   "))
        assertTrue(matchesSearchQuery(title = "Dune", author = "Frank Herbert", query = "\t "))
    }

    @Test
    fun `the title matches case-insensitively`() {
        assertEquals(listOf("dune", "messiah"), visibleIds("dune"))
        assertEquals(listOf("dune", "messiah"), visibleIds("DUNE"))
        assertEquals(listOf("cookbook"), visibleIds("cOoKbOoK"))
    }

    @Test
    fun `the author matches case-insensitively`() {
        assertEquals(listOf("dune", "messiah"), visibleIds("herbert"))
        assertEquals(listOf("dune", "messiah"), visibleIds("HERBERT"))
    }

    @Test
    fun `a substring anywhere in the text matches`() {
        // Substring, not prefix: "erbe" sits in the middle of "Herbert".
        assertEquals(listOf("dune", "messiah"), visibleIds("erbe"))
        assertEquals(listOf("messiah"), visibleIds("essi"))
    }

    @Test
    fun `a book matching both title and author appears once`() {
        val both = book(id = "both", title = "Dune", author = "Dune Press")

        assertEquals(listOf("both"), visibleIds(query = "dune", books = listOf(both)))
    }

    @Test
    fun `a book with no author simply fails the author side`() {
        // Blank author, real title match: still found through the title.
        assertEquals(listOf("cookbook"), visibleIds("anonymous"))
        // Blank author, query that only the author could have matched: the book is out, no crash.
        assertEquals(emptyList<String>(), visibleIds("herbert", books = listOf(cookbook)))
    }

    @Test
    fun `a null author never crashes the rule and matches nothing on the author side`() {
        assertFalse(matchesSearchQuery(title = "Anonymous Cookbook", author = null, query = "herbert"))
        assertTrue(matchesSearchQuery(title = "Anonymous Cookbook", author = null, query = "cook"))
        assertTrue("a blank query matches even a book with no author", matchesSearchQuery("X", null, " "))
    }

    @Test
    fun `the query is trimmed, so a trailing space while typing still matches`() {
        // "Dune " is what the field holds one keystroke before "Dune M"; matching nothing there would
        // read as the search being broken mid-word.
        assertEquals(listOf("dune", "messiah"), visibleIds("dune "))
        assertEquals(listOf("dune", "messiah"), visibleIds("  herbert  "))
    }

    @Test
    fun `case is the only folding - diacritics are not`() {
        // Documented limitation, pinned so nobody assumes otherwise: "cafe" does not find "Café".
        assertFalse(matchesSearchQuery(title = "Café Society", author = "Ana", query = "cafe"))
        assertTrue(matchesSearchQuery(title = "Café Society", author = "Ana", query = "café"))
        assertTrue(matchesSearchQuery(title = "Café Society", author = "Ana", query = "CAFÉ"))
    }

    @Test
    fun `a book must pass the search AND the filters`() {
        // Search ∩ format: only the PDF of the two "Dune" books survives.
        assertEquals(
            listOf("messiah"),
            visibleIds("dune", filters = LibraryFilters(formats = setOf(BookFormat.PDF))),
        )
        // Search ∩ status: only the finished one (96%, derived — S9) survives.
        assertEquals(
            listOf("messiah"),
            visibleIds("herbert", filters = LibraryFilters(statuses = setOf(ReadingStatus.FINISHED))),
        )
        // Search ∩ format ∩ status: EPUB + finished is the reading EPUB, so nothing.
        assertEquals(
            emptyList<String>(),
            visibleIds(
                "herbert",
                filters = LibraryFilters(
                    formats = setOf(BookFormat.EPUB),
                    statuses = setOf(ReadingStatus.FINISHED),
                ),
            ),
        )
    }

    @Test
    fun `the result is still sorted by the chosen order`() {
        val books = listOf(
            book(id = "zebra", title = "Zebra Dune", author = "Ana"),
            book(id = "alpha", title = "Alpha Dune", author = "Zoe"),
        )

        assertEquals(listOf("alpha", "zebra"), visibleIds("dune", books = books, sort = LibrarySort.TITLE))
        assertEquals(listOf("zebra", "alpha"), visibleIds("dune", books = books, sort = LibrarySort.AUTHOR))
    }

    @Test
    fun `the default query leaves the sort and filter result unchanged`() {
        // PRESERVE (M6/T7): every existing caller passes two arguments, and an absent query must mean
        // exactly what the library meant before search existed.
        val state = LibraryUiState(books = library)

        assertEquals(
            state.visibleBooks(LibrarySort.TITLE, LibraryFilters()),
            state.visibleBooks(LibrarySort.TITLE, LibraryFilters(), query = ""),
        )
        assertEquals(
            listOf("messiah"),
            state.visibleBooks(LibrarySort.TITLE, LibraryFilters(formats = setOf(BookFormat.PDF)), "")
                .map { it.id },
        )
    }
}
