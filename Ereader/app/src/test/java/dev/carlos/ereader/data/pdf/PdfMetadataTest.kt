package dev.carlos.ereader.data.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

/** JVM tests for the PDF title fallback (S3): the file name is the only metadata source. */
class PdfMetadataTest {

    @Test
    fun `strips extension and separates words on dashes and underscores`() {
        assertEquals("clean code", PdfMetadata.titleFromFileName("clean-code.pdf"))
        assertEquals(
            "Designing Data Intensive Applications",
            PdfMetadata.titleFromFileName("Designing_Data-Intensive_Applications.PDF"),
        )
    }

    @Test
    fun `keeps spaces and punctuation inside the name`() {
        assertEquals(
            "the book (2nd edition)",
            PdfMetadata.titleFromFileName("the book (2nd edition).pdf"),
        )
    }

    @Test
    fun `collapses repeated whitespace`() {
        assertEquals("refactoring 2", PdfMetadata.titleFromFileName("refactoring__2.pdf"))
    }

    @Test
    fun `name without extension is used as-is`() {
        assertEquals("book", PdfMetadata.titleFromFileName("book"))
    }

    @Test
    fun `empty base name falls back to Untitled`() {
        assertEquals("Untitled", PdfMetadata.titleFromFileName(".pdf"))
    }

    @Test
    fun `ignores directory part of a path`() {
        assertEquals("el aleph", PdfMetadata.titleFromFileName("/storage/emulated/0/Books/el-aleph.pdf"))
    }
}
