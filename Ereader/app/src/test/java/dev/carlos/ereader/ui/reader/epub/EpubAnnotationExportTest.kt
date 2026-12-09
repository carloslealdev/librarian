package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The export format of S10 ("share-intent text export via a pure JVM-tested formatter"), pinned as text
 * so a formatting change can never land silently:
 *
 * ```
 * The Book
 *
 * > the quote, one blockquote line per source line
 * Note: the note
 *
 * > the next quote, in the order the caller passes (the sheet uses newest-first)
 * ```
 *
 * The note label is injected (["Note:"] comes from strings.xml through the UI) because pure rules cannot
 * reach Android resources — the same bargain as [EpubAnnotations.label].
 */
class EpubAnnotationExportTest {

    private fun entry(id: Long, selectedText: String, note: String? = null) = EpubAnnotationEntry(
        id = id,
        locator = "{\"href\":\"ch1.xhtml\"}",
        selectedText = selectedText,
        note = note,
        createdAtEpochDay = 20_612,
        label = note ?: selectedText,
        detail = if (note != null) selectedText else null,
    )

    @Test
    fun `a plain highlight is one quoted block without a note line`() {
        val text = EpubAnnotationExport.shareText(
            bookTitle = "The Book",
            entries = listOf(entry(1, "the worm", note = null)),
            noteLabel = "Note:",
        )
        assertEquals("The Book\n\n> the worm", text)
    }

    @Test
    fun `a note adds one label line under its quote`() {
        val text = EpubAnnotationExport.shareText(
            bookTitle = "The Book",
            entries = listOf(entry(1, "the worm", note = "shai-hulud")),
            noteLabel = "Note:",
        )
        assertEquals("The Book\n\n> the worm\nNote: shai-hulud", text)
    }

    @Test
    fun `a multi line quote keeps every line inside the blockquote`() {
        val text = EpubAnnotationExport.shareText(
            bookTitle = "",
            entries = listOf(entry(1, "line one\nline two", note = null)),
            noteLabel = "Note:",
        )
        assertEquals("> line one\n> line two", text)
    }

    @Test
    fun `entries are separated by one blank line in the order given`() {
        val text = EpubAnnotationExport.shareText(
            bookTitle = "Dune",
            entries = listOf(
                entry(1, "first", note = "a"),
                entry(2, "second", note = null),
            ),
            noteLabel = "Note:",
        )
        assertEquals("Dune\n\n> first\nNote: a\n\n> second", text)
    }

    @Test
    fun `a note without a quote exports only its note line`() {
        val text = EpubAnnotationExport.shareText(
            bookTitle = "Dune",
            entries = listOf(entry(1, "   ", note = "only the note")),
            noteLabel = "Note:",
        )
        assertEquals("Dune\n\nNote: only the note", text)
    }

    @Test
    fun `an annotation with no text at all is skipped`() {
        val text = EpubAnnotationExport.shareText(
            bookTitle = "Dune",
            entries = listOf(entry(1, "  ", note = null), entry(2, "kept", note = null)),
            noteLabel = "Note:",
        )
        assertEquals("Dune\n\n> kept", text)
    }

    @Test
    fun `the export trims quotes and notes and omits a blank header`() {
        val text = EpubAnnotationExport.shareText(
            bookTitle = "  ",
            entries = listOf(entry(1, "  quote  ", note = "  spaced  ")),
            noteLabel = "Note:",
        )
        assertEquals("> quote\nNote: spaced", text)
    }

    @Test
    fun `no annotations export just the title`() {
        assertEquals("Dune", EpubAnnotationExport.shareText("Dune", emptyList(), "Note:"))
    }
}
