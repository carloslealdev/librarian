package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the chapter-position pill data (M6/T2, spec S2: the user's decided format,
 * "capitulo 12 (15/32)" = "Capitulo 12 se refiere al capitulo del libro, y (15/32) se refiere a que
 * nos encontramos en la pagina 15 de 32 que posee el capitulo").
 *
 * The "pages" of a chapter are Readium *logical positions* restricted to the chapter's spine range:
 * reflowable text has no fixed pages (the same chapter re-paginates when the font changes), and
 * Readium 3.4 exposes no visual page count at all. Positions behave like pages and survive every
 * setting change, which is what makes the numbers stable enough to trust.
 */
class EpubChapterPositionTest {

    private fun chapter(id: Int, href: String) =
        EpubTocEntry(id = id, title = "Chapter $id", href = href, depth = 0)

    private fun nested(id: Int, href: String) =
        EpubTocEntry(id = id, title = "Section $id", href = href, depth = 1)

    @Test
    fun `the pill shows the chapter and the page range of that chapter`() {
        // The user's example shape: chapter 2 of 2, page 7 of the 27 the chapter holds.
        val result = EpubChapterPosition.derive(
            chapters = listOf(chapter(0, "c1.xhtml"), chapter(1, "c2.xhtml")),
            spineHrefs = listOf("c1.xhtml", "c2.xhtml", "c3.xhtml"),
            positionCountsPerSpineItem = listOf(5, 15, 12),
            currentHref = "c2.xhtml",
            currentPosition = 12, // 5 pages of chapter 1 + page 7 of chapter 2
        )

        assertEquals(2, result.chapterNumber)
        assertEquals(2, result.chapterCount)
        assertEquals(7, result.pageInChapter)
        assertEquals(27, result.pagesInChapter)
        assertEquals(EpubChapterPosition.Display.CHAPTER_AND_PAGES, result.display)
    }

    @Test
    fun `a chapter that spans several spine items counts all of their pages`() {
        // Chapter 2 starts at c2 and runs to the end of the spine: 15 + 12 = 27 pages.
        val result = EpubChapterPosition.derive(
            chapters = listOf(chapter(0, "c1.xhtml"), chapter(1, "c2.xhtml")),
            spineHrefs = listOf("c1.xhtml", "c2.xhtml", "c3.xhtml"),
            positionCountsPerSpineItem = listOf(5, 15, 12),
            currentHref = "c3.xhtml",
            currentPosition = 30,
        )

        assertEquals(2, result.chapterNumber)
        assertEquals(25, result.pageInChapter) // 30 - 5 pages of chapter 1
        assertEquals(27, result.pagesInChapter)
    }

    @Test
    fun `nested table-of-contents entries do not split a chapter`() {
        // A section inside chapter 2 is not a chapter: the pill still says "chapter 2", and
        // chapterCount only counts top-level entries.
        val result = EpubChapterPosition.derive(
            chapters = listOf(
                chapter(0, "c1.xhtml"),
                chapter(1, "c2.xhtml"),
                nested(2, "c2.xhtml#section"),
                chapter(3, "c3.xhtml"),
            ),
            spineHrefs = listOf("c1.xhtml", "c2.xhtml", "c3.xhtml"),
            positionCountsPerSpineItem = listOf(5, 15, 12),
            currentHref = "c2.xhtml#section",
            currentPosition = 12,
        )

        assertEquals(2, result.chapterNumber)
        assertEquals(3, result.chapterCount)
    }

    @Test
    fun `front matter before the first chapter falls back to the book range`() {
        val result = EpubChapterPosition.derive(
            chapters = listOf(chapter(0, "c2.xhtml")),
            spineHrefs = listOf("c1.xhtml", "c2.xhtml"),
            positionCountsPerSpineItem = listOf(5, 15),
            currentHref = "c1.xhtml",
            currentPosition = 2,
        )

        assertEquals(null, result.chapterNumber)
        assertEquals(2, result.pageInBook)
        assertEquals(20, result.pagesInBook)
        assertEquals(EpubChapterPosition.Display.BOOK_ONLY, result.display)
    }

    @Test
    fun `without a table of contents the pill shows the book range`() {
        val result = EpubChapterPosition.derive(
            chapters = emptyList(),
            spineHrefs = listOf("c1.xhtml", "c2.xhtml"),
            positionCountsPerSpineItem = listOf(5, 15),
            currentHref = "c2.xhtml",
            currentPosition = 7,
        )

        assertEquals(null, result.chapterNumber)
        assertEquals(0, result.chapterCount)
        assertEquals(7, result.pageInBook)
        assertEquals(20, result.pagesInBook)
        assertEquals(EpubChapterPosition.Display.BOOK_ONLY, result.display)
    }

    @Test
    fun `without positions the pill shows the chapter alone`() {
        // A publication without a position list (positions() is empty): numbers would be a guess.
        val result = EpubChapterPosition.derive(
            chapters = listOf(chapter(0, "c1.xhtml"), chapter(1, "c2.xhtml")),
            spineHrefs = listOf("c1.xhtml", "c2.xhtml"),
            positionCountsPerSpineItem = emptyList(),
            currentHref = "c2.xhtml",
            currentPosition = null,
        )

        assertEquals(2, result.chapterNumber)
        assertEquals(null, result.pageInChapter)
        assertEquals(null, result.pagesInChapter)
        assertEquals(null, result.pageInBook)
        assertEquals(null, result.pagesInBook)
        assertEquals(EpubChapterPosition.Display.CHAPTER_ONLY, result.display)
    }

    @Test
    fun `with neither a chapter nor positions the pill renders nothing`() {
        // Mirrors the PDF's "render nothing rather than 0/0" rule.
        val result = EpubChapterPosition.derive(
            chapters = emptyList(),
            spineHrefs = emptyList(),
            positionCountsPerSpineItem = emptyList(),
            currentHref = null,
            currentPosition = null,
        )

        assertEquals(EpubChapterPosition.Display.NONE, result.display)
    }

    @Test
    fun `a chapter entry whose href is not in the spine does not break the ranges`() {
        val result = EpubChapterPosition.derive(
            chapters = listOf(
                chapter(0, "cover.xhtml"),
                chapter(1, "gone.xhtml"),
                chapter(2, "c2.xhtml"),
            ),
            spineHrefs = listOf("c1.xhtml", "c2.xhtml", "c3.xhtml"),
            positionCountsPerSpineItem = listOf(5, 15, 12),
            currentHref = "c3.xhtml",
            currentPosition = 30,
        )

        // "gone.xhtml" is skipped as a boundary: c2.xhtml still owns everything after c1.xhtml.
        assertEquals(1, result.chapterNumber)
        assertEquals(25, result.pageInChapter)
        assertEquals(27, result.pagesInChapter)
    }

    @Test
    fun `a chapter whose spine item holds another chapter before it keeps its own boundary`() {
        // Two chapters starting at the same spine item: the earlier one owns the resource, so its
        // range never collapses to zero pages.
        val result = EpubChapterPosition.derive(
            chapters = listOf(chapter(0, "c1.xhtml"), chapter(1, "c1.xhtml#second")),
            spineHrefs = listOf("c1.xhtml", "c2.xhtml"),
            positionCountsPerSpineItem = listOf(5, 15),
            currentHref = "c1.xhtml",
            currentPosition = 3,
        )

        assertEquals(1, result.chapterNumber)
        assertEquals(20, result.pagesInChapter)
    }
}
