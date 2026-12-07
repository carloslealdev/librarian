package dev.carlos.ereader.ui.reader.epub

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the chrome-toggle wiring contract (M6/T1, S1; probe handed over by the T1
 * independent verification).
 *
 * The pure rules live in [EpubChromeTest]; what those tests cannot see is *how* the tap hook is
 * installed, and that is exactly where the declared `Risk: item 6` lives: a JVM test cannot observe
 * Readium's gesture routing, so a future refactor could pass `EpubChromeTapListener` as the PRIMARY
 * input listener (swallowing edge page-turn taps and link navigation) with the whole suite green.
 *
 * These tests read the wiring files the way `VersionCatalogContractTest` reads the version catalog:
 * as source text from the module directory (the unit test working directory). They are contract
 * tripwires, not behavior — there is no RED to observe for wiring that already exists; their job is
 * to make the wrong wiring fail loudly later.
 */
class EpubChromeWiringContractTest {

    private val hostFile = File("src/main/java/dev/carlos/ereader/ui/reader/epub/EpubReaderHost.kt")
    private val screenFile = File("src/main/java/dev/carlos/ereader/ui/reader/epub/EpubReaderScreen.kt")

    private val hostText: String by lazy {
        assertTrue("wiring file not found at ${hostFile.absolutePath}", hostFile.exists())
        hostFile.readText()
    }

    private val screenText: String by lazy {
        assertTrue("wiring file not found at ${screenFile.absolutePath}", screenFile.exists())
        screenFile.readText()
    }

    @Test
    fun `the tap hook is installed as Readium's fallback listener, never the primary one`() {
        // The whole design stands on this: the default listener keeps the gestures it handles (edge
        // taps turn pages, links navigate) and forwards only the taps it drops.
        assertTrue(
            "EpubReaderHost must install Readium's defaultInputListener as the input listener",
            hostText.contains("inputListener = defaultInputListener("),
        )
        assertTrue(
            "the chrome tap hook must be the fallbackListener of that default listener",
            hostText.contains("fallbackListener = chromeTapListener"),
        )
        assertFalse(
            "EpubChromeTapListener must never be the primary input listener: that would steal " +
                "edge page-turn taps and link navigation from Readium",
            Regex("inputListener\\s*=\\s*chromeTapListener").containsMatchIn(hostText),
        )
    }

    @Test
    fun `the top bar and the progress slider gate on the same chrome state`() {
        // One state, both elements: a slider that survives a hidden bar is the bug this pins.
        assertTrue(
            "the top bar must be gated on the chrome visibility",
            screenText.contains("if (chromeVisible)"),
        )
        assertTrue(
            "the slider must be gated through EpubChrome.sliderValue (chrome AND a position)",
            screenText.contains("EpubChrome.sliderValue("),
        )
    }

    @Test
    fun `the reader surface stays free of Compose gesture overlays`() {
        // The M5 lesson in tripwire form: a Compose node with pointer input intercepts its whole
        // area even when it consumes nothing, so an overlay here would steal the pager's swipes.
        // Taps must keep arriving through Readium's own input pipeline.
        listOf(hostText, screenText).forEach { text ->
            assertFalse(
                "no pointerInput may be added over the rendition: use Readium's input listener",
                text.contains("pointerInput("),
            )
            assertFalse(
                "no detectTapGestures may be added over the rendition: use Readium's input listener",
                text.contains("detectTapGestures("),
            )
        }
    }
}
