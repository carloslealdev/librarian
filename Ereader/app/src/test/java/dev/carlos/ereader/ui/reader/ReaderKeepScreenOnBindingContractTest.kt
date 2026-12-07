package dev.carlos.ereader.ui.reader

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for how the two settings sheets BIND the keep-screen-on switch (M6/T5, S5/R17).
 *
 * `ReaderKeepScreenOnWiringContractTest` pins that both sheets *render* `ReaderKeepScreenOnRow`;
 * nothing there pins that the row is fed the STORED value instead of a constant. A `checked = false`
 * would keep every existing tripwire green while the switch could never turn on — the model tests
 * cannot see it either because they only exercise `ReaderSettings`.
 */
class ReaderKeepScreenOnBindingContractTest {

    private fun text(path: String): String {
        val file = File(path)
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    @Test
    fun `the EPUB sheet binds the switch to the stored settings snapshot`() {
        val sheet = text("src/main/java/dev/carlos/ereader/ui/reader/epub/EpubReadingSettingsSheet.kt")
        assertTrue(
            "the EPUB sheet must render the row with the stored value, not a constant",
            sheet.contains("checked = settings.isKeepScreenOn"),
        )
        assertTrue(
            "the EPUB sheet must forward the user's choice to the caller's writer",
            sheet.contains("onCheckedChange = onKeepScreenOnChange"),
        )
    }

    @Test
    fun `the PDF screen binds the sheet to the collected preference`() {
        val screen = text("src/main/java/dev/carlos/ereader/ui/reader/PdfReaderScreen.kt")
        assertTrue(
            "the PDF settings sheet must render the stored value, not a constant",
            screen.contains("keepScreenOn = storedSettings?.isKeepScreenOn ?: false"),
        )
        assertTrue(
            "the PDF sheet's switch must write the shared preference, not a local state",
            screen.contains(
                "onKeepScreenOnChange = { value -> scope.launch { preferences.setKeepScreenOn(value) } }",
            ),
        )
    }

    @Test
    fun `both readers feed the window effect from the collected preference`() {
        listOf(
            "src/main/java/dev/carlos/ereader/ui/reader/epub/EpubReaderScreen.kt" to
                "ReaderKeepScreenOnEffect(enabled = settings?.isKeepScreenOn ?: false)",
            "src/main/java/dev/carlos/ereader/ui/reader/PdfReaderScreen.kt" to
                "ReaderKeepScreenOnEffect(enabled = storedSettings?.isKeepScreenOn ?: false)",
        ).forEach { (path, expected) ->
            assertTrue(
                "$path must install the effect fed by the stored snapshot, expected: $expected",
                text(path).contains(expected),
            )
        }
    }
}
