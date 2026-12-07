package dev.carlos.ereader.ui.reader.pdf

import dev.carlos.ereader.data.local.BookmarkEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JVM tests for the bookmark rules of the PDF reader (M6/T3, S3; PRD R16 "Bookmarks").
 *
 * What the EPUB reader decided with a Readium `Locator` (see [dev.carlos.ereader.ui.reader.epub.EpubBookmarksTest])
 * is decided here with a page number, because a PDF has fixed pages: there is no reflow to survive and
 * no progression to compare, only "which page is this bookmark on".
 *
 * The rules pinned here are the three a screenshot cannot catch: how a page is written into the stored
 * `locator` column (plain TEXT, no Room migration), the order the sheet shows, and whether the toggle
 * should look "already bookmarked" on the page the user is looking at.
 */
class PdfBookmarksTest {

    // --- how a page is stored ----------------------------------------------------------------

    @Test
    fun `a bookmark round-trips its page`() {
        // The stored locator is the only thing a tap can navigate with, so an encode/decode that
        // disagrees with itself turns every bookmark row into a dead tap.
        listOf(1, 2, 7, 42, 120, 999).forEach { page ->
            assertEquals("page $page did not survive the round trip", page, PdfBookmarks.decodePage(PdfBookmarks.encode(page)))
        }
    }

    @Test
    fun `the stored locator is the documented one-field object`() {
        // Pins what is on disk: the `locator` column is plain TEXT reused from the EPUB reader, so a
        // different encoding here is a change to the stored data, not an implementation detail.
        assertEquals("{\"page\":7}", PdfBookmarks.encode(7))
    }

    @Test
    fun `a locator with nothing to decode is not a page`() {
        // Every one of these rows can exist in the table: the column is shared with the EPUB reader
        // (a Readium locator for a reflowable book) and a partial write is possible. None of them may
        // produce a bookmark page.
        assertNull(PdfBookmarks.decodePage(null))
        assertNull(PdfBookmarks.decodePage(""))
        assertNull(PdfBookmarks.decodePage("   "))
        assertNull(PdfBookmarks.decodePage("not json"))
        assertNull(PdfBookmarks.decodePage("{}"))
        assertNull(PdfBookmarks.decodePage("{\"page\":}"))
        assertNull(PdfBookmarks.decodePage("{\"page\":\"3\"}"))
        // A Readium locator: the page key is simply not there, which must not be read as a match.
        assertNull(PdfBookmarks.decodePage("{\"href\":\"/OEBPS/ch1.xhtml\",\"locations\":{\"progression\":0.2}}"))
    }

    @Test
    fun `pages below the first page are not bookmarks`() {
        // PDF pages are 1-based everywhere the user sees them ("Page 1" of a 1-page document), so a
        // stored 0 or a negative number is a broken row, not "page zero".
        assertNull(PdfBookmarks.decodePage("{\"page\":0}"))
        assertNull(PdfBookmarks.decodePage("{\"page\":-4}"))
    }

    @Test
    fun `surrounding whitespace is tolerated`() {
        // The format is single and deterministic, but a row that was written by hand (or re-indented by
        // a `TEXT` edit) should still open the page it names.
        assertEquals(12, PdfBookmarks.decodePage("  {\n  \"page\" : 12 \n}  "))
    }

    // --- the order of the list ---------------------------------------------------------------

    @Test
    fun `the list is newest first and ties break on the newest row`() {
        // The day, not a timestamp, is what the column stores, so two bookmarks made the same afternoon
        // tie. Breaking the tie on the id keeps the order stable across recompositions instead of
        // following whatever order SQLite hands back.
        val entries = listOf(
            entry(id = 1, page = 1, createdAtEpochDay = 20_600),
            entry(id = 3, page = 3, createdAtEpochDay = 20_612),
            entry(id = 2, page = 2, createdAtEpochDay = 20_612),
            entry(id = 4, page = 4, createdAtEpochDay = 20_604),
        )

        assertEquals(listOf(3L, 2L, 4L, 1L), PdfBookmarks.newestFirst(entries).map { it.id })
    }

