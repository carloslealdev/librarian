package dev.carlos.ereader.ui.library

import dev.carlos.ereader.data.ReadingStatus
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the library filters (M6/T7, S7/R7 "Filter: format, status").
 *
 * The status half is the important one: S9 decided that the status is a *hybrid* (a manual choice wins,
 * otherwise it is derived from the progress), so the filter has to match the label the card shows. A
 * filter reading `progressPercent` directly would disagree with a hand-marked book, and it would grow a
 * second copy of the 95% threshold — the exact thing the T9 tripwire forbids.
 */
class LibraryFilterTest {

    private fun book(
        id: String,
        title: String = id,
        format: BookFormat = BookFormat.EPUB,
        progressPercent: Int = 0,
        lastOpenedEpochDay: Long? = null,
    ) = Book(
        id = id,
        title = title,
        author = "Someone",
        language = "English",
        format = format,
        fileSizeLabel = "1.0 MB",
        progressPercent = progressPercent,
        lastOpenedEpochDay = lastOpenedEpochDay,
    )

    private fun visibleIds(
        books: List<Book>,
        filters: LibraryFilters,
        overrides: Map<String, ReadingStatus> = emptyMap(),
    ): List<String> = LibraryUiState(books = books, readingStatusOverrides = overrides)
        .visibleBooks(LibrarySort.TITLE, filters)
        .map { it.id }

    private val library = listOf(
        book(id = "epub-reading", format = BookFormat.EPUB, progressPercent = 40, lastOpenedEpochDay = 20_261_200L),
        book(id = "pdf-to-read", format = BookFormat.PDF),
        book(id = "epub-finished", format = BookFormat.EPUB, progressPercent = 96, lastOpenedEpochDay = 20_261_190L),
    )

    @Test
    fun `an empty selection filters nothing`() {
        val filters = LibraryFilters()

        assertTrue("no chip selected means no filter", filters.isEmpty)
        assertEquals(
            listOf("epub-finished", "epub-reading", "pdf-to-read"),
            visibleIds(library, filters),
        )
    }

    @Test
    fun `format narrows the library to the selected formats`() {
        val epubOnly = LibraryFilters(formats = setOf(BookFormat.EPUB))
        val pdfOnly = LibraryFilters(formats = setOf(BookFormat.PDF))
        val both = LibraryFilters(formats = setOf(BookFormat.EPUB, BookFormat.PDF))

        assertFalse(epubOnly.isEmpty)
        assertEquals(listOf("epub-finished", "epub-reading"), visibleIds(library, epubOnly))
        assertEquals(listOf("pdf-to-read"), visibleIds(library, pdfOnly))
        assertEquals(listOf("epub-finished", "epub-reading", "pdf-to-read"), visibleIds(library, both))
    }

    @Test
    fun `status narrows the library to the effective status of each book`() {
        val reading = LibraryFilters(statuses = setOf(ReadingStatus.READING))
        val toRead = LibraryFilters(statuses = setOf(ReadingStatus.TO_READ))
        val finished = LibraryFilters(statuses = setOf(ReadingStatus.FINISHED))

        assertEquals(listOf("epub-reading"), visibleIds(library, reading))
        assertEquals(listOf("pdf-to-read"), visibleIds(library, toRead))
        assertEquals(listOf("epub-finished"), visibleIds(library, finished))
    }

    @Test
    fun `the status filter follows a manual override instead of the progress`() {
        // A book 40% read that the user marked "finished" must answer the Finished chip and drop out of
        // Reading: the filter matches the label the card shows, not the raw percentage.
        val overrides = mapOf("epub-reading" to ReadingStatus.FINISHED)

        assertEquals(
            listOf("epub-finished", "epub-reading"),
            visibleIds(library, LibraryFilters(statuses = setOf(ReadingStatus.FINISHED)), overrides),
        )
        assertEquals(
            emptyList<String>(),
            visibleIds(library, LibraryFilters(statuses = setOf(ReadingStatus.READING)), overrides),
        )
        assertEquals(
            listOf("pdf-to-read"),
            visibleIds(library, LibraryFilters(statuses = setOf(ReadingStatus.TO_READ)), overrides),
        )
    }

    @Test
    fun `both chip groups must match, so the groups combine with and`() {
        val filters = LibraryFilters(
            formats = setOf(BookFormat.EPUB),
            statuses = setOf(ReadingStatus.READING),
        )

        assertEquals(listOf("epub-reading"), visibleIds(library, filters))
    }

    @Test
    fun `toggling a chip selects it and toggling it again clears it`() {
        val once = LibraryFilters()
            .toggleFormat(BookFormat.PDF)
            .toggleStatus(ReadingStatus.FINISHED)

        assertEquals(LibraryFilters(formats = setOf(BookFormat.PDF), statuses = setOf(ReadingStatus.FINISHED)), once)

        val twice = once
            .toggleFormat(BookFormat.PDF)
            .toggleStatus(ReadingStatus.FINISHED)

        assertEquals(LibraryFilters(), twice)
        assertTrue("clearing every chip leaves no filter behind", twice.isEmpty)
    }
}
