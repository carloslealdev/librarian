package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Regression probes for the chapter-position pill (M6/T2, S2): the 9 probes the independent
 * verification of commit 8465150 ran in its scratch copy and handed over to be kept (advisories A
 * and B: the clamping/pairing/zero-count rules and the `EpubNavigationState` arrival orderings had
 * no committed test). They complement [EpubChapterPositionTest], which pins the range rules.
 */
class EpubChapterPositionProbeTest {

    private fun chapter(id: Int, href: String) =
        EpubTocEntry(id = id, title = "Chapter $id", href = href, depth = 0)

    /**
     * The verification's fixture: 13 single-resource chapters where chapter 12 (spine index 11)
     * holds 32 logical positions and the rest hold 3 each, so chapter 12 starts after 33 positions.
     */
    private fun fixture13(): Triple<List<EpubTocEntry>, List<String>, List<Int>> {
        val chapters = (1..13).map { chapter(it - 1, "c$it.xhtml") }
        val spine = (1..13).map { "c$it.xhtml" }
        val counts = (1..13).map { if (it == 12) 32 else 3 }
        return Triple(chapters, spine, counts)
    }

    @Test
    fun `user example chapter 12 page 15 of 32`() {
        val (chapters, spine, counts) = fixture13()

        val result = EpubChapterPosition.derive(
            chapters = chapters,
            spineHrefs = spine,
            positionCountsPerSpineItem = counts,
            currentHref = "c12.xhtml",
            currentPosition = 33 + 15,
        )

        assertEquals(12, result.chapterNumber)
        assertEquals(15, result.pageInChapter)
        assertEquals(32, result.pagesInChapter)
        assertEquals(EpubChapterPosition.Display.CHAPTER_AND_PAGES, result.display)
    }

    @Test
    fun `position beyond the total clamps, never 33 of 32`() {
        val (chapters, spine, counts) = fixture13()

        val result = EpubChapterPosition.derive(
            chapters = chapters,
            spineHrefs = spine,
            positionCountsPerSpineItem = counts,
            currentHref = "c12.xhtml",
            currentPosition = 33 + 33,
        )

        assertEquals(32, result.pageInChapter)
    }

    @Test
    fun `position before the chapter start clamps to 1`() {
        val (chapters, spine, counts) = fixture13()

        val result = EpubChapterPosition.derive(
            chapters = chapters,
            spineHrefs = spine,
            positionCountsPerSpineItem = counts,
            currentHref = "c12.xhtml",
            currentPosition = 33,
        )

        assertEquals(1, result.pageInChapter)
    }

    @Test
    fun `counts present but no current position keeps the chapter and nulls the numbers`() {
        val (chapters, spine, counts) = fixture13()

        val result = EpubChapterPosition.derive(
            chapters = chapters,
            spineHrefs = spine,
            positionCountsPerSpineItem = counts,
            currentHref = "c12.xhtml",
            currentPosition = null,
        )

        assertEquals(12, result.chapterNumber)
        assertEquals(null, result.pageInChapter)
        assertEquals(null, result.pagesInChapter)
        assertEquals(EpubChapterPosition.Display.CHAPTER_ONLY, result.display)
    }

    @Test
    fun `a zero-length position list never prints 1 over 0`() {
        val result = EpubChapterPosition.derive(
            chapters = listOf(chapter(0, "c1.xhtml"), chapter(1, "c2.xhtml")),
            spineHrefs = listOf("c1.xhtml", "c2.xhtml"),
            positionCountsPerSpineItem = listOf(0, 0),
            currentHref = "c1.xhtml",
            currentPosition = 1,
        )

        assertEquals(null, result.pageInChapter)
        assertEquals(null, result.pagesInChapter)
        assertEquals(EpubChapterPosition.Display.CHAPTER_ONLY, result.display)
    }

    // The four arrival orderings of EpubNavigationState (TOC, per-spine counts, live position).

    private fun stateWithCounts(): EpubNavigationState {
        val state = EpubNavigationState()
        state.updatePositions(
            spineHrefs = listOf("c1.xhtml", "c2.xhtml", "c3.xhtml"),
            positionCountsPerSpineItem = listOf(5, 15, 12),
        )
        return state
    }

    private val twoChapters = listOf(chapter(0, "c1.xhtml"), chapter(1, "c2.xhtml"))

    @Test
    fun `TOC arriving after the first position still yields a chapter`() {
        val state = stateWithCounts()
        state.updatePosition(href = "c2.xhtml", fragment = null, totalProgression = 0.4, position = 12)
        state.updateTableOfContents(twoChapters)

        assertEquals(2, state.chapterPosition.chapterNumber)
        assertEquals(7, state.chapterPosition.pageInChapter)
        assertEquals(27, state.chapterPosition.pagesInChapter)
    }

    @Test
    fun `positions arriving last restores the chapter that TOC alone could not number`() {
        val state = EpubNavigationState()
        state.updateTableOfContents(twoChapters)
        state.updatePosition(href = "c2.xhtml", fragment = null, totalProgression = 0.4, position = 12)

        // Without the reading order (which arrives with the counts) the TOC cannot be mapped onto
        // chapter ranges yet: no chapter and no numbers — "the chapter that TOC alone could not
        // number". The counts arriving last restore both.
        assertEquals(null, state.chapterPosition.chapterNumber)
        assertEquals(null, state.chapterPosition.pageInChapter)

        state.updatePositions(
            spineHrefs = listOf("c1.xhtml", "c2.xhtml", "c3.xhtml"),
            positionCountsPerSpineItem = listOf(5, 15, 12),
        )

        assertEquals(2, state.chapterPosition.chapterNumber)
        assertEquals(7, state.chapterPosition.pageInChapter)
        assertEquals(27, state.chapterPosition.pagesInChapter)
    }

    @Test
    fun `a page turn on the same resource re-derives the page number`() {
        val state = stateWithCounts()
        state.updateTableOfContents(twoChapters)
        state.updatePosition(href = "c2.xhtml", fragment = null, totalProgression = 0.4, position = 12)
        state.updatePosition(href = "c2.xhtml", fragment = null, totalProgression = 0.5, position = 13)

        assertEquals(2, state.chapterPosition.chapterNumber)
        assertEquals(8, state.chapterPosition.pageInChapter)
    }

    @Test
    fun `front matter stays book-only even after every input lands`() {
        val state = EpubNavigationState()
        state.updatePositions(
            spineHrefs = listOf("c1.xhtml", "c2.xhtml"),
            positionCountsPerSpineItem = listOf(5, 15),
        )
        state.updatePosition(href = "c1.xhtml", fragment = null, totalProgression = 0.1, position = 2)
        state.updateTableOfContents(listOf(chapter(0, "c2.xhtml")))

        assertEquals(null, state.chapterPosition.chapterNumber)
        assertEquals(EpubChapterPosition.Display.BOOK_ONLY, state.chapterPosition.display)
        assertEquals(2, state.chapterPosition.pageInBook)
    }
}
