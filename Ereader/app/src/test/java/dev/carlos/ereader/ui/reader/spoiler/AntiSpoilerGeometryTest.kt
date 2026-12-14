package dev.carlos.ereader.ui.reader.spoiler

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the anti-spoiler overlay geometry (M5/T1, PRD R21 "opaque/gradient overlay
 * anchored to the bottom of the screen, covering the last lines while reading").
 *
 * Why the rules are a pure object instead of composable code: "how tall is the mask" and "how
 * does the alpha ramp across it" are plain arithmetic, while anchoring (`BottomCenter`) and the
 * actual `Brush` rendering need a screen — those are covered by the device smoke checklist.
 * Keeping the rules here means both readers wire one composable to these functions and the
 * masking math is verified on every build.
 *
 * Position semantics: `positionFraction` runs from 0 at the TOP edge of the overlay to 1 at the
 * BOTTOM edge of the overlay (which coincides with the bottom of the screen).
 */
class AntiSpoilerGeometryTest {

    @Test
    fun `overlay height is the configured fraction of the viewport, clamped to it`() {
        assertEquals(0, AntiSpoilerGeometry.overlayHeightPx(viewportHeightPx = 2000, heightFraction = 0f))
        assertEquals(500, AntiSpoilerGeometry.overlayHeightPx(viewportHeightPx = 2000, heightFraction = 0.25f))
        assertEquals(2000, AntiSpoilerGeometry.overlayHeightPx(viewportHeightPx = 2000, heightFraction = 1f))
        // Boundaries: fractions outside 0..1 must never cover more than the viewport or go negative.
        assertEquals(2000, AntiSpoilerGeometry.overlayHeightPx(viewportHeightPx = 2000, heightFraction = 1.7f))
        assertEquals(0, AntiSpoilerGeometry.overlayHeightPx(viewportHeightPx = 2000, heightFraction = -0.3f))
    }

    @Test
    fun `the gradient fades from transparent at the top of the overlay to opaque at the bottom`() {
        val opacity = 0.9f
        val softness = 0.4f

        assertEquals(0f, AntiSpoilerGeometry.alphaAt(opacity, softness, positionFraction = 0f), DELTA)
        assertEquals(0.45f, AntiSpoilerGeometry.alphaAt(opacity, softness, positionFraction = 0.2f), DELTA)
        assertEquals(opacity, AntiSpoilerGeometry.alphaAt(opacity, softness, positionFraction = 0.4f), DELTA)
        assertEquals(opacity, AntiSpoilerGeometry.alphaAt(opacity, softness, positionFraction = 1f), DELTA)
    }

    @Test
    fun `softness zero makes the whole overlay uniformly opaque`() {
        val opacity = 0.8f

        assertEquals(opacity, AntiSpoilerGeometry.alphaAt(opacity, softness = 0f, positionFraction = 0f), DELTA)
        assertEquals(opacity, AntiSpoilerGeometry.alphaAt(opacity, softness = 0f, positionFraction = 0.5f), DELTA)
        assertEquals(opacity, AntiSpoilerGeometry.alphaAt(opacity, softness = 0f, positionFraction = 1f), DELTA)
    }

    @Test
    fun `the default mask covers the last quarter of the screen`() {
        val config = AntiSpoilerConfig.Default

        assertEquals(0.25f, config.heightFraction, DELTA)
        assertEquals(500, AntiSpoilerGeometry.overlayHeightPx(viewportHeightPx = 2000, heightFraction = config.heightFraction))
    }

    @Test
    fun `a stored height restores the mask and a book without one uses the default`() {
        // M5/T3 (S3/R23 "height persisted per book"): reopening a book restores the mask the user
        // left behind instead of snapping back to the product default.
        assertEquals(0.4f, AntiSpoilerGeometry.initialHeightFraction(stored = 0.4f), DELTA)
        assertEquals(0f, AntiSpoilerGeometry.initialHeightFraction(stored = 0f), DELTA)
        assertEquals(1f, AntiSpoilerGeometry.initialHeightFraction(stored = 1f), DELTA)
        // A book that was never adjusted has nothing stored: the default quarter of the screen.
        assertEquals(
            AntiSpoilerConfig.Default.heightFraction,
            AntiSpoilerGeometry.initialHeightFraction(stored = null),
            DELTA,
        )
        // Boundaries: a stored value outside 0..1 (an older write, a hand-edited row) is clamped
        // exactly like a drag would clamp it, so it can never cover more than the viewport or invert.
        assertEquals(1f, AntiSpoilerGeometry.initialHeightFraction(stored = 1.7f), DELTA)
        assertEquals(0f, AntiSpoilerGeometry.initialHeightFraction(stored = -0.2f), DELTA)
    }

    @Test
    fun `the drag pill sits exactly on the measured bottom chrome`() {
        // M8/T3 (S3): "la pill del filtro anti spoiler actualmente tapa las ultimas lineas de la
        // paguina" — the pill stacks directly on the bottom chrome that is actually on screen, which
        // the reader measures: the 84 dp slider card (Surface vertical padding 12 + Row vertical padding
        // 6 + the 48 dp minimum-interactive Slider + 6 + 12) or the page-counter pill ("justo encima de
        // la pill del contador de paginas", ~40 dp of text + padding). A fixed lift left the pill
        // floating over the page's last lines whenever the shorter counter pill was the only chrome.
        val sliderCard = AntiSpoilerGeometry.pillPlacement(
            bottomChromeDp = AntiSpoilerGeometry.SLIDER_CARD_HEIGHT_DP,
            pillHeightDp = AntiSpoilerGeometry.PILL_HEIGHT_DP,
        )
        val counterPill = AntiSpoilerGeometry.pillPlacement(
            bottomChromeDp = 40,
            pillHeightDp = AntiSpoilerGeometry.PILL_HEIGHT_DP,
        )

        assertEquals(84, AntiSpoilerGeometry.SLIDER_CARD_HEIGHT_DP)
        assertEquals(28, AntiSpoilerGeometry.PILL_HEIGHT_DP)
        assertEquals(84, sliderCard.liftDp)
        assertEquals(40, counterPill.liftDp)
        // The edge zone is what [AntiSpoilerDrag.isEdgeStart] compares against: it must reach the
        // top of the lifted pill plus one margin, or no drag on the pill can ever be claimed.
        listOf(sliderCard, counterPill).forEach { placement ->
            assertTrue(
                placement.edgeZoneDp >=
                    placement.liftDp + AntiSpoilerGeometry.PILL_HEIGHT_DP + AntiSpoilerGeometry.EDGE_ZONE_MARGIN_DP,
            )
        }
    }

    @Test
    fun `before the first layout the pill keeps its old lift above the slider card`() {
        // The readers measure the chrome during layout, so the first composition has no height yet
        // (null). Falling back to the slider card's 84 dp is the pre-M8/T3 position: the pill starts
        // where it has always been and settles one frame later, instead of flashing at the bottom edge.
        val placement = AntiSpoilerGeometry.pillPlacement(
            bottomChromeDp = null,
            pillHeightDp = AntiSpoilerGeometry.PILL_HEIGHT_DP,
        )

        assertEquals(AntiSpoilerGeometry.SLIDER_CARD_HEIGHT_DP, placement.liftDp)
    }

    @Test
    fun `nonsense chrome and pill sizes never produce a negative placement`() {
        // Defensive: a negative lift would put the pill outside the box and a negative zone would make
        // `isEdgeStart` reject every gesture. Measured chrome is a real layout number, but a stored
        // value or a hand-edited row has reached this arithmetic before.
        val placement = AntiSpoilerGeometry.pillPlacement(bottomChromeDp = -10, pillHeightDp = -5)

        assertTrue(placement.liftDp >= 0)
        assertTrue(placement.edgeZoneDp >= 0)
    }

    private companion object {
        const val DELTA = 1e-4f
    }
}
