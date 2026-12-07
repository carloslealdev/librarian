package dev.carlos.ereader.ui.reader.pdf

import dev.carlos.ereader.data.local.BookmarkEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** PDF bookmark boundary + cross-format probes (M6/T3, S3; P2/P3 of verification). */
class PdfBookmarkStateProbeTest {

    private fun state(): Pair<PdfBookmarkState, MutableList<Int>> {
        val s = PdfBookmarkState()
        val captured = mutableListOf<Int>()
        s.jumpToPage = { captured.add(it) }
        return s to captured
    }

    @Test fun `a 0-based pager index becomes a 1-based page`() {
        val (s, _) = state(); s.updatePage(0, 10); assertEquals(1, s.currentPage)
        s.updatePage(4, 10); assertEquals(5, s.currentPage)
        s.updatePage(9, 10); assertEquals(10, s.currentPage)
    }

    @Test fun `a page outside the document or an unknown one is never reported`() {
        val (s, _) = state()
        s.updatePage(20, 10); assertEquals(10, s.currentPage)
        s.updatePage(-3, 10); assertEquals(1, s.currentPage)
        s.updatePage(3, 0); assertNull(s.currentPage)
        s.updatePage(0, 5); s.updatePage(null, 5); assertNull(s.currentPage)
        s.updatePage(0, 5); s.clearHandlers(); assertNull(s.currentPage)
    }

    @Test fun `goToPage hands the pager a 0-based index`() {
        val (s, captured) = state()
        s.goToPage(7); s.goToPage(1); s.goToPage(10)
        assertEquals(listOf(6, 0, 9), captured)
    }

    @Test fun `encode and decode agree on the boundaries`() {
        assertEquals("{\"page\":1}", PdfBookmarks.encode(1))
        assertEquals("{\"page\":4000}", PdfBookmarks.encode(4000))
        assertEquals(1, PdfBookmarks.decodePage(PdfBookmarks.encode(1)))
        assertEquals(4000, PdfBookmarks.decodePage(PdfBookmarks.encode(4000)))
        assertNull(PdfBookmarks.decodePage(PdfBookmarks.encode(0)))
    }

    @Test fun `findAt takes the largest id at duplicates in any order`() {
        val a = PdfBookmarkEntry(5, "", null, 1, PdfBookmarks.encode(3), 3)
        val b = PdfBookmarkEntry(2, "", null, 1, PdfBookmarks.encode(3), 3)
        val c = PdfBookmarkEntry(9, "", null, 1, PdfBookmarks.encode(3), 3)
        assertEquals(9L, PdfBookmarks.findAt(listOf(a, b, c), 3))
        assertEquals(9L, PdfBookmarks.findAt(listOf(c, b, a), 3))
    }

    @Test fun `newestFirst orders by day then by id descending`() {
        val rows = listOf(
            PdfBookmarkEntry(7, "", null, 50, PdfBookmarks.encode(1), 1),
            PdfBookmarkEntry(2, "", null, 90, PdfBookmarks.encode(2), 2),
            PdfBookmarkEntry(8, "", null, 90, PdfBookmarks.encode(3), 3),
            PdfBookmarkEntry(1, "", null, 91, PdfBookmarks.encode(4), 4),
        )
        assertEquals(listOf(1L, 8L, 2L, 7L), PdfBookmarks.newestFirst(rows).map { it.id })
    }

    @Test fun `an EPUB Readium locator row is dropped by the PDF mapping`() {
        val epub = BookmarkEntity(1, "book",
            "{\"href\":\"/OEBPS/ch1.xhtml\",\"type\":\"text/html\",\"locations\":{\"progression\":0.2}}",
            "Capitulo 1", 20_612)
        assertEquals(emptyList<PdfBookmarkEntry>(), listOf(epub).toPdfBookmarkEntries())
    }

    @Test fun `mixed rows keep only the PDF ones`() {
        val rows = listOf(
            BookmarkEntity(1, "book", "{\"page\":12}", "", 1),
            BookmarkEntity(2, "book", "{\"href\":\"a.xhtml\",\"type\":\"text/html\"}", "Ch", 2),
            BookmarkEntity(3, "book", "{\"page\":3}", "", 3),
        )
        val out = rows.toPdfBookmarkEntries()
        assertEquals(listOf(3L, 1L), out.map { it.id })
        assertEquals(listOf(3, 12), out.map { it.page })
    }

    @Test fun `a wider object with other fields is not read as a page`() {
        assertNull(PdfBookmarks.decodePage("{\"page\":7,\"note\":\"x\"}"))
        assertEquals(7, PdfBookmarks.decodePage("{\"page\":07}"))
    }
}