    // --- "is this page already bookmarked?" ---------------------------------------------------

    @Test
    fun `the bookmark on the current page is the one the toggle removes`() {
        val entries = listOf(entry(id = 1, page = 4), entry(id = 2, page = 5), entry(id = 3, page = 6))

        assertEquals(2L, PdfBookmarks.findAt(entries, page = 5))
    }

    @Test
    fun `a different page is not the same bookmark`() {
        // Unlike the EPUB rule there is no tolerance to apply: pages are exact, so page 5 is never
        // "close enough" to page 6.
        assertNull(PdfBookmarks.findAt(listOf(entry(id = 1, page = 6)), page = 5))
        assertNull(PdfBookmarks.findAt(emptyList(), page = 5))
    }

    @Test
    fun `no current page means nothing is bookmarked`() {
        // Before the pager reports a page (a book that is still opening) the button must not claim a
        // bookmark it cannot vouch for.
        assertNull(PdfBookmarks.findAt(listOf(entry(id = 1, page = 1)), page = null))
    }

    @Test
    fun `the newest bookmark on a page wins`() {
        // Two rows on one page can only come from the pre-toggle past, a hand-edited table, or a write
        // that landed twice. Removing the newest is what the toggle's "bookmarked" state promised, and
        // it has to be true whichever order the list arrives in.
        val entries = listOf(entry(id = 4, page = 7), entry(id = 9, page = 7), entry(id = 2, page = 8))

        assertEquals(9L, PdfBookmarks.findAt(entries, page = 7))
    }

    // --- the stored rows as the sheet draws them ----------------------------------------------

    @Test
    fun `rows that cannot decode are dropped instead of listed`() {
        // A corrupt locator can only produce a row whose tap does nothing, so it is hidden: the same
        // decision the EPUB sheet makes (see `toBookmarkEntries`).
        val entries = listOf(
            entity(id = 1, locator = "{\"page\":4}"),
            entity(id = 2, locator = "garbage"),
            entity(id = 3, locator = "{\"page\":0}"),
            entity(id = 4, locator = "{\"page\":9}"),
        ).toPdfBookmarkEntries()

        assertEquals(listOf(4L, 1L), entries.map { it.id })
        assertEquals(listOf(9, 4), entries.map { it.page })
    }

    @Test
    fun `a mapped row keeps its identity, day and stored label`() {
        // The label is stored empty for a PDF row (it is rendered live from the page number), and the
        // mapping must not invent one: what is stored is what the sheet receives.
        val entry = listOf(
            entity(id = 12, locator = "{\"page\":31}", label = "", createdAtEpochDay = 20_611),
        ).toPdfBookmarkEntries().single()

        assertEquals(12L, entry.id)
        assertEquals(31, entry.page)
        assertEquals(20_611L, entry.createdAtEpochDay)
        assertEquals("", entry.label)
        assertEquals("{\"page\":31}", entry.locator)
        // A PDF bookmark stores a page and nothing else, so there is no total progression to turn into
        // a percentage: the row hides it instead of printing a guess.
        assertNull(entry.progressPercent)
    }

    private fun entry(id: Long, page: Int, createdAtEpochDay: Long = 20_612) = PdfBookmarkEntry(
        id = id,
        label = "",
        progressPercent = null,
        createdAtEpochDay = createdAtEpochDay,
        locator = PdfBookmarks.encode(page),
        page = page,
    )

    private fun entity(
        id: Long,
        locator: String,
        label: String = "",
        createdAtEpochDay: Long = 20_612,
    ) = BookmarkEntity(
        id = id,
        bookId = "book",
        locator = locator,
        label = label,
        createdAtEpochDay = createdAtEpochDay,
    )
}
