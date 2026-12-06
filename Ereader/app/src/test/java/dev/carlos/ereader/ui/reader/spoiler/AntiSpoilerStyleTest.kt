package dev.carlos.ereader.ui.reader.spoiler

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the anti-spoiler *style* (M5/T4, PRD R24 "configurable opacity, gradient softness,
 * and quick presets").
 *
 * The mask's two paint numbers used to be hard-wired to [AntiSpoilerConfig.Default] inside the
 * overlay. T4 makes them a stored, globally shared style, so the rules worth pinning are the ones a
 * stored row can violate:
 *  - an unset row means "not chosen yet" and must paint exactly like the product default, so an
 *    upgrade does not change how the filter looks for anyone who never opened the sheet;
 *  - a row written by an older build or a hand edit can hold anything, and the mask clamps instead
 *    of painting outside the legal alpha range;
 *  - a quick preset sets BOTH numbers at once — otherwise "Full" over a soft style would keep the
 *    old gradient and stop meaning what its label says.
 */
class AntiSpoilerStyleTest {

    @Test
    fun `a style that was never stored opens with the product defaults`() {
        val style = AntiSpoilerStyle.fromStored(opacity = null, softness = null)

        assertEquals(AntiSpoilerConfig.Default.opacity, style.opacity, DELTA)
        assertEquals(AntiSpoilerConfig.Default.softness, style.softness, DELTA)

        // Each field falls back on its own: a store that only ever saw one slider moved still
        // paints the other one with the default instead of a zero alpha/softness.
        val partial = AntiSpoilerStyle.fromStored(opacity = null, softness = 0.2f)
        assertEquals(AntiSpoilerConfig.Default.opacity, partial.opacity, DELTA)
        assertEquals(0.2f, partial.softness, DELTA)
    }

    @Test
    fun `stored style values are clamped to the mask range`() {
        // The boundaries a corrupt row can hit: above 1 would paint past full alpha, below 0 would
        // make the mask invisible (opacity) or turn the gradient inside out (softness).
        assertEquals(AntiSpoilerStyle(1f, 0f), AntiSpoilerStyle.fromStored(opacity = 2f, softness = -1f))
        assertEquals(AntiSpoilerStyle(0f, 1f), AntiSpoilerStyle.fromStored(opacity = -1f, softness = 2f))
    }

    @Test
    fun `every quick preset carries its exact style`() {
        val styles = AntiSpoilerPreset.entries.associateWith { it.style }

        // Pinned number by number: these are the three looks the product promises, and a preset
        // that drifts by a tenth is a different filter than the one in the smoke checklist.
        assertEquals(
            mapOf(
                AntiSpoilerPreset.LIGHT to AntiSpoilerStyle(opacity = 0.6f, softness = 0.6f),
                AntiSpoilerPreset.BALANCED to AntiSpoilerStyle(opacity = 0.85f, softness = 0.35f),
                AntiSpoilerPreset.FULL to AntiSpoilerStyle(opacity = 1f, softness = 0f),
            ),
            styles,
        )
    }

    @Test
    fun `a preset replaces the whole style`() {
        val tweaked = AntiSpoilerStyle(opacity = 0.3f, softness = 0.9f)

        // "Full" from a hand-tuned soft style has to end up fully opaque AND hard-edged: applying
        // the pair wholesale is what keeps a preset a preset instead of two independent nudges.
        assertEquals(
            AntiSpoilerStyle(opacity = 1f, softness = 0f),
            tweaked.withPreset(AntiSpoilerPreset.FULL),
        )
    }

    private companion object {
        const val DELTA = 1e-4f
    }
}
