package dev.carlos.ereader.ui.reader.epub

import org.readium.navigator.common.InputListener
import org.readium.navigator.common.TapContext
import org.readium.navigator.common.TapEvent

/**
 * The EPUB reader's reading chrome (M6/T1, S1: "EPUB reader chrome: tap-to-toggle like the PDF
 * reader"): the top bar + progress slider pair the PDF reader hides on tap.
 *
 * WHY a plain object with no Compose and no Readium types: flipping a boolean and gating a slider
 * are the parts the app can get wrong on its own (a slider that survives a hidden bar, a toggle that
 * does not flip), so they are unit tested on the JVM ([EpubChromeTest]) instead of being inspected
 * on a device. How the taps *arrive* is a different, engine-owned concern — see [EpubChromeTapListener].
 */
internal object EpubChrome {

    /**
     * Chrome starts visible. The reader opens with its controls discoverable (the PDF reader's
     * contract, and the only state a first-time user can act on); the first tap hides them.
     */
    const val STARTS_VISIBLE: Boolean = true

    /** One tap, one flip: [visible] is the state *before* the tap. */
    fun toggle(visible: Boolean): Boolean = !visible

    /**
     * The slider value to render, or null when the slider must not be composed.
     *
     * The progress slider is chrome: a hidden chrome hides it too (the PDF reader pairs its slider
     * with the same toggle). [position] stays the navigator's answer — null while the book is still
     * parsing — so the rule is "chrome visible AND a position exists", expressed once here.
     */
    fun sliderValue(chromeVisible: Boolean, position: Float?): Float? =
        if (chromeVisible) position else null
}

/**
 * The tap hook of the chrome toggle (M6/T1, S1).
 *
 * Installed as Readium's *fallback* [InputListener] (see `EpubReaderHost`): the engine's default
 * listener keeps every gesture it handles — edge taps turn pages, links navigate, a text selection
 * stays a selection — and forwards only the taps it drops. Those dropped taps are exactly the taps
 * the PDF reader uses to hide its chrome, so the two readers end up with the same contract without
 * fighting the engine.
 *
 * WHY not a Compose `pointerInput` over the rendition: such a node intercepts pointer events for its
 * whole area even when it consumes nothing (the M5/L3 lesson), so it would steal the pager's swipes.
 * The engine-side listener has no such cost — it only ever sees taps the WebView already decided not
 * to act on.
 */
internal class EpubChromeTapListener(
    private val onToggleChrome: () -> Unit,
) : InputListener {

    override fun onTap(event: TapEvent, context: TapContext) {
        onToggleChrome()
    }
}
