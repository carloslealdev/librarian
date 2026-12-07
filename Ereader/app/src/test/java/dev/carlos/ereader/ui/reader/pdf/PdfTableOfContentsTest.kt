package dev.carlos.ereader.ui.reader.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the PDF "table of contents" rules (M6/T4, S4/R15 "table of contents navigation").
 *
 * The user's decision for R15 (Log L10 verbatim: "Miniaturas + salto a página") makes the PDF's
 * contents a grid of page thumbnails plus a "go to page" jump. Neither of those is a list of
 * chapters — a PDF has no outline the framework renderer can read — so the two rules that can break
 * a reader live here, without Compose:
 *
 *  - **how many cells the grid has and what each one is called**, which is where an off-by-one turns
 *    "page 500" into "page 501" or the first cell into "Page 0";
 *  - **what a typed page number means**, which is the only place a user can ask the reader for a page
 *    that does not exist.
 *
 * The jump rule is deliberately REJECT-with-a-message instead of clamp: a page is an exact location,
 * so silently turning a typed "999" into page 120 jumps somewhere the user did not ask for and gives
 * no clue that it happened. Rejecting says "this document has 120 pages" and leaves the reader where
 * it was — the only answer that cannot be mistaken for a successful jump.
 */
class PdfTableOfContentsTest {

    @Test
    fun `the grid is asked for one cell per page, never for a materialized page list`() {
        // The laziness rule at the level a JVM test can see it: the grid gets a COUNT and derives one
        // cell at a time, so opening the contents of a 500-page book allocates nothing per page and
        // renders only the cells that are on screen.
        assertEquals(1, PdfTableOfContents.cellCount(1))
        assertEquals(500, PdfTableOfContents.cellCount(500))
        assertEquals(0, PdfTableOfContents.cellCount(0))
        // PdfRenderer never reports a negative count, but the reader asks for a count before the
        // document reports one; a negative item count throws in LazyVerticalGrid, so it cannot pass.
        assertEquals(0, PdfTableOfContents.cellCount(-3))
    }

    @Test
    fun `the cell at a 0-based index is labelled with its 1-based page`() {
        // The single boundary of this feature: the grid is indexed like the pager (0-based) while
        // every page the user reads counts from 1. Both directions come from this one function.
        assertEquals(1, PdfTableOfContents.pageNumber(0, 500))
        assertEquals(2, PdfTableOfContents.pageNumber(1, 500))
        assertEquals(500, PdfTableOfContents.pageNumber(499, 500))
    }

    @Test
    fun `a cell outside the document has no page number at all`() {
        // Null, not a clamped neighbour: a cell that cannot exist must render nothing rather than
        // claim to be "Page 0" or a duplicate of the last page.
        assertNull(PdfTableOfContents.pageNumber(500, 500))
        assertNull(PdfTableOfContents.pageNumber(-1, 500))
        assertNull(PdfTableOfContents.pageNumber(0, 0))
    }

    @Test
    fun `a page the document has becomes a jump to that page`() {
        assertEquals(PdfTocJump.GoTo(1), PdfTableOfContents.jump("1", 120))
        assertEquals(PdfTocJump.GoTo(12), PdfTableOfContents.jump("12", 120))
        assertEquals(PdfTocJump.GoTo(120), PdfTableOfContents.jump("120", 120))
        // Whitespace from a pasted number and a zero-padded one are the same page, not an error.
        assertEquals(PdfTocJump.GoTo(12), PdfTableOfContents.jump("  12 ", 120))
        assertEquals(PdfTocJump.GoTo(7), PdfTableOfContents.jump("007", 120))
    }

    @Test
    fun `an empty field is nothing typed yet, not an error`() {
        // The field starts empty and the sheet is one tap away from a keyboard, so "no text" is the
        // normal state, not a mistake to explain.
        assertEquals(PdfTocJump.Blank, PdfTableOfContents.jump("", 120))
        assertEquals(PdfTocJump.Blank, PdfTableOfContents.jump("   ", 120))
        // Even a document without pages reports Blank for an empty field: there is still nothing to
        // read as a page number, so the "no pages" message would be an answer to a question not asked.
        assertEquals(PdfTocJump.Blank, PdfTableOfContents.jump("", 0))
    }

    @Test
    fun `anything that is not a plain page number is rejected`() {
        // Only ASCII digits make a page: "3.5", "-4", "+3", "1e3", two numbers and non-ASCII digits are
        // all "not a page number", and none of them may reach the pager as a bound.
        listOf("abc", "3.5", "-4", "+3", "1e3", "12 13", "1,3", "\u0663").forEach { input ->
            assertEquals(
                "input `$input` must be rejected as not a page number",
                PdfTocJump.NotANumber,
                PdfTableOfContents.jump(input, 120),
            )
        }
    }

    @Test
    fun `a number outside the document is rejected with the page count, never clamped`() {
        // 0, one past the end and a number too large for an Int all fail the same way, and the
        // rejection carries the page count so the message can say what the document actually has.
        assertEquals(PdfTocJump.OutOfRange(120), PdfTableOfContents.jump("0", 120))
        assertEquals(PdfTocJump.OutOfRange(120), PdfTableOfContents.jump("121", 120))
        assertEquals(PdfTocJump.OutOfRange(120), PdfTableOfContents.jump("99999999999999999999", 120))
        // A document with no pages can be jumped in nowhere: every number is out of range.
        assertEquals(PdfTocJump.OutOfRange(0), PdfTableOfContents.jump("1", 0))
    }

    @Test
    fun `a rejection says what to change and a jump says where to go`() {
        // The two outcomes the sheet routes differently: only GoTo navigates, and only a rejection has
        // a message to show. Anything else would either jump without being asked or explain a jump.
        val rejected = PdfTableOfContents.jump("abc", 120)
        assertTrue("a non-number must be a rejection", rejected is PdfTocJump.Rejection)
        assertTrue("the sheet shows a message for it", rejected is PdfTocJump.NotANumber)

        val outOfRange = PdfTableOfContents.jump("999", 120)
        assertTrue("an out-of-range page must be a rejection", outOfRange is PdfTocJump.Rejection)
        assertEquals("the message needs the real page count", 120, (outOfRange as PdfTocJump.OutOfRange).pageCount)

        val jump = PdfTableOfContents.jump("12", 120)
        assertTrue("a valid page must be a GoTo", jump is PdfTocJump.GoTo)
        assertNotNull((jump as PdfTocJump.GoTo).page)
        assertEquals("a GoTo carries the 1-based page the user typed", 12, jump.page)
    }
}
