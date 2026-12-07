package dev.carlos.ereader.ui.reader.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the state rules of the PDF table-of-contents sheet (M6/T4, S4/R15).
 *
 * WHY these rules are not inline `remember { mutableStateOf(...) }` in the sheet: they are the ones a
 * user can get wrong by tapping, and they decide whether the sheet stays open, whether the field keeps
 * what was typed and whether a message appears. As a plain holder they are testable without Compose —
 * the same shape as [PdfBookmarkState], which is how the M6/T3 slice made its seam testable.
 *
 * The three behaviors pinned here:
 *  - the sheet never opens on top of what the last visit left behind,
 *  - a successful jump closes the sheet (the user asked for a page, so the page is what they should
 *    see next, not the field they typed the number in),
 *  - a rejected jump leaves everything where it was, so the user can fix the number instead of
 *    retyping it.
 */
class PdfTocSheetStateTest {

    @Test
    fun `the sheet starts closed with an empty field and no message`() {
        val state = PdfTocSheetState()
        assertFalse("a fresh screen must not show the contents over the page", state.isOpen)
        assertEquals("", state.pageInput)
        assertNull(state.rejection)
    }

    @Test
    fun `opening the sheet forgets whatever the last visit left behind`() {
        // A rejected "999" from last time is not an answer about this time: the sheet must open clean.
        val state = PdfTocSheetState()
        state.open()
        state.updateInput("999")
        state.submit(120)
        assertEquals(PdfTocJump.OutOfRange(120), state.rejection)

        state.dismiss()
        state.open()

        assertTrue(state.isOpen)
        assertEquals("the old text must not come back", "", state.pageInput)
        assertNull("the old message must not come back", state.rejection)
    }

    @Test
    fun `a page the document has closes the sheet and reports the 1-based page`() {
        val state = PdfTocSheetState()
        state.open()
        state.updateInput("12")

        assertEquals(PdfTocJump.GoTo(12), state.submit(120))

        assertFalse("the page the user asked for must not be hidden by the sheet", state.isOpen)
        assertEquals("a closed sheet forgets the number", "", state.pageInput)
        assertNull(state.rejection)
    }

    @Test
    fun `an empty field keeps the sheet open without complaining`() {
        // Tapping "Go" before typing is a mis-tap, not a broken input: it must not navigation and must
        // not produce a message the user has to dismiss.
        val state = PdfTocSheetState()
        state.open()

        assertEquals(PdfTocJump.Blank, state.submit(120))

        assertTrue(state.isOpen)
        assertNull(state.rejection)
        assertEquals("", state.pageInput)
    }

    @Test
    fun `a rejected jump keeps the sheet, the text and the message`() {
        val state = PdfTocSheetState()
        state.open()
        state.updateInput("abc")

        val outcome = state.submit(120)

        assertEquals(PdfTocJump.NotANumber, outcome)
        assertTrue("a rejection must never close the sheet: there is no page to show", state.isOpen)
        assertEquals("the typed text must survive so it can be fixed", "abc", state.pageInput)
        assertEquals(PdfTocJump.NotANumber, state.rejection)
    }

    @Test
    fun `a page outside the document keeps the sheet open and carries the page count`() {
        val state = PdfTocSheetState()
        state.open()
        state.updateInput("999")

        assertEquals(PdfTocJump.OutOfRange(120), state.submit(120))

        assertTrue(state.isOpen)
        assertEquals("999", state.pageInput)
        assertEquals(PdfTocJump.OutOfRange(120), state.rejection)
    }

    @Test
    fun `typing clears the message, so the sheet never explains a number it no longer holds`() {
        val state = PdfTocSheetState()
        state.open()
        state.updateInput("999")
        state.submit(120)
        assertEquals(PdfTocJump.OutOfRange(120), state.rejection)

        state.updateInput("99")

        assertNull(state.rejection)
        assertEquals("99", state.pageInput)
        // And the corrected number is then an ordinary successful jump.
        assertEquals(PdfTocJump.GoTo(99), state.submit(120))
        assertFalse(state.isOpen)
    }

    @Test
    fun `dismissing resets the field and the message`() {
        val state = PdfTocSheetState()
        state.open()
        state.updateInput("abc")
        state.submit(120)

        state.dismiss()

        assertFalse(state.isOpen)
        assertEquals("", state.pageInput)
        assertNull(state.rejection)
    }
}
