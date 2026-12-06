package dev.carlos.ereader.ui.reader.pdf

import kotlin.math.min

/**
 * Geometry of the reading surface while a page is zoomed (M3/T3).
 *
 * Two sizes matter and they are easy to confuse, so they are named apart:
 * - the *viewport* is what the user sees: the whole page slot of the pager;
 * - the *content* is the page bitmap as `ContentScale.Fit` draws it, i.e. already letterboxed into
 *   the viewport at 1x. Zoom multiplies it and pan translates it, so every clamp bound is computed
 *   from the content, never from the bitmap's own pixel size.
 *
 * Pure and Android-free on purpose: the clamp is the part that actually breaks, and here it can be
 * verified with plain JVM numbers — no PdfRenderer, no Bitmap, no screen.
 *
 * All values are pixels.
 */
data class PdfPageLayout(
    val viewportWidth: Float,
    val viewportHeight: Float,
    val contentWidth: Float,
    val contentHeight: Float,
) {

    companion object {

        /**
         * The geometry `ContentScale.Fit` produces: the page is scaled by the smaller of the two
         * axis ratios, so one dimension fills the viewport and the other is letterboxed.
         *
         * Degenerate input (a layout before the first measure pass, a bitmap without a size) yields
         * a zero-sized content instead of throwing: "nothing to zoom" is a valid, harmless state,
         * and a reader must not crash on a transient measure pass (PRD R6).
         */
        fun fit(
            viewportWidth: Float,
            viewportHeight: Float,
            pageWidth: Float,
            pageHeight: Float,
        ): PdfPageLayout {
            if (
                viewportWidth <= 0f || viewportHeight <= 0f ||
                pageWidth <= 0f || pageHeight <= 0f
            ) {
                return PdfPageLayout(
                    viewportWidth = viewportWidth,
                    viewportHeight = viewportHeight,
                    contentWidth = 0f,
                    contentHeight = 0f,
                )
            }
            val factor = min(viewportWidth / pageWidth, viewportHeight / pageHeight)
            return PdfPageLayout(
                viewportWidth = viewportWidth,
                viewportHeight = viewportHeight,
                contentWidth = pageWidth * factor,
                contentHeight = pageHeight * factor,
            )
        }
    }
}
