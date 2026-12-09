package dev.carlos.ereader.ui.reader.epub

import dev.carlos.ereader.data.local.AnnotationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the annotation rules of the EPUB reader (M6/T10b, S10/R19 "Highlights + notes").
 *
 * The rows live in Room (`annotations`, v7) and the reader draws them as Readium decorations, so what
 * is tested here is everything the app decides on its own: what a list row is *called*, in which order
 * the list is shown, when a selection counts as a note instead of a plain highlight, and what happens
 * to a row whose locator cannot be decoded.
 *
 * The decoded locator is injected (`isDecodable`) because decoding it needs `org.json`, which is a
 * stubbed Android class in a JVM unit test (the same boundary [EpubLocatorJson] documents) — the rule
 * being tested is "drop what does not decode", not Readium's parser.
 */
class EpubAnnotationsTest {

    // --- what a row is called ----------------------------------------------------------------

    @Test
    fun `a plain highlight is labelled with the text the user selected`() {
        assertEquals(
            "the sandworm rose",
            EpubAnnotations.label(note = null, selectedText = "the sandworm rose"),
        )
    }

    @Test
    fun `a note is labelled with the note, not with the quote`() {
        // S10: a note *is* a highlight plus text. The list is scanned for "what did I write", so the
        // note is the label and the quote becomes the second line.
        assertEquals(
            "this is where the worm eats the ship",
            EpubAnnotations.label(note = "this is where the worm eats the ship", selectedText = "the sandworm rose"),
        )
        assertEquals(
            "the sandworm rose",
            EpubAnnotations.detail(note = "this is where the worm eats the ship", selectedText = "the sandworm rose"),
        )
    }

    @Test
    fun `a highlight has no second line`() {
        // Nothing to add: repeating the quote under itself would double every row's height for no
        // information.
        assertNull(EpubAnnotations.detail(note = null, selectedText = "the sandworm rose"))
    }

    @Test
    fun `a blank note is a plain highlight`() {
        // The repository normalises an empty note to NULL, but the column is free text: a hand-edited
        // or future-written row must not render as a note with an empty body (and must not get the
        // note tint, see EpubAnnotationTints).
        assertEquals("the sandworm rose", EpubAnnotations.label(note = "   ", selectedText = "the sandworm rose"))
        assertNull(EpubAnnotations.detail(note = "   ", selectedText = "the sandworm rose"))
        assertNull(EpubAnnotations.normalizedNote("   "))
        assertNull(EpubAnnotations.normalizedNote(""))
        assertNull(EpubAnnotations.normalizedNote(null))
    }

    @Test
    fun `both lines are whitespace-collapsed and clipped with an ellipsis`() {
        // The quote comes out of the HTML with newlines and indentation. A row that renders them raw
        // wraps into an unreadable column of single words.
        assertEquals("And then the sandworm rose", EpubAnnotations.label(note = null, selectedText = "And then the\n   sandworm rose"))

        val long = "w".repeat(400)
        val label = EpubAnnotations.label(note = long, selectedText = long)
        val detail = EpubAnnotations.detail(note = "a note", selectedText = long)

        assertTrue("label longer than its limit: ${label.length}", label.length <= EpubAnnotations.MAX_LABEL_LENGTH)
        assertTrue("a clipped label must announce itself", label.endsWith("…"))
        assertTrue("detail longer than its limit: $detail", detail!!.length <= EpubAnnotations.MAX_LABEL_LENGTH)
        assertTrue("a clipped detail must announce itself", detail.endsWith("…"))
    }

    @Test
    fun `a note keeps its stored text verbatim`() {
        // The user's own words are not "labelled": the editor seeds from the stored value, so trimming
        // here would silently rewrite what they typed.
        assertEquals("  keep my spacing  ", EpubAnnotations.editorSeed(EpubNoteEditorTarget.Existing(7L, "  keep my spacing  ")))
    }

    // --- the order of the list ---------------------------------------------------------------

    @Test
    fun `the list is newest first and ties break on the newest row`() {
        // The order is a display rule (the DAO has no ORDER BY, see AnnotationDao), and the day is a
        // day: two annotations made the same afternoon tie, so the row id breaks the tie and the order
        // stays stable across recompositions.
        val entries = listOf(
            entry(id = 1, day = 20_600),
            entry(id = 3, day = 20_612),
            entry(id = 2, day = 20_612),
            entry(id = 4, day = 20_604),
        )

        assertEquals(listOf(3L, 2L, 4L, 1L), EpubAnnotations.newestFirst(entries).map { it.id })
    }

    // --- stored rows as the reader draws them -------------------------------------------------

