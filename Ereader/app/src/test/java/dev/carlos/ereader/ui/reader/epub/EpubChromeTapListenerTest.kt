@file:OptIn(ExperimentalReadiumApi::class)

package dev.carlos.ereader.ui.reader.epub

import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test
import org.readium.navigator.common.TapContext
import org.readium.navigator.common.TapEvent
import org.readium.r2.shared.ExperimentalReadiumApi

/**
 * JVM tests for the tap hook (M6/T1, spec S1).
 *
 * [EpubChromeTapListener] is installed as Readium's *fallback* input listener: the engine's default
 * listener keeps every gesture it handles (edge taps turn pages, links navigate, a text selection
 * stays a selection) and forwards only the taps it drops. That contract is Readium's (verified in
 * its 3.4.0 sources); what is ours to pin is that every tap that reaches the fallback toggles the
 * chrome exactly once — no double toggle, no swallowed tap.
 */
class EpubChromeTapListenerTest {

    @Test
    fun `a tap that reaches the fallback toggles the chrome exactly once`() {
        var toggles = 0
        val listener = EpubChromeTapListener(onToggleChrome = { toggles++ })

        listener.onTap(
            TapEvent(DpOffset(120f.dp, 480f.dp)),
            TapContext(DpSize(400f.dp, 800f.dp)),
        )

        assertEquals(1, toggles)
    }

    @Test
    fun `every tap toggles, wherever it lands`() {
        var toggles = 0
        val listener = EpubChromeTapListener(onToggleChrome = { toggles++ })
        val context = TapContext(DpSize(400f.dp, 800f.dp))

        listener.onTap(TapEvent(DpOffset(0f.dp, 0f.dp)), context)
        listener.onTap(TapEvent(DpOffset(399f.dp, 799f.dp)), context)

        assertEquals(2, toggles)
    }
}
