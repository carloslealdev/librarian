package dev.carlos.ereader.ui.reader.spoiler

/**
 * Pure rules for the anti-spoiler overlay (M5/T1, PRD R21).
 *
 * The overlay is a mask anchored to the bottom of the screen that hides the last lines of the
 * page while reading. Two numbers describe it: how much of the viewport it covers
 * ([AntiSpoilerConfig.heightFraction]) and how it paints — a fade from transparent at its top edge
 * to opaque at its bottom edge, where [AntiSpoilerConfig.softness] is the fraction of the overlay
 * height used by that fade and [AntiSpoilerConfig.opacity] is the alpha reached at the bottom.
 *
 * Keeping this arithmetic here (instead of inside composable code) means both readers share one
 * verified mapping and the masking math runs as plain JVM tests.
 */
data class AntiSpoilerConfig(
    /** Fraction of the viewport height covered by the overlay, 0..1. */
    val heightFraction: Float,
    /** Alpha at the bottom edge of the overlay, 0..1. */
    val opacity: Float,
    /** Fraction of the overlay height used by the gradient fade, 0..1. */
    val softness: Float,
) {
    companion object {
        /**
         * Product default: cover the last quarter of the screen with a fully hiding mask whose top
         * third fades in, so the boundary is a gradient instead of a hard line.
         */
        val Default = AntiSpoilerConfig(
            heightFraction = 0.25f,
            opacity = 1f,
            softness = 0.35f,
        )
    }
}

/**
 * Geometry of the anti-spoiler mask. `positionFraction` runs from 0 at the TOP edge of the overlay
 * to 1 at its BOTTOM edge (the bottom edge of the screen).
 */
object AntiSpoilerGeometry {

    /** Overlay height in pixels for a viewport: the fraction clamped to the viewport itself. */
    fun overlayHeightPx(viewportHeightPx: Int, heightFraction: Float): Int {
        val viewport = viewportHeightPx.coerceAtLeast(0)
        val clamped = heightFraction.coerceIn(0f, 1f)
        return (viewport * clamped).toInt().coerceIn(0, viewport)
    }

    /** Alpha of the mask at [positionFraction]: linear fade over the softness zone, opaque below. */
    fun alphaAt(opacity: Float, softness: Float, positionFraction: Float): Float {
        val maxAlpha = opacity.coerceIn(0f, 1f)
        val fade = softness.coerceIn(0f, 1f)
        val position = positionFraction.coerceIn(0f, 1f)
        if (fade <= 0f) return maxAlpha
        return if (position >= fade) maxAlpha else maxAlpha * (position / fade)
    }

    /**
     * Height fraction a book opens with (M5/T3, PRD R23 "height persisted per book").
     *
     * A book the user has adjusted remembers its own mask height; a book they never touched has
     * nothing stored and opens with [AntiSpoilerConfig.Default]. The stored number is clamped here
     * for the same reason [drag][AntiSpoilerDrag.drag] clamps its result: it may come from an older
     * build or a hand-edited row, and a mask taller than the viewport (or negative) would be a bug
     * the user cannot fix from the UI.
     */
    fun initialHeightFraction(stored: Float?): Float =
        stored?.coerceIn(0f, 1f) ?: AntiSpoilerConfig.Default.heightFraction
}
