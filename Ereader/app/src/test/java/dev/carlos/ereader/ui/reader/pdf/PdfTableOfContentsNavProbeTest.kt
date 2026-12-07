package dev.carlos.ereader.ui.reader.pdf

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Independent verifier probes for T4 (S4/R15 "Miniaturas + salto a página"), closing the two gaps
 * the declared `Risk: item 6` leaves open on the JVM side:
 *  - a rejected input must never reach the pager — the gate lives in the sheet's submit lambda and
 *    no existing test pinned it;
 *  - the 1-based/0-based conversion must live only in PdfBookmarkState.goToPage, never in the sheet.
 * Plus a direct re-check of the ASCII-digit guard over every Unicode digit Kotlin's Char.isDigit
 * accepts, and the exact boundary of the reject-not-clamp rule.
 */
class PdfTableOfContentsNavProbeTest {

    private val sheetFile =
        File("src/main/java/dev/carlos/ereader/ui/reader/pdf/PdfTableOfContentsSheet.kt")
    private val sheetText: String by lazy {
        assertTrue("sheet file not found at ${sheetFile.absolutePath}", sheetFile.exists())
        sheetFile.readText()
    }

    @Test
    fun `a rejected input can never reach the pager because the sheet navigates only on GoTo`() {
        assertTrue(
            "the submit path must gate navigation on a successful jump",
            sheetText.contains("if (outcome is PdfTocJump.GoTo) onJump(outcome.page)"),
        )
        // Every other mention of onJump must be a parameter, an assignment or a comment — the only
        // *call* in the whole file is the gated one above, so a rejection has no path to the pager.
        assertEquals(
            "exactly one onJump call site, gated on GoTo",
            1,
            Regex("""onJump\(""").findAll(sheetText).count(),
        )
    }

    @Test
    fun `the sheet never converts the 1-based page itself`() {
        listOf(
            Regex("""page\s*-\s*1"""),
            Regex("""page\s*\+\s*1"""),
            Regex("""pageIndex\s*-"""),
            Regex("""goToPage\("""),
            Regex("""scrollToPage\("""),
        ).forEach { forbidden ->
            assertFalse(
                "the sheet must not do index arithmetic or talk to the pager: $forbidden",
                forbidden.containsMatchIn(sheetText),
            )
        }
    }

    @Test
    fun `every unicode digit that Kotlin calls a digit is still not a page`() {
        var checked = 0
        for (c in Char.MIN_VALUE..Char.MAX_VALUE) {
            if (c.isDigit() && c !in '0'..'9') {
                checked++
                assertEquals(
                    "U+%04X must be NotANumber".format(c.code),
                    PdfTocJump.NotANumber,
                    PdfTableOfContents.jump(c.toString(), 120),
                )
            }
        }
        assertTrue("the guard must actually be exercised by some non-ASCII digit", checked > 0)
    }

    @Test
    fun `the exact last page is a jump and one past it is a rejection`() {
        assertEquals(PdfTocJump.GoTo(120), PdfTableOfContents.jump("120", 120))
        assertEquals(PdfTocJump.OutOfRange(120), PdfTableOfContents.jump("121", 120))
        assertEquals(PdfTocJump.OutOfRange(120), PdfTableOfContents.jump("1200", 120))
        // Int limits: the largest page an Int can hold still overflows into a rejection, never a jump.
        assertEquals(
            PdfTocJump.GoTo(Int.MAX_VALUE),
            PdfTableOfContents.jump(Int.MAX_VALUE.toString(), Int.MAX_VALUE),
        )
        assertEquals(
            PdfTocJump.OutOfRange(Int.MAX_VALUE),
            PdfTableOfContents.jump("2147483648", Int.MAX_VALUE),
        )
    }
}
