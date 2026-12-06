package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the reading-mode rule (M4/T2, spec S1: "paginated mode and scroll mode").
 *
 * The toggle is the only thing the EPUB reader lets the user change in v1 (font/size/themes are
 * T5), so the rule that maps it onto Readium's `scroll` flag is worth pinning: a reversed boolean
 * would render a book in the mode the user just left, with no crash and no visible cause.
 */
class EpubReadingModeTest {

    @Test
    fun `paginated is the default reading mode of a book`() {
        // A printed book is paged, and Readium's own default is paginated: starting anywhere else
        // would reflow the text the moment the user opens their first EPUB.
        assertFalse(EpubReadingMode.PAGINATED.isScroll)
    }

    @Test
    fun `scroll mode maps to Readium's scroll preference`() {
        assertTrue(EpubReadingMode.SCROLL.isScroll)
    }

    @Test
    fun `toggling always lands on the other mode`() {
        assertEquals(EpubReadingMode.SCROLL, EpubReadingMode.PAGINATED.toggled())
        assertEquals(EpubReadingMode.PAGINATED, EpubReadingMode.SCROLL.toggled())
    }

    @Test
    fun `toggling twice returns to the original mode`() {
        assertEquals(
            EpubReadingMode.PAGINATED,
            EpubReadingMode.PAGINATED.toggled().toggled(),
        )
    }

    @Test
    fun `the mode persisted as a scroll flag maps back to the same mode`() {
        // M4/T5: the mode now lives in DataStore as the plain `scroll` flag Readium itself uses, so
        // this round trip is what a reopened book (and a changed setting) actually goes through.
        assertEquals(EpubReadingMode.SCROLL, EpubReadingMode.fromScroll(isScroll = true))
        assertEquals(EpubReadingMode.PAGINATED, EpubReadingMode.fromScroll(isScroll = false))
        assertEquals(EpubReadingMode.PAGINATED, EpubReadingMode.fromScroll(EpubReadingMode.PAGINATED.isScroll))
        assertEquals(EpubReadingMode.SCROLL, EpubReadingMode.fromScroll(EpubReadingMode.SCROLL.isScroll))
    }
}
