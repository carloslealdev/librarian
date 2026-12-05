package dev.carlos.ereader.ui.reader.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the pure page-index helpers of the reader (M3/T2).
 *
 * Why these are separated from the renderer: the renderer needs Android (PdfRenderer, Bitmap), so
 * clamping and the "3 / 120" label live in a pure object that can be tested on the JVM.
 */
class PdfPageRangeTest {

    @Test
    fun `an in-range page index is kept unchanged`() {
        assertEquals(2, PdfPageRange.clamp(pageIndex = 2, pageCount = 5))
    }

    @Test
    fun `the first page is kept`() {
        assertEquals(0, PdfPageRange.clamp(pageIndex = 0, pageCount = 5))
    }

    @Test
    fun `a negative page index falls back to the first page`() {
        assertEquals(0, PdfPageRange.clamp(pageIndex = -3, pageCount = 5))
    }

    @Test
    fun `a page index past the end falls back to the last page`() {
        assertEquals(4, PdfPageRange.clamp(pageIndex = 9, pageCount = 5))
    }

    @Test
    fun `an empty document has no page to hand to PdfRenderer`() {
        // PdfRenderer.openPage() would throw for any index here; page 0 is the only sane value
        // the caller may even attempt, and the reader shows its error state instead.
        assertEquals(0, PdfPageRange.clamp(pageIndex = 3, pageCount = 0))
    }

    @Test
    fun `the page label counts from one and uses spaces around the slash`() {
        assertEquals("1 / 120", PdfPageRange.label(currentPage = 0, pageCount = 120))
        assertEquals("3 / 120", PdfPageRange.label(currentPage = 2, pageCount = 120))
        assertEquals("120 / 120", PdfPageRange.label(currentPage = 119, pageCount = 120))
    }

    @Test
    fun `the page label of a document without pages does not claim a page exists`() {
        assertEquals("", PdfPageRange.label(currentPage = 0, pageCount = 0))
    }
}
