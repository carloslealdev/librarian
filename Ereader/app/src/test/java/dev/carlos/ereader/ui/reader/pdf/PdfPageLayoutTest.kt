package dev.carlos.ereader.ui.reader.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the reading-surface geometry the zoom clamp is built on (M3/T3).
 *
 * Why this is separated from the screen: every pan/zoom bound is measured against the page as
 * `ContentScale.Fit` draws it, not against the bitmap's pixel size. Getting that "fitted content"
 * wrong does not crash — it makes a zoomed page stop a few pixels short of its own edge or jump
 * during a pinch, which is nearly impossible to diagnose by poking at a phone. Here it is arithmetic.
 */
class PdfPageLayoutTest {

    @Test
    fun `a portrait page fills the width of a portrait viewport`() {
        // 600x1000 page (0.6 ratio) into a 1080x1920 viewport: width ratio 1.8 is the smaller one,
        // so the page touches both side edges and leaves 120px of letterbox above and below.
        val layout = PdfPageLayout.fit(
            viewportWidth = 1080f,
            viewportHeight = 1920f,
            pageWidth = 600f,
            pageHeight = 1000f,
        )

        assertEquals(1080f, layout.contentWidth, DELTA)
        assertEquals(1800f, layout.contentHeight, DELTA)
    }

    @Test
    fun `a portrait page fills the height of a landscape viewport`() {
        // Same page held sideways: height ratio 1.08 wins, so the letterbox is on the sides.
        val layout = PdfPageLayout.fit(
            viewportWidth = 1920f,
            viewportHeight = 1080f,
            pageWidth = 600f,
            pageHeight = 1000f,
        )

        assertEquals(648f, layout.contentWidth, DELTA)
        assertEquals(1080f, layout.contentHeight, DELTA)
    }

    @Test
    fun `a square page is limited by the smaller viewport dimension`() {
        val layout = PdfPageLayout.fit(
            viewportWidth = 1000f,
            viewportHeight = 2000f,
            pageWidth = 500f,
            pageHeight = 500f,
        )

        assertEquals(1000f, layout.contentWidth, DELTA)
        assertEquals(1000f, layout.contentHeight, DELTA)
    }

    @Test
    fun `a page without a size leaves nothing to zoom instead of crashing`() {
        // A transient measure pass or an empty bitmap must not throw: PRD R6 wants no crash on odd
        // input, and a zero-sized content simply clamps every offset to the center.
        val layout = PdfPageLayout.fit(
            viewportWidth = 1080f,
            viewportHeight = 1920f,
            pageWidth = 0f,
            pageHeight = 0f,
        )

        assertEquals(0f, layout.contentWidth, DELTA)
        assertEquals(0f, layout.contentHeight, DELTA)
    }

    @Test
    fun `a viewport without a size leaves nothing to zoom instead of crashing`() {
        val layout = PdfPageLayout.fit(
            viewportWidth = 0f,
            viewportHeight = 0f,
            pageWidth = 600f,
            pageHeight = 1000f,
        )

        assertEquals(0f, layout.contentWidth, DELTA)
        assertEquals(0f, layout.contentHeight, DELTA)
    }

    private companion object {
        const val DELTA = 0.001f
    }
}
