package dev.carlos.ereader.ui.reader.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the zoom/pan math of the reader (M3/T3, PRD R12 "zoom, pan").
 *
 * Why the math is a pure class instead of a gesture block full of `mutableStateOf`: pinching and
 * dragging are hard to *assert* (they need a screen), but the interesting rules — how far the page
 * may be magnified, where it stops when dragged into a corner, when it counts as zoomed for the
 * pager — are plain arithmetic. Keeping them here means the screen only wires gestures to these
 * functions and the rules themselves are verified on every build.
 *
 * The default geometry below is deliberately artificial so that both axes have slack at 2x:
 * a 800x1200 content inside a 1000x2000 viewport, i.e. 300px of horizontal travel and 200px of
 * vertical travel once magnified twice.
 */
class PdfZoomStateTest {

    private val layout = PdfPageLayout(
        viewportWidth = 1000f,
        viewportHeight = 2000f,
        contentWidth = 800f,
        contentHeight = 1200f,
    )

    @Test
    fun `a fresh reader state is 1x and centered`() {
        val state = PdfZoomState.Identity

        assertEquals(1f, state.scale, DELTA)
        assertEquals(0f, state.offsetX, DELTA)
        assertEquals(0f, state.offsetY, DELTA)
        assertFalse(state.isZoomed)
    }

    @Test
    fun `zooming in is clamped to the maximum of 5x`() {
        // One absurd pinch frame (a fast two-finger spread can report a huge factor) must land on
        // the limit, not on a page magnified into a single letter.
        val state = PdfZoomState.Identity.transformed(
            zoomChange = 100f,
            panX = 0f,
            panY = 0f,
            focusX = 500f,
            focusY = 1000f,
            layout = layout,
        )

        assertEquals(PdfZoomState.MAX_SCALE, state.scale, DELTA)
    }

    @Test
    fun `zooming out is clamped to the minimum of 1x`() {
        // Below 1x "the whole page fits" would turn into empty paper around a smaller page, with no
        // reading benefit, so the floor is where the page already fills the viewport.
        val state = PdfZoomState(scale = 2f).transformed(
            zoomChange = 0.01f,
            panX = 0f,
            panY = 0f,
            focusX = 500f,
            focusY = 1000f,
            layout = layout,
        )

        assertEquals(PdfZoomState.MIN_SCALE, state.scale, DELTA)
    }

    @Test
    fun `zooming in at the viewport center keeps the page centered`() {
        val state = PdfZoomState.Identity.transformed(
            zoomChange = 2f,
            panX = 0f,
            panY = 0f,
            focusX = 500f,
            focusY = 1000f,
            layout = layout,
        )

        assertEquals(2f, state.scale, DELTA)
        assertEquals(0f, state.offsetX, DELTA)
        assertEquals(0f, state.offsetY, DELTA)
    }

    @Test
    fun `a pinch keeps the content point under the fingers under the fingers`() {
        // Pinching off-center is the common case (the user spreads around the text they want to
        // read). If the page did not compensate, the text would slide away from the fingers and the
        // gesture would feel broken. Offsets are relative to the centered position, so the content
        // point under the focus is (focus - center - offset) / scale.
        val focusX = 750f
        val focusY = 1000f
        val state = PdfZoomState.Identity.transformed(
            zoomChange = 2f,
            panX = 0f,
            panY = 0f,
            focusX = focusX,
            focusY = focusY,
            layout = layout,
        )

        val before = (focusX - layout.viewportWidth / 2f - 0f) / 1f
        val after = (focusX - layout.viewportWidth / 2f - state.offsetX) / state.scale
        assertEquals(before, after, DELTA)
        // ... and the concrete value that compensation produces, unclamped (|250| < 300).
        assertEquals(-250f, state.offsetX, DELTA)
    }

    @Test
    fun `a double tap zooms to 2x around the tap point`() {
        val state = PdfZoomState.Identity.doubleTapped(focusX = 750f, focusY = 1000f, layout = layout)

        assertEquals(PdfZoomState.DOUBLE_TAP_SCALE, state.scale, DELTA)
        assertEquals(-250f, state.offsetX, DELTA)
        assertTrue(state.isZoomed)
    }

    @Test
    fun `a double tap while zoomed goes back to 1x and recenters`() {
        val zoomed = PdfZoomState(scale = 2f, offsetX = 300f, offsetY = 200f)

        val state = zoomed.doubleTapped(focusX = 100f, focusY = 1800f, layout = layout)

        assertEquals(1f, state.scale, DELTA)
        assertEquals(0f, state.offsetX, DELTA)
        assertEquals(0f, state.offsetY, DELTA)
        assertFalse(state.isZoomed)
    }

