package dev.carlos.ereader.ui.library

import dev.carlos.ereader.data.ReadingStatus
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * "Continue reading" (PRD R4) after the M6/T9 follow-up: it offers the supported book whose **effective**
 * status (S9: a manual choice wins, otherwise never opened → to-read, ≥95% → finished, else reading) is
 * [ReadingStatus.READING].
 *
 * WHY this replaced the old `progressPercent in 1..99` rule: T9's verification found the two rules could
 * disagree in public — a book at 95–99% has "Finished" on its card and was still being offered as the
 * book to continue. Two answers about the same book, side by side on the same screen, is the bug; the
 * card's answer is the one the user decided on, so the entry point now reads it instead of inventing a
 * second range.
 */
class LibraryContinueReadingTest {

    private fun book(
        id: String,
        progressPercent: Int,
        lastOpenedEpochDay: Long? = null,
    ) = Book(
        id = id,
        title = id,
        author = "Someone",
        language = "English",
        format = BookFormat.EPUB,
        fileSizeLabel = "1.0 MB",
        progressPercent = progressPercent,
        lastOpenedEpochDay = lastOpenedEpochDay,
    )

    private fun continueReading(
        books: List<Book>,
        overrides: Map<String, ReadingStatus> = emptyMap(),
    ): String? = LibraryUiState(books = books, readingStatusOverrides = overrides).continueReading?.id

    @Test
    fun `a book whose badge reads finished is never offered as the book to continue`() {
        val books = listOf(
            // 97% is "Finished" on the card (S9) but used to pass the old 1..99 range, which is exactly
            // the contradiction this test pins.
            book(id = "almost-done", progressPercent = 97, lastOpenedEpochDay = 20_261_204L),
            book(id = "in-the-middle", progressPercent = 60, lastOpenedEpochDay = 20_261_150L),
        )

        assertEquals("in-the-middle", continueReading(books))
    }

    @Test
    fun `a book marked finished by hand drops out of continue reading`() {
        val books = listOf(
            book(id = "marked-done", progressPercent = 40, lastOpenedEpochDay = 20_261_204L),
            book(id = "still-reading", progressPercent = 55, lastOpenedEpochDay = 20_261_150L),
        )

        assertEquals(
            "still-reading",
            continueReading(books, overrides = mapOf("marked-done" to ReadingStatus.FINISHED)),
        )
    }

    @Test
    fun `a book marked reading by hand is offered even when it has no progress yet`() {
        // The manual choice is the user's word on the subject, so it can promote a book the derivation
        // would report as "to read" (never opened, 0%).
        val books = listOf(book(id = "just-started", progressPercent = 0, lastOpenedEpochDay = null))

        assertEquals(
            "just-started",
            continueReading(books, overrides = mapOf("just-started" to ReadingStatus.READING)),
        )
    }

    @Test
    fun `a finished book leaves no continue reading entry at all`() {
        val books = listOf(
            book(id = "done", progressPercent = 100, lastOpenedEpochDay = 20_261_204L),
            book(id = "untouched", progressPercent = 0, lastOpenedEpochDay = null),
        )

        assertNull(continueReading(books))
    }

    @Test
    fun `an unsupported book is never offered even when it is marked reading`() {
        val unsupported = book(id = "drm", progressPercent = 30, lastOpenedEpochDay = 20_261_204L)
            .copy(supported = false)

        assertNull(
            continueReading(
                listOf(unsupported),
                overrides = mapOf("drm" to ReadingStatus.READING),
            ),
        )
    }
}
