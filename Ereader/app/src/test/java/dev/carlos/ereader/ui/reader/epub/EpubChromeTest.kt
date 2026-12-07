package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the reading-chrome rules (M6/T1, spec S1: "EPUB reader chrome: tap-to-toggle like
 * the PDF reader").
 *
 * Chrome = the top bar + the progress slider, the same pair the PDF reader hides on tap. The rules
 * live here (no Compose) because they are the part the app can get wrong on its own: a slider that
 * survives a hidden bar, or a toggle that does not flip, is a silent UX bug with no crash and no
 * visible cause. The tap *routing* itself is Readium's (see [EpubChromeTapListenerTest]).
 */
class EpubChromeTest {

    @Test
    fun `chrome starts visible like the PDF reader`() {
        assertTrue(EpubChrome.STARTS_VISIBLE)
    }

    @Test
    fun `each tap toggles the chrome both ways`() {
        assertEquals(false, EpubChrome.toggle(true))
        assertEquals(true, EpubChrome.toggle(false))
    }

    @Test
    fun `the progress slider is chrome and disappears with it`() {
        assertEquals(0.5f, EpubChrome.sliderValue(chromeVisible = true, position = 0.5f))
        assertNull(EpubChrome.sliderValue(chromeVisible = false, position = 0.5f))
    }

    @Test
    fun `the slider needs a position even with the chrome visible`() {
        assertNull(EpubChrome.sliderValue(chromeVisible = true, position = null))
        assertNull(EpubChrome.sliderValue(chromeVisible = false, position = null))
    }
}