    @Test
    fun `panning at 1x cannot move the page`() {
        // At 1x the pager owns horizontal drags (that is how pages are turned). Even if a pan reaches
        // this function, the page has no slack to move into, so it must stay put.
        val state = PdfZoomState.Identity
            .panned(dx = 500f, dy = -500f, layout = layout)

        assertEquals(0f, state.offsetX, DELTA)
        assertEquals(0f, state.offsetY, DELTA)
    }

    @Test
    fun `panning right stops with the left edge of the page at the viewport edge`() {
        // 800px content at 2x is 1600px wide in a 1000px viewport: 300px of travel each way.
        val state = PdfZoomState(scale = 2f).panned(dx = 5000f, dy = 0f, layout = layout)

        assertEquals(300f, state.offsetX, DELTA)
    }

    @Test
    fun `panning left stops with the right edge of the page at the viewport edge`() {
        val state = PdfZoomState(scale = 2f).panned(dx = -5000f, dy = 0f, layout = layout)

        assertEquals(-300f, state.offsetX, DELTA)
    }

    @Test
    fun `panning down stops with the top edge of the page at the viewport edge`() {
        // 1200px content at 2x is 2400px tall in a 2000px viewport: 200px of travel each way.
        val state = PdfZoomState(scale = 2f).panned(dx = 0f, dy = 5000f, layout = layout)

        assertEquals(200f, state.offsetY, DELTA)
    }

    @Test
    fun `panning up stops with the bottom edge of the page at the viewport edge`() {
        val state = PdfZoomState(scale = 2f).panned(dx = 0f, dy = -5000f, layout = layout)

        assertEquals(-200f, state.offsetY, DELTA)
    }

    @Test
    fun `repeated pans past the edge stay at the edge`() {
        // A fling or an impatient drag delivers many frames; the clamp has to hold on every one of
        // them, otherwise the page walks off the screen one frame at a time.
        val state = PdfZoomState(scale = 2f)
            .panned(dx = 400f, dy = 400f, layout = layout)
            .panned(dx = 400f, dy = 400f, layout = layout)
            .panned(dx = 400f, dy = 400f, layout = layout)

        assertEquals(300f, state.offsetX, DELTA)
        assertEquals(200f, state.offsetY, DELTA)
    }

    @Test
    fun `a wide page in a landscape viewport gets its own clamp bounds`() {
        // Same rules, different numbers: nothing in the clamp may be tuned to a phone-portrait page.
        val wide = PdfPageLayout(
            viewportWidth = 2000f,
            viewportHeight = 1000f,
            contentWidth = 2000f,
            contentHeight = 1000f,
        )

        val state = PdfZoomState(scale = 2f).panned(dx = 5000f, dy = -5000f, layout = wide)

        assertEquals(1000f, state.offsetX, DELTA)
        assertEquals(-500f, state.offsetY, DELTA)
    }

    @Test
    fun `zooming back out recenters a panned page`() {
        val state = PdfZoomState(scale = 2f, offsetX = 300f, offsetY = 200f).transformed(
            zoomChange = 0.5f,
            panX = 0f,
            panY = 0f,
            focusX = 500f,
            focusY = 1000f,
            layout = layout,
        )

        assertEquals(1f, state.scale, DELTA)
        assertEquals(0f, state.offsetX, DELTA)
        assertEquals(0f, state.offsetY, DELTA)
    }

    @Test
    fun `an aborted pinch residue still counts as not zoomed`() {
        // Fingers never lift on exactly 1.0, and a leftover 1.002 would otherwise be enough to lock
        // page turning. The pager asks isZoomed, so the epsilon has to live here.
        assertFalse(PdfZoomState(scale = 1f + PdfZoomState.ZOOM_EPSILON / 2f).isZoomed)
        assertTrue(PdfZoomState(scale = PdfZoomState.MIN_SCALE + PdfZoomState.ZOOM_EPSILON * 2f).isZoomed)
    }

    @Test
    fun `reset returns to the resting state from any zoom`() {
        val state = PdfZoomState(scale = 4f, offsetX = -120f, offsetY = 90f).reset()

        assertEquals(1f, state.scale, DELTA)
        assertEquals(0f, state.offsetX, DELTA)
        assertEquals(0f, state.offsetY, DELTA)
    }

    private companion object {
        const val DELTA = 0.001f
    }
}
