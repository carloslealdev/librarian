package dev.carlos.ereader.ui.reader.spoiler

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the edge-drag gesture math (M5/T2, PRD R22 "Gesture: drag from the bottom edge to
 * raise/lower the filter smoothly").
 *
 * The gesture itself needs a screen; what decides correctness is plain arithmetic: which touches
 * count as bottom-edge starts (and therefore may be claimed instead of passing to the readers),
 * and how a vertical drag distance maps to mask height. "Smoothly" means the height tracks the
 * finger continuously — every pixel maps to `1 / viewportHeight` of fraction, with no quantizing.
 */
class AntiSpoilerDragTest {

    @Test
    fun `dragging up from the bottom edge raises the mask proportionally`() {
        val start = 0.25f

        val raised = AntiSpoilerDrag.drag(startFraction = start, dragDeltaYPx = -500f, viewportHeightPx = 2000)

        assertEquals(0.5f, raised, DELTA)
    }

    @Test
    fun `dragging down lowers the mask and clamps at zero`() {
        val lowered = AntiSpoilerDrag.drag(startFraction = 0.25f, dragDeltaYPx = 1_000f, viewportHeightPx = 2000)

        assertEquals(0f, lowered, DELTA)
    }

    @Test
    fun `dragging up clamps at a full-screen mask`() {
        val raised = AntiSpoilerDrag.drag(startFraction = 0.9f, dragDeltaYPx = -500f, viewportHeightPx = 2000)

        assertEquals(1f, raised, DELTA)
    }

    @Test
    fun `height tracks the finger smoothly, one pixel at a time`() {
        val start = 0.25f

        val onePixelUp = AntiSpoilerDrag.drag(start, dragDeltaYPx = -1f, viewportHeightPx = 2000)

        assertEquals(start + 1f / 2000f, onePixelUp, DELTA)
    }

    @Test
    fun `only touches that start in the bottom edge zone may claim the drag`() {
        val edgeZonePx = 48
        val viewportHeightPx = 2000

        assertTrue(AntiSpoilerDrag.isEdgeStart(startYPx = 1_999, viewportHeightPx, edgeZonePx))
        assertTrue(AntiSpoilerDrag.isEdgeStart(startYPx = 2000 - edgeZonePx, viewportHeightPx, edgeZonePx))
        assertFalse(AntiSpoilerDrag.isEdgeStart(startYPx = 2000 - edgeZonePx - 1, viewportHeightPx, edgeZonePx))
        assertFalse(AntiSpoilerDrag.isEdgeStart(startYPx = 500, viewportHeightPx, edgeZonePx))
    }

    private companion object {
        const val DELTA = 1e-4f
    }
}
