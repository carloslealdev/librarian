package dev.carlos.ereader.ui.reader.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the reading-position rules (M3/T4, S2/R13).
 *
 * These rules are the ones that fail *silently*: a resume that starts one page off, a progress bar
 * that never reaches 100% or a slider that jumps to a page the user did not pick all look like
 * "the reader forgot my place". Both README-level promises of the milestone are pinned here.
 */
class PdfReadingPositionTest {

    // --- resume (S2: "reopen = resume exactly") ---

    @Test
    fun `a first open with no stored page starts at the first page`() {
        assertEquals(0, PdfReadingPosition.resumePage(lastPage = 0, pageCount = 120))
    }

    @Test
    fun `a stored page inside the document is resumed exactly`() {
        assertEquals(57, PdfReadingPosition.resumePage(lastPage = 57, pageCount = 120))
    }

    @Test
    fun `the last page of the document is a valid resume point`() {
        assertEquals(119, PdfReadingPosition.resumePage(lastPage = 119, pageCount = 120))
    }

    @Test
    fun `a stored page past the end of a shrunken file falls back to its last page`() {
        // The user replaced the file with a shorter edition, or a rescan picked up a degraded copy:
        // reopening must land on the last existing page, not crash inside PdfRenderer.openPage.
        assertEquals(9, PdfReadingPosition.resumePage(lastPage = 300, pageCount = 10))
    }

    @Test
    fun `a negative stored page falls back to the first page`() {
        assertEquals(0, PdfReadingPosition.resumePage(lastPage = -5, pageCount = 10))
    }

    @Test
    fun `a document without pages resumes at zero instead of a page that does not exist`() {
        assertEquals(0, PdfReadingPosition.resumePage(lastPage = 7, pageCount = 0))
    }

    // --- persisted progress (derived from the resume page) ---

    @Test
    fun `progress is measured on the page being read, counting from one`() {
        assertEquals(25, PdfReadingPosition.progressPercent(pageIndex = 0, pageCount = 4))
        assertEquals(50, PdfReadingPosition.progressPercent(pageIndex = 1, pageCount = 4))
        assertEquals(75, PdfReadingPosition.progressPercent(pageIndex = 2, pageCount = 4))
    }

    @Test
    fun `the last page is always exactly one hundred percent so a finished book leaves the list`() {
        assertEquals(100, PdfReadingPosition.progressPercent(pageIndex = 3, pageCount = 4))
        assertEquals(100, PdfReadingPosition.progressPercent(pageIndex = 0, pageCount = 1))
        assertEquals(100, PdfReadingPosition.progressPercent(pageIndex = 419, pageCount = 420))
    }

    @Test
    fun `an opened book never reads as zero percent`() {
        // 1 page of 1000 is 0.1%, which truncates to 0 — a book the user *is reading* must still be
        // progress 1, otherwise "Continue reading" (1..99) would ignore long books forever.
        assertEquals(1, PdfReadingPosition.progressPercent(pageIndex = 0, pageCount = 1000))
        assertEquals(1, PdfReadingPosition.progressPercent(pageIndex = 2, pageCount = 1000))
    }

    @Test
    fun `a third of the way through rounds to the nearest percent`() {
        assertEquals(33, PdfReadingPosition.progressPercent(pageIndex = 0, pageCount = 3))
        assertEquals(67, PdfReadingPosition.progressPercent(pageIndex = 1, pageCount = 3))
    }

    @Test
    fun `progress stays inside one to one hundred for out of range pages`() {
        // An index past the end is the last page (100%), an index before the start is the first
        // page — which is 10% of a 10-page document, not 0%: the book is open, not untouched.
        assertEquals(100, PdfReadingPosition.progressPercent(pageIndex = 999, pageCount = 10))
        assertEquals(10, PdfReadingPosition.progressPercent(pageIndex = -3, pageCount = 10))
    }

    @Test
    fun `a document without pages has no progress`() {
        assertEquals(0, PdfReadingPosition.progressPercent(pageIndex = 0, pageCount = 0))
        assertEquals(0, PdfReadingPosition.progressPercent(pageIndex = 5, pageCount = -1))
    }

    // --- slider mapping (R15 progress slider, PDF flavor) ---

    @Test
    fun `the slider position of a page is the page itself`() {
        assertEquals(0f, PdfReadingPosition.sliderValue(pageIndex = 0, pageCount = 5), 0f)
        assertEquals(3f, PdfReadingPosition.sliderValue(pageIndex = 3, pageCount = 5), 0f)
        assertEquals(4f, PdfReadingPosition.sliderValue(pageIndex = 4, pageCount = 5), 0f)
    }

    @Test
    fun `the slider position is clamped to the document`() {
        assertEquals(4f, PdfReadingPosition.sliderValue(pageIndex = 99, pageCount = 5), 0f)
        assertEquals(0f, PdfReadingPosition.sliderValue(pageIndex = -2, pageCount = 5), 0f)
        assertEquals(0f, PdfReadingPosition.sliderValue(pageIndex = 3, pageCount = 0), 0f)
    }

    @Test
    fun `a dragged slider selects the nearest page`() {
        assertEquals(2, PdfReadingPosition.pageFromSlider(value = 2.2f, pageCount = 5))
        assertEquals(3, PdfReadingPosition.pageFromSlider(value = 2.8f, pageCount = 5))
    }

    @Test
    fun `a dragged slider never selects a page outside the document`() {
        assertEquals(4, PdfReadingPosition.pageFromSlider(value = 42f, pageCount = 5))
        assertEquals(0, PdfReadingPosition.pageFromSlider(value = -7f, pageCount = 5))
        // roundToInt() rejects NaN, and a cancelled drag is not allowed to crash the reader.
        assertEquals(0, PdfReadingPosition.pageFromSlider(value = Float.NaN, pageCount = 5))
        assertEquals(0, PdfReadingPosition.pageFromSlider(value = 2f, pageCount = 0))
    }

    @Test
    fun `slider and resume agree on the same page`() {
        // Round-trip: the slider is the only way to choose a resume page by hand, so a page it can
        // reach must be a page the reader resumes on unchanged.
        val pageCount = 120
        for (page in listOf(0, 1, 59, 118, 119)) {
            val fromSlider = PdfReadingPosition.pageFromSlider(
                value = PdfReadingPosition.sliderValue(page, pageCount),
                pageCount = pageCount,
            )
            assertEquals(page, PdfReadingPosition.resumePage(fromSlider, pageCount))
        }
    }
}
