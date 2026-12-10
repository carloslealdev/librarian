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
     * The pill's 1 dp ring — the tone that keeps the pill identifiable when its white body cannot.
     *
     * WHY a ring and not a denser white body: what is behind the pill is not always the black mask. The
     * mask's alpha at the pill's band is [AntiSpoilerGeometry.alphaAt] at the pill's position inside a box
     * only `heightFraction × viewport` tall, so on a small screen it is a light grey, and a mask dragged
     * down or faded with the style sheet leaves the bare page there. Against a near-white page *no* white
     * body can reach 3:1 — an opaque white pill measures 1.00:1 on white — so the body cannot be the
     * silhouette. The ring can: black clears 3:1 against every backdrop from 10 % relative luminance up, the
     * translucent white body clears it up to about 15 %, and the two ranges overlap, so whichever the
     * backdrop is, one of the pill's own tones defines it. Both tones belong to the pill, which is what makes
     * the control's contrast *self-contained* instead of borrowed from the mask.
     *
     * Black is also what the heavy mask looks like, so on top of a full-opacity mask the ring disappears
     * into it and the pill reads as the same light handle it always was — its body is slightly denser since
     * T13a raised [handleAlpha], but the silhouette is unchanged — the smallest visible change that clears
     * S12(3).
     */
    val handleBorder: Color = Color.Black

    /**
     * Alpha of the [handle] over the [mask].
     *
     * It has to clear WCAG AA's 3:1 for a UI component, and what is behind it is not black but *the page,
     * darkened by the mask*: a bright page under the gentlest preset still leaves a mid grey there. At 0.4
     * the pill measured 2.28:1 on the day page and 2.36:1 on sepia with the LIGHT preset (the mask at 0.6
     * opacity); 0.6 clears 3:1 against a *fully* masked page (3.22:1 on day, 3.35:1 on sepia) while
     * keeping the pill visibly translucent over the mask.
     *
     * WHAT it deliberately does not promise (T13 correction): a denser body was measured as the fix for the
     * pill's real backdrop — the geometry-aware probe in `ThemeContrastTest` — and it cannot be one. On a
     * 568 dp screen with the LIGHT preset the pill's band sits inside the mask's fade, and at 0.85 alpha the
     * body still measures 1.54:1 there, 1.00:1 over a bare page. What identifies the pill is the better of
     * its two own tones at each backdrop ([handleBorder] against light ones, [handle] against dark ones — on
     * the night page the ring measures 1.00:1 and the body 7.37:1); this alpha is the *look*, tuned against
     * the fully masked page it was always judged on.
     */
    const val handleAlpha: Float = 0.6f
}
