package dev.carlos.ereader.ui.reader.pdf

import kotlin.math.max

/**
 * Where the page is on screen: how far it is magnified and how far it has been dragged (M3/T3).
 *
 * Immutable on purpose. Compose reruns composition when the value it holds changes, so a single
 * `mutableStateOf(PdfZoomState)` is the entire state of the gesture and every transition is a pure
 * function of (state, gesture frame, geometry). That is exactly what makes the rules testable on the
 * JVM: the screen only has to report gesture frames, and the interesting part — the limits — lives
 * here without a layer, a bitmap or gesture timing involved.
 *
 * Conventions, chosen to match how the page is drawn:
 * - [offsetX]/[offsetY] are pixels relative to the page's resting, centered position. The page is
 *   scaled about the viewport center and *then* translated, exactly like
 *   `Modifier.graphicsLayer { scaleX = scale; translationX = offsetX }` with the default
 *   `TransformOrigin.Center` does it.
 * - focus points are pointer positions in viewport pixels with the viewport's top-left as origin —
 *   the same space `PointerEvent.calculateCentroid()` reports.
 *
 * Invariant: [scale] stays inside [MIN_SCALE]..[MAX_SCALE] and the offsets inside the page edges.
 * Only the functions below produce states, and all of them clamp; construct freely in tests.
 */
data class PdfZoomState(
    val scale: Float = MIN_SCALE,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
) {

    /**
     * True when the page is magnified enough to own single-finger drags.
     *
     * This single boolean is the whole gesture arbitration contract with the pager: while it is
     * true the pager must not turn pages (the drag pans the page instead), and while it is false the
     * page must not consume the drag. [ZOOM_EPSILON] keeps a leftover pinch residue from locking
     * page turning.
     */
    val isZoomed: Boolean get() = scale > MIN_SCALE + ZOOM_EPSILON

    /**
     * Applies one gesture frame: a pinch of [zoomChange] and a drag of ([panX], [panY]) around the
     * finger centroid ([focusX], [focusY]).
     *
     * Both are applied in one step and clamped once, because clamping twice (per sub-gesture) makes
     * a pinch that is also dragging feel sticky at the edges.
     */
    fun transformed(
        zoomChange: Float,
        panX: Float,
        panY: Float,
        focusX: Float,
        focusY: Float,
        layout: PdfPageLayout,
    ): PdfZoomState {
        val newScale = (scale * zoomChange).coerceIn(MIN_SCALE, MAX_SCALE)
        // Keep what is under the fingers under the fingers. With the page scaled about the viewport
        // center and then translated, that constraint is
        //     offsetNew = k * offsetOld + f * (1 - k)
        // where k = newScale / oldScale and f is the focus measured from the viewport center. Any
        // other mapping makes the text slide away from the fingers during a pinch.
        val k = newScale / scale
        val focusFromCenterX = focusX - layout.viewportWidth / 2f
        val focusFromCenterY = focusY - layout.viewportHeight / 2f
        return PdfZoomState(
            scale = newScale,
            offsetX = offsetX * k + focusFromCenterX * (1f - k) + panX,
            offsetY = offsetY * k + focusFromCenterY * (1f - k) + panY,
        ).clampedTo(layout)
    }

    /** Magnifies to exactly [targetScale] (double tap, future "fit width" button), keeping the focus. */
    fun atScale(
        targetScale: Float,
        focusX: Float,
        focusY: Float,
        layout: PdfPageLayout,
    ): PdfZoomState = transformed(
        zoomChange = targetScale / scale,
        panX = 0f,
        panY = 0f,
        focusX = focusX,
        focusY = focusY,
        layout = layout,
    )

    /** Drags the page by ([dx], [dy]) pixels, stopping at the page edges. */
    fun panned(dx: Float, dy: Float, layout: PdfPageLayout): PdfZoomState =
        copy(offsetX = offsetX + dx, offsetY = offsetY + dy).clampedTo(layout)

    /**
     * Double tap: 1x -> [DOUBLE_TAP_SCALE], zoomed -> back to 1x.
     *
     * "Back to 1x" wins over "zoom in a bit more" because the double tap is the only way out of a
     * zoom without a second finger: a gesture that only ever zooms in deeper would trap the reader.
     */
    fun doubleTapped(focusX: Float, focusY: Float, layout: PdfPageLayout): PdfZoomState =
        if (isZoomed) Identity else atScale(DOUBLE_TAP_SCALE, focusX, focusY, layout)

    /** Back to 1x and centered; used when the visible page changes. */
    fun reset(): PdfZoomState = Identity

    /**
     * The rubber band: "within bounds" for a page scaled about the center means the content may
     * travel exactly until its own edge meets the viewport edge — (scaled - viewport) / 2 per axis —
     * and not at all while it is smaller than the viewport (then it stays centered). The page can
     * therefore be pushed to a corner but never dragged out of sight, which is the classic rule for
     * a zoomed image.
     */
    private fun clampedTo(layout: PdfPageLayout): PdfZoomState {
        val maxOffsetX = max(0f, (layout.contentWidth * scale - layout.viewportWidth) / 2f)
        val maxOffsetY = max(0f, (layout.contentHeight * scale - layout.viewportHeight) / 2f)
        return copy(
            offsetX = offsetX.coerceIn(-maxOffsetX, maxOffsetX),
            offsetY = offsetY.coerceIn(-maxOffsetY, maxOffsetY),
        )
    }

    companion object {

        /** 1x means "the whole page fits". Zooming out past it would only add empty paper. */
        const val MIN_SCALE = 1f

        /** 5x is enough to read footnote-size print on a phone without the page turning to mush. */
        const val MAX_SCALE = 5f

        /** Where a double tap lands: clearly magnified, one gesture, easy to undo with the same one. */
        const val DOUBLE_TAP_SCALE = 2f

        /**
         * Fingers never lift on exactly 1.0. "Zoomed in" therefore means `> 1x + epsilon`, so a
         * 1.002x residue from an aborted pinch cannot lock page turning.
         */
        const val ZOOM_EPSILON = 0.01f

        /** The resting state: 1x, centered. */
        val Identity = PdfZoomState()
    }
}
