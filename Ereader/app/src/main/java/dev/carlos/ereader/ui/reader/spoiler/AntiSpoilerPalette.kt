package dev.carlos.ereader.ui.reader.spoiler

import androidx.compose.ui.graphics.Color

/**
 * The two colours the anti-spoiler mask paints, and the alpha of the one that sits over the other
 * (M5/T1; extracted for the accessibility pass, M6/T13/S12).
 *
 * WHAT it holds: the mask is black and the drag pill is white at [handleAlpha] — the whole palette of
 * the feature. The pill is light because it is drawn *over* the mask, and the mask is the only reason a
 * white pill is visible at all.
 *
 * WHY the values live here and not inside [AntiSpoilerOverlay]: S12 asks for the contrast of every
 * custom colour pair the app paints. A colour literal inside a composable can only be judged by eye, and
 * the pill is the one coloured control in the app that has no text to carry its meaning. Naming the pair
 * makes its contrast measurable on the JVM (`ThemeContrastTest`) against every page theme and every
 * preset opacity — which is exactly how the pill's alpha was found to be too low over a bright page.
 */
internal object AntiSpoilerPalette {

    /** The mask itself. Black at whatever alpha the current [AntiSpoilerStyle] asks for. */
    val mask: Color = Color.Black

    /** The drag pill: white, painted at [handleAlpha] so the page shows through it. */
    val handle: Color = Color.White

    /**
     * Alpha of the [handle] over the [mask].
     *
     * It has to clear WCAG AA's 3:1 for a UI component against what is behind it, and what is behind it
     * is not black but *the page, darkened by the mask*: a bright page under the gentlest preset still
     * leaves a mid grey there. At 0.4 the pill measured 2.28:1 on the day page and 2.36:1 on sepia with
     * the LIGHT preset (the mask at 0.6 opacity); 0.6 clears 3:1 in that same worst case (3.22:1 on day,
     * 3.35:1 on sepia) while keeping the pill visibly translucent over the mask.
     */
    const val handleAlpha: Float = 0.6f
}
