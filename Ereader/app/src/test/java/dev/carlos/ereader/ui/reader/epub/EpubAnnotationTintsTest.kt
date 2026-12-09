package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the decoration palette of the EPUB reader (M6/T10b, S10).
 *
 * Readium draws a decoration's tint from the style it is given, so the whole "what a highlight looks
 * like" decision is one pure function from the stored row to an ARGB int. Keeping it out of
 * `strings.xml`/`Color.kt` is what lets the two shapes S10 defines — a plain highlight and a highlight
 * with a note — be pinned by a unit test instead of by eye on a device.
 */
class EpubAnnotationTintsTest {

    @Test
    fun `a plain highlight and a note are drawn in two different tints`() {
        // The tint is the only signal that a highlight carries text: without it the reader has to tap
        // every highlight to find the one with a note.
        val highlight = EpubAnnotationTints.of(note = null)
        val note = EpubAnnotationTints.of(note = "the worm")

        assertEquals(EpubAnnotationTints.HIGHLIGHT, highlight)
        assertEquals(EpubAnnotationTints.NOTE, note)
        assertNotEquals("the two shapes must not share a tint", highlight, note)
    }

    @Test
    fun `a blank note is still a plain highlight`() {
        // The stored column is nullable free text; the repository normalises "" to NULL, and a row
        // written by anything else must not paint a note tint with no note behind it.
        assertEquals(EpubAnnotationTints.HIGHLIGHT, EpubAnnotationTints.of(note = ""))
        assertEquals(EpubAnnotationTints.HIGHLIGHT, EpubAnnotationTints.of(note = "   "))
    }

    @Test
    fun `both tints are translucent so the text stays readable`() {
        // An opaque decoration would hide the sentence it marks. The alpha channel is the top byte.
        listOf(
            "highlight" to EpubAnnotationTints.HIGHLIGHT,
            "note" to EpubAnnotationTints.NOTE,
        ).forEach { (shape, tint) ->
            val alpha = (tint ushr 24) and 0xFF
            assertTrue("the $shape tint's alpha ($alpha) must be translucent, not opaque", alpha in 1..0xCC)
        }
    }

    @Test
    fun `both tints differ in hue, not only in alpha`() {
        // Two shades of the same colour would be indistinguishable over the sepia theme; the shapes
        // have to differ in the colour itself.
        fun rgb(tint: Int) = tint and 0xFFFFFF

        assertNotEquals(
            "the highlight and note tints must differ in colour, not only in alpha",
            rgb(EpubAnnotationTints.HIGHLIGHT),
            rgb(EpubAnnotationTints.NOTE),
        )
    }

    @Test
    fun `the palette values are pinned so a constant swap cannot pass unnoticed`() {
        // of() returns these same constants, so every other test in this class stays green when the two
        // values are swapped: pin the literals (S10's two looks are these exact ARGB values).
        assertEquals(0x66FFC107, EpubAnnotationTints.HIGHLIGHT)
        assertEquals(0x664FC3F7, EpubAnnotationTints.NOTE)
        assertEquals(0x66FFC107, EpubAnnotationTints.of(note = null))
        assertEquals(0x664FC3F7, EpubAnnotationTints.of(note = "the worm"))
    }
}