    @Test
    fun `rows whose locator cannot be decoded are dropped instead of listed`() {
        // The locator *is* the annotation's target: a corrupt blob can only produce a row that fails
        // to navigate and a decoration that fails to draw. Same decision as `toBookmarkEntries`.
        val rows = listOf(
            row(id = 1, locator = "{\"href\":\"ch1.xhtml\"}"),
            row(id = 2, locator = "garbage"),
            row(id = 3, locator = ""),
            row(id = 4, locator = "{\"href\":\"ch2.xhtml\"}"),
        )

        val entries = EpubAnnotations.entries(rows) { json ->
            json.startsWith("{") && json.contains("href")
        }

        assertEquals(listOf(4L, 1L), entries.map { it.id })
    }

    @Test
    fun `a mapped row keeps its identity, its quote, its note and its day`() {
        val entries = EpubAnnotations.entries(
            listOf(
                row(
                    id = 12,
                    locator = "{\"href\":\"ch3.xhtml\"}",
                    selectedText = "the sandworm rose",
                    note = "the worm",
                    day = 20_611,
                ),
            ),
        ) { true }

        val entry = entries.single()
        assertEquals(12L, entry.id)
        assertEquals("{\"href\":\"ch3.xhtml\"}", entry.locator)
        assertEquals("the sandworm rose", entry.selectedText)
        assertEquals("the worm", entry.note)
        assertEquals(20_611L, entry.createdAtEpochDay)
        assertEquals("the worm", entry.label)
        assertEquals("the sandworm rose", entry.detail)
    }

    @Test
    fun `the mapped list is already in the order the sheet renders`() {
        // One place decides the order: a caller that re-sorts (or that relies on the DAO's row order)
        // would be a second rule.
        val entries = EpubAnnotations.entries(
            listOf(row(id = 1, day = 20_600), row(id = 2, day = 20_612)),
        ) { true }

        assertEquals(listOf(2L, 1L), entries.map { it.id })
    }

    // --- the note editor --------------------------------------------------------------------

    @Test
    fun `a new note starts empty and cannot be saved empty`() {
        val target = EpubNoteEditorTarget.New(EpubAnnotationSelection(locator = "{}", selectedText = "quote"))

        assertEquals("", EpubAnnotations.editorSeed(target))
        assertTrue("an empty \"Note\" action must not create a highlight", !EpubAnnotations.canSaveNote(target, "   "))
        assertTrue("a typed note is savable", EpubAnnotations.canSaveNote(target, "the worm"))
    }

    @Test
    fun `an edited note starts with the stored text and may be cleared`() {
        // Clearing the text is how a note becomes a plain highlight again (S10: the note is nullable),
        // so an edit may always be saved — even with nothing in the field.
        val target = EpubNoteEditorTarget.Existing(id = 3L, note = "the worm")

        assertEquals("the worm", EpubAnnotations.editorSeed(target))
        assertTrue(EpubAnnotations.canSaveNote(target, ""))
        // A highlight can also be opened from the detail sheet ("Add note"): there is nothing stored yet.
        assertEquals("", EpubAnnotations.editorSeed(EpubNoteEditorTarget.Existing(id = 4L, note = null)))
    }

    @Test
    fun `a saved note is stored trimmed and blank means no note`() {
        assertEquals("the worm", EpubAnnotations.normalizedNote("  the worm \n"))
        assertNull(EpubAnnotations.normalizedNote("\n\t "))
    }

    private fun entry(id: Long, day: Long) = EpubAnnotationEntry(
        id = id,
        locator = "{\"id\":$id}",
        selectedText = "quote $id",
        note = null,
        createdAtEpochDay = day,
        label = "quote $id",
        detail = null,
    )

    @Test
    fun `entries stores a blank note as no note`() {
        // The layer that feeds the decorations: label, detail and tint each treat blank as "no note"
        // independently, so entry.note must agree — otherwise the row and its tint disagree.
        val entries = EpubAnnotations.entries(
            listOf(row(id = 1, note = "   "), row(id = 2, note = "the worm")),
        ) { true }

        assertNull(entries.first { it.id == 1L }.note)
        assertEquals("the worm", entries.first { it.id == 2L }.note)
    }

    private fun row(
        id: Long,
        locator: String = "{\"href\":\"ch1.xhtml\"}",
        selectedText: String = "quote $id",
        note: String? = null,
        day: Long = 20_612,
    ) = AnnotationEntity(
        id = id,
        bookId = "book-1",
        locator = locator,
        selectedText = selectedText,
        note = note,
        createdAtEpochDay = day,
    )
}
