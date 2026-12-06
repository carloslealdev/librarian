package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the bookmark rules of the EPUB reader (M4/T6, S6/R16 "Bookmarks").
 *
 * The row itself is stored by Room (instrumented: the migration tripwires live in
 * MigrationContractTest), so what is tested here is everything this app decides on its own: what a
 * bookmark is *called*, in which order the list is shown, and — the one that is easy to get wrong —
 * whether the bookmark button should look "already bookmarked" at the reader's current position.
 */
class EpubBookmarksTest {

    // --- what a bookmark is called -----------------------------------------------------------

    @Test
    fun `the label is the chapter the bookmark was made in`() {
        // The user reads a bookmark list as "Chapter 3", not as "epubcfi(/6/14!/4/2)".
        assertEquals(
            "Chapter 3",
            EpubBookmarks.label(chapterTitle = "Chapter 3", snippet = "the sandworm", href = "OEBPS/ch3.xhtml"),
        )
    }

    @Test
    fun `a very long chapter title is clipped with an ellipsis`() {
        val label = EpubBookmarks.label(
            chapterTitle = "c".repeat(200),
            snippet = null,
            href = "ch1.xhtml",
        )

        assertTrue("label longer than its limit: ${label.length}", label.length <= EpubBookmarks.MAX_LABEL_LENGTH)
        assertTrue("a clipped label must announce itself", label.endsWith("…"))
    }

    @Test
    fun `without a chapter the label is the text at the bookmark`() {
        // Front matter (copyright, dedication) is often missing from the nav document. The sentence
        // the user bookmarked identifies the place far better than the file name does.
        assertEquals(
            "And then the sandworm rose",
            EpubBookmarks.label(
                chapterTitle = null,
                snippet = "And then the\n   sandworm rose",
                href = "OEBPS/front.xhtml",
            ),
        )
    }

    @Test
    fun `without a chapter or a snippet the label is the file name`() {
        assertEquals(
            "ch3.xhtml",
            EpubBookmarks.label(chapterTitle = "  ", snippet = "", href = "OEBPS/ch3.xhtml"),
        )
    }

    @Test
    fun `a label is never a blank string when the href has anything to say`() {
        assertEquals("weird.xhtml", EpubBookmarks.label(chapterTitle = null, snippet = null, href = "weird.xhtml"))
    }

    @Test
    fun `a bookmark with nothing to name it yields an empty label for the UI to replace`() {
        // Defensive: the pure rule cannot reach strings.xml. The sheet substitutes its "Bookmark"
        // fallback, which is why the empty string is the documented contract here.
        assertEquals("", EpubBookmarks.label(chapterTitle = null, snippet = null, href = ""))
    }

    // --- the order of the list ---------------------------------------------------------------

    @Test
    fun `the list is newest first and ties break on the newest row`() {
        // Two bookmarks can be made on the same day (the column is a day, not a timestamp). Breaking
        // the tie on the id keeps the order stable across recompositions instead of letting the DB
        // hand them back in whatever order it likes.
        val entries = listOf(
            entry(id = 1, createdAtEpochDay = 20_600),
            entry(id = 3, createdAtEpochDay = 20_612),
            entry(id = 2, createdAtEpochDay = 20_612),
            entry(id = 4, createdAtEpochDay = 20_604),
        )

        assertEquals(listOf(3L, 2L, 4L, 1L), EpubBookmarks.newestFirst(entries).map { it.id })
    }

    // --- "am I already bookmarked here?" -----------------------------------------------------

    @Test
    fun `the same position is bookmarked regardless of how the href is written`() {
        // The live locator and the stored one can disagree on the leading slash or a fragment: both
        // come from different parts of Readium. The button must not offer to bookmark the same place
        // twice.
        assertTrue(
            EpubBookmarks.samePosition(
                EpubBookmarkPosition(href = "OEBPS/ch1.xhtml", progression = 0.2),
                EpubBookmarkPosition(href = "./OEBPS/ch1.xhtml#top", progression = 0.2),
            ),
        )
    }

    @Test
    fun `a reflow that moves the progression by a hair still counts as the same place`() {
        // A bookmark stores the position from a layout that no longer exists after a font-size
        // change: the same sentence lands a fraction later. Exact equality would make the button
        // offer a duplicate bookmark on every layout change.
        assertTrue(
            EpubBookmarks.samePosition(
                EpubBookmarkPosition(href = "ch1.xhtml", progression = 0.2000),
                EpubBookmarkPosition(href = "ch1.xhtml", progression = 0.2010),
            ),
        )
    }

    @Test
    fun `a different place in the same chapter is not the same bookmark`() {
        assertFalse(
            EpubBookmarks.samePosition(
                EpubBookmarkPosition(href = "ch1.xhtml", progression = 0.10),
                EpubBookmarkPosition(href = "ch1.xhtml", progression = 0.60),
            ),
        )
    }

    @Test
    fun `a position index decides the answer when both sides have one`() {
        // Readium's `positions` are whole publication positions and survive a reflow better than the
        // per-resource progression, so they take precedence when available.
        assertTrue(
            EpubBookmarks.samePosition(
                EpubBookmarkPosition(href = "ch1.xhtml", progression = 0.1, position = 42),
                EpubBookmarkPosition(href = "ch1.xhtml", progression = 0.9, position = 42),
            ),
        )
        assertFalse(
            EpubBookmarks.samePosition(
                EpubBookmarkPosition(href = "ch1.xhtml", progression = 0.5, position = 42),
                EpubBookmarkPosition(href = "ch1.xhtml", progression = 0.5, position = 43),
            ),
        )
    }

    @Test
    fun `two different resources are never the same place`() {
        assertFalse(
            EpubBookmarks.samePosition(
                EpubBookmarkPosition(href = "ch1.xhtml", progression = 0.5),
                EpubBookmarkPosition(href = "ch2.xhtml", progression = 0.5),
            ),
        )
    }

    @Test
    fun `a bookmark at the start of a resource matches a locator without a measure`() {
        // Some locators (a TOC jump, for instance) carry the resource and nothing else. Treating them
        // as "the start of this resource" is the only comparable answer.
        assertTrue(
            EpubBookmarks.samePosition(
                EpubBookmarkPosition(href = "ch1.xhtml"),
                EpubBookmarkPosition(href = "ch1.xhtml"),
            ),
        )
    }

    @Test
    fun `no current position means nothing is bookmarked`() {
        assertNull(EpubBookmarks.findAt(listOf(entry(id = 1)), position = null))
        assertNull(EpubBookmarks.findAt(emptyList(), position = EpubBookmarkPosition(href = "ch1.xhtml")))
    }

    @Test
    fun `the newest bookmark at the current position is the one the toggle removes`() {
        // The list is already newest-first. If the user bookmarked the same page twice (a tolerant
        // match can allow it), removing the newest is what the toggle's "bookmarked" state promised.
        val entries = listOf(
            entry(id = 9, href = "ch1.xhtml", progression = 0.2),
            entry(id = 4, href = "ch1.xhtml", progression = 0.2),
        )

        assertEquals(
            9L,
            EpubBookmarks.findAt(entries, EpubBookmarkPosition(href = "ch1.xhtml", progression = 0.2001)),
        )
    }

    private fun entry(
        id: Long,
        href: String = "ch1.xhtml",
        progression: Double? = null,
        createdAtEpochDay: Long = 20_612,
    ) = EpubBookmarkEntry(
        id = id,
        label = "Chapter 1",
        progressPercent = 10,
        createdAtEpochDay = createdAtEpochDay,
        locator = "{}",
        position = EpubBookmarkPosition(href = href, progression = progression),
    )
}
