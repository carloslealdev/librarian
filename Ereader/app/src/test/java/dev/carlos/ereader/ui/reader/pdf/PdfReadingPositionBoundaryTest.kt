package dev.carlos.ereader.ui.reader.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Boundary cases of [PdfReadingPosition] (M3/T4, S2/R13) that the main suite does not reach.
 *
 * Why a second file: the main test pins the everyday rules, but the values that break a reader are
 * the degenerate ones — a slider that reports `Infinity` after a cancelled drag, a stored page from a
 * longer edition of the file, and the exact halves where a rounding rule shows its sign. None of
 * these crash the tests if they go wrong; they reopen the book on the wrong page, so they are pinned
 * explicitly. Nothing here repeats what `PdfReadingPositionTest` already asserts.
 */
class PdfReadingPositionBoundaryTest {

    // --- slider values a half-initialised or cancelled drag can produce ---

    @Test
    fun `an infinite slider value is clamped to the document instead of overflowing`() {
        // `roundToInt()` maps ±Infinity to Int.MIN/MAX_VALUE, so the clamp right after it is the
        // only thing between a pathological gesture and an openPage() crash (PRD R6).
        assertEquals(4, PdfReadingPosition.pageFromSlider(Float.POSITIVE_INFINITY, pageCount = 5))
        assertEquals(0, PdfReadingPosition.pageFromSlider(Float.NEGATIVE_INFINITY, pageCount = 5))
        // Same rule for large finite drags: nothing may leave the document.
        assertEquals(4, PdfReadingPosition.pageFromSlider(1e9f, pageCount = 5))
        assertEquals(0, PdfReadingPosition.pageFromSlider(-1e9f, pageCount = 5))
    }

    @Test
    fun `a NaN slider value never selects a page that does not exist`() {
        // NaN is what a cancelled drag and an uninitialised `remember` both look like.
        assertEquals(0, PdfReadingPosition.pageFromSlider(Float.NaN, pageCount = 0))
        assertEquals(0, PdfReadingPosition.pageFromSlider(Float.NaN, pageCount = 1))
    }

    @Test
    fun `the slider of a single page document only ever points at page zero`() {
        assertEquals(0f, PdfReadingPosition.sliderValue(pageIndex = 5, pageCount = 1), 0f)
        assertEquals(0, PdfReadingPosition.pageFromSlider(0.4f, pageCount = 1))
        assertEquals(0, PdfReadingPosition.resumePage(lastPage = 5, pageCount = 1))
    }

    // --- a stored page from a longer edition of the file (shrunken PDF) ---

    @Test
    fun `a stored page one past the end of a shrunken document resumes on its last page`() {
        // The off-by-one that matters: `lastPage == pageCount` is the first *invalid* index, and it is
        // exactly what a file with one page fewer leaves in the row.
        assertEquals(41, PdfReadingPosition.resumePage(lastPage = 42, pageCount = 42))
        assertEquals(41, PdfReadingPosition.resumePage(lastPage = 43, pageCount = 42))
        assertEquals(0, PdfReadingPosition.resumePage(lastPage = Int.MAX_VALUE, pageCount = 1))
    }

    @Test
    fun `a document whose page count is unknown resumes at zero`() {
        assertEquals(0, PdfReadingPosition.resumePage(lastPage = Int.MAX_VALUE, pageCount = 0))
        assertEquals(0, PdfReadingPosition.pageFromSlider(Int.MAX_VALUE.toFloat(), pageCount = 0))
    }

    // --- rounding of the persisted percentage, seen exactly at the halves ---

    @Test
    fun `a percentage landing exactly on a half rounds up`() {
        // 1 of 8 pages is exactly 12.5% and 1 of 40 is exactly 2.5%: half-up keeps them off zero-ish
        // truncation, and the library's "Continue reading" reads the same value the reader wrote.
        assertEquals(13, PdfReadingPosition.progressPercent(pageIndex = 0, pageCount = 8))
        assertEquals(3, PdfReadingPosition.progressPercent(pageIndex = 0, pageCount = 40))
        assertEquals(63, PdfReadingPosition.progressPercent(pageIndex = 4, pageCount = 8))
    }

    @Test
    fun `a percentage away from the half rounds to the nearest, not always up`() {
        // 6.25% must stay 6 (round-half-up is not round-always-up) and 18.75% must reach 19.
        assertEquals(6, PdfReadingPosition.progressPercent(pageIndex = 0, pageCount = 16))
        assertEquals(19, PdfReadingPosition.progressPercent(pageIndex = 2, pageCount = 16))
    }

    @Test
    fun `rounding up can never exceed one hundred percent`() {
        // The half-up step is added before the division, so the last page of a document is the one
        // that would overflow first; the clamp must hold it at exactly 100.
        assertEquals(100, PdfReadingPosition.progressPercent(pageIndex = 99, pageCount = 100))
        assertEquals(100, PdfReadingPosition.progressPercent(pageIndex = 1, pageCount = 2))
        assertEquals(100, PdfReadingPosition.progressPercent(pageIndex = 0, pageCount = 1))
    }
}
