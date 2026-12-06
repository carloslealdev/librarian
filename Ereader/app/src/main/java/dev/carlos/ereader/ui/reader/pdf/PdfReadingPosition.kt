package dev.carlos.ereader.ui.reader.pdf

import kotlin.math.roundToInt

/**
 * Pure rules of "where the user is in the book" (M3/T4, PRD R13 "reopen = resume exactly").
 *
 * Kept apart from the screen for the same reason as [PdfPageRange]: an off-by-one here does not
 * crash the app, it silently reopens the book on the wrong page, so the rules must be reachable
 * from JVM tests. Resume, persisted progress and the page slider are all decided here.
 */
object PdfReadingPosition {

    /**
     * The page a reading session starts on.
     *
     * [lastPage] is a value stored by an earlier session and may no longer fit the document: the
     * user can replace the file with a shorter edition, and every pre-M3 book carries the column's
     * default (0). Clamping at open time (instead of trusting the stored index) is what turns
     * "resume exactly" into "resume as close as this file allows" rather than a
     * `PdfRenderer.openPage` crash (PRD R6).
     */
    fun resumePage(lastPage: Int, pageCount: Int): Int = PdfPageRange.clamp(lastPage, pageCount)

    /**
     * Reading progress of [pageIndex], in 1..100.
     *
     * Why `page + 1`: the user is *reading* page `page`, so a 4-page document is 25% done on page 0
     * — progress has to be measurable from the first page. Two consequences the library relies on
     * (PRD R4 "Continue reading" selects 1..99):
     * - a book that was opened never reads as 0% (the floor at 1 is deliberate, it is also what
     *   readers such as Kindle show right after opening a book),
     * - the last page is exactly 100%, so a finished book leaves the continue-reading list.
     * A document without pages is 0%: there is nothing to have progressed through.
     */
    fun progressPercent(pageIndex: Int, pageCount: Int): Int {
        if (pageCount <= 0) return 0
        val page = PdfPageRange.clamp(pageIndex, pageCount)
        // Half-up integer rounding, so 1 of 3 pages reads 67% instead of 66%: `(n + d/2) / d`.
        val rounded = ((page + 1).toLong() * 100L + pageCount / 2L) / pageCount
        return rounded.toInt().coerceIn(1, 100)
    }

    /**
     * Slider position for [pageIndex]. The slider's range is exactly `0f..(pageCount - 1)`, one unit
     * per page, because a page — not a percentage — is what the user is choosing.
     */
    fun sliderValue(pageIndex: Int, pageCount: Int): Float =
        if (pageCount <= 0) 0f else PdfPageRange.clamp(pageIndex, pageCount).toFloat()

    /**
     * Page the slider is pointing at: the nearest page, clamped to the document.
     *
     * Rounding (instead of truncating) means the slider picks the page it is visibly closest to,
     * which is how a physical slider feels. `Float.NaN` (a half-initialised slider, or a drag that
     * was cancelled) maps to page 0 instead of throwing: `roundToInt()` rejects NaN outright, and a
     * reader must never crash because of a slider value.
     */
    fun pageFromSlider(value: Float, pageCount: Int): Int = when {
        pageCount <= 0 -> 0
        value.isNaN() -> 0
        else -> PdfPageRange.clamp(value.roundToInt(), pageCount)
    }
}
