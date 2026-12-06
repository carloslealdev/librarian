package dev.carlos.ereader.ui.reader.spoiler

/**
 * Pure rules for the edge-drag gesture (M5/T2, PRD R22 "Gesture: drag from the bottom edge to
 * raise/lower the filter smoothly").
 *
 * Two rules live here:
 *  - [drag] maps a vertical finger displacement to a mask height fraction. Dragging up (negative
 *    Y delta) raises the mask; dragging down lowers it; the result clamps to 0..1 so the mask can
 *    never leave the screen or invert. Because the mapping is `delta / viewportHeight`, every
 *    pixel moves the mask continuously ("smoothly") with no quantizing.
 *  - [isEdgeStart] is the arbitration contract: only a gesture that *starts* inside the bottom
 *    edge zone may be claimed by the filter. Everything else belongs to the reader underneath —
 *    EPUB page swipes (Readium's WebView) and PDF page/zoom gestures. This matters because a
 *    Compose node that owns pointer input intercepts events for its whole area whether it
 *    consumes them or not, so the handle's hit zone must stay small and well defined.
 */
object AntiSpoilerDrag {

    /**
     * New height fraction after a vertical drag of [dragDeltaYPx] pixels over a viewport of
     * [viewportHeightPx] pixels. Dragging up raises the mask. Clamped to 0..1.
     */
    fun drag(startFraction: Float, dragDeltaYPx: Float, viewportHeightPx: Int): Float {
        if (viewportHeightPx <= 0) return startFraction.coerceIn(0f, 1f)
        val raised = -dragDeltaYPx / viewportHeightPx.toFloat()
        return (startFraction + raised).coerceIn(0f, 1f)
    }

    /**
     * Whether a gesture starting at [startYPx] (pixels from the top of the viewport) lies inside
     * the bottom [edgeZonePx] pixels of the viewport, and may therefore be claimed by the filter.
     */
    fun isEdgeStart(startYPx: Int, viewportHeightPx: Int, edgeZonePx: Int): Boolean {
        val zone = edgeZonePx.coerceIn(0, viewportHeightPx.coerceAtLeast(0))
        return startYPx >= viewportHeightPx - zone && startYPx <= viewportHeightPx
    }
}
