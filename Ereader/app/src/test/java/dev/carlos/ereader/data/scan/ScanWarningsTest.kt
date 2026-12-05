package dev.carlos.ereader.data.scan

import dev.carlos.ereader.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the warning texts (S7 / PRD R6).
 *
 * The strings are asserted verbatim: they are shown to the user in the library banner, so
 * they are part of the contract, not an implementation detail. One warning per skipped file,
 * never one warning per folder entry — a folder with 20 broken files must not produce one
 * giant message.
 */
class ScanWarningsTest {

    @Test
    fun `broken epub warning names the file and the reason`() {
        assertEquals(
            """Skipped "damaged.epub" (unreadable EPUB structure)""",
            ScanWarnings.brokenFile("damaged.epub", BookFormat.EPUB),
        )
    }

    @Test
    fun `broken pdf warning names the file and the reason`() {
        assertEquals(
            """Skipped "scanned-page.pdf" (unreadable PDF structure)""",
            ScanWarnings.brokenFile("scanned-page.pdf", BookFormat.PDF),
        )
    }

    @Test
    fun `unreadable folder warning names the folder`() {
        assertEquals(
            """Skipped folder "Sci-Fi" (it could not be read)""",
            ScanWarnings.unreadableFolder("Sci-Fi"),
        )
    }
}
