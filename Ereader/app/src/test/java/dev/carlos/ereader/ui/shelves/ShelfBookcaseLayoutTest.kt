package dev.carlos.ereader.ui.shelves

import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import dev.carlos.ereader.model.ShelfBook
import dev.carlos.ereader.model.ShelfDisplayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bookcase's arrangement rules (M9/T5, S5), pinned on the JVM.
 *
 * WHY pure functions: how books pack onto a board, how wide a spine is next to a cover, and how tall a
 * spine stands are the parts of the cozy bookcase that a JVM test can hold down. The composable only
 * paints what these rules return, so a device is not needed to prove a shelf with ten books becomes
 * readable rows instead of a squeezed single board.
 */
class ShelfBookcaseLayoutTest {

    private fun shelfBook(id: String, mode: ShelfDisplayMode): ShelfBook = ShelfBook(
        book = Book(
            id = id,
            title = "Title $id",
            author = "Author",
            language = "en",
            format = BookFormat.EPUB,
            fileSizeLabel = "1 MB",
        ),
        displayMode = mode,
    )

    @Test
    fun `spines are narrow and covers keep the library's 2 by 3 box`() {
        val spine = ShelfDisplayMode.SPINE.bookWidthDp()
        val cover = ShelfDisplayMode.COVER.bookWidthDp()

        assertEquals("the spine width is the pinned rule", ShelfBookcaseMetrics.SPINE_WIDTH_DP, spine)
        assertEquals("the cover width is the pinned rule", ShelfBookcaseMetrics.COVER_WIDTH_DP, cover)
        assertTrue("a spine is narrower than a front cover: $spine vs $cover", spine < cover)
        assertEquals("the cover box keeps the library's 2:3 proportion", 2f / 3f, ShelfBookcaseMetrics.COVER_ASPECT_RATIO, 0f)
        // The board must be tall enough for the tallest cover, or a cover would stand over its row.
        val coverHeight = cover / ShelfBookcaseMetrics.COVER_ASPECT_RATIO
        assertTrue(
            "a cover (${coverHeight}dp) fits the row height (${ShelfBookcaseMetrics.ROW_MIN_HEIGHT_DP}dp)",
            coverHeight <= ShelfBookcaseMetrics.ROW_MIN_HEIGHT_DP,
        )
    }

    @Test
    fun `an empty shelf packs into no rows`() {
        assertEquals(emptyList<List<ShelfBook>>(), packShelfRows(emptyList(), availableWidthDp = 320f))
    }

    @Test
    fun `books that fit on one board stay on one row in shelf order`() {
        val books = listOf(
            shelfBook("a", ShelfDisplayMode.SPINE),
            shelfBook("b", ShelfDisplayMode.SPINE),
            shelfBook("c", ShelfDisplayMode.SPINE),
        )

        val rows = packShelfRows(books, availableWidthDp = 200f)

        assertEquals("three spines fit one board", 1, rows.size)
        assertEquals(listOf("a", "b", "c"), rows.single().map { it.book.id })
    }

    @Test
    fun `an exact fit stays on one board and one dp less pushes the last book to the next`() {
        val books = listOf(
            shelfBook("a", ShelfDisplayMode.SPINE),
            shelfBook("b", ShelfDisplayMode.SPINE),
        )
        val exact = ShelfDisplayMode.SPINE.bookWidthDp() * 2 + ShelfBookcaseMetrics.BOOK_GAP_DP

        assertEquals("the exact fit stays together", 1, packShelfRows(books, availableWidthDp = exact).size)
        assertEquals(
            "one dp short starts a second board",
            listOf(listOf("a"), listOf("b")),
            packShelfRows(books, availableWidthDp = exact - 1f).map { row -> row.map { it.book.id } },
        )
    }

    @Test
    fun `a cover wider than the whole board still gets its own row and is never dropped`() {
        val books = listOf(
            shelfBook("a", ShelfDisplayMode.COVER),
            shelfBook("b", ShelfDisplayMode.COVER),
        )

        val rows = packShelfRows(books, availableWidthDp = 40f)

        assertEquals("each oversized book stands alone", 2, rows.size)
        assertEquals(listOf(listOf("a"), listOf("b")), rows.map { row -> row.map { it.book.id } })
    }

    @Test
    fun `every book lands in exactly one row in its original order`() {
        val books = (1..10).map { index ->
            shelfBook(
                id = "book-$index",
                mode = if (index % 3 == 0) ShelfDisplayMode.COVER else ShelfDisplayMode.SPINE,
            )
        }

        val rows = packShelfRows(books, availableWidthDp = 240f)

        assertTrue("ten books need more than one board at 240dp: ${rows.size}", rows.size > 1)
        assertTrue("no row may be empty", rows.none { it.isEmpty() })
        assertEquals(
            "no book may be lost or duplicated across the boards",
            books.map { it.book.id },
            rows.flatten().map { it.book.id },
        )
        rows.forEach { row ->
            val used = row.sumOf { it.displayMode.bookWidthDp().toDouble() }.toFloat() +
                ShelfBookcaseMetrics.BOOK_GAP_DP * (row.size - 1)
            assertTrue(
                "a single-book row may overflow the board, a multi-book row may not: $used vs 240",
                row.size == 1 || used <= 240f,
            )
        }
    }

    @Test
    fun `the packing follows each link's stored display mode`() {
        val spine = shelfBook("a", ShelfDisplayMode.SPINE)
        val asCover = spine.copy(displayMode = ShelfDisplayMode.COVER)
        // Exactly two spines plus their gutter fit; the same book as a cover takes 84dp, so its
        // neighbour no longer fits beside it.
        val budget = ShelfDisplayMode.SPINE.bookWidthDp() * 2 + ShelfBookcaseMetrics.BOOK_GAP_DP

        assertEquals(
            "two spines fit the budget",
            1,
            packShelfRows(listOf(spine, shelfBook("b", ShelfDisplayMode.SPINE)), budget).size,
        )
        assertEquals(
            "the same book as a cover no longer fits beside its neighbour",
            2,
            packShelfRows(listOf(asCover, shelfBook("b", ShelfDisplayMode.SPINE)), budget).size,
        )
    }

    @Test
    fun `spine heights stay in a stable bounded band and actually vary`() {
        val ids = (1..60).map { "book-$it" }
        val heights = ids.map { id -> spineHeightDp(id) }

        ids.forEach { id ->
            val height = spineHeightDp(id)
            assertTrue("$id: $height dp is at least the minimum", height >= ShelfBookcaseMetrics.SPINE_MIN_HEIGHT_DP)
            assertTrue("$id: $height dp stays inside the tallest band", height <= ShelfBookcaseMetrics.SPINE_MAX_HEIGHT_DP)
            assertEquals("$id: the height is derived from the stable id", height, spineHeightDp(id), 0f)
        }
        assertTrue("neighbouring spines must not all be the same height: ${heights.toSet()}", heights.toSet().size >= 3)
    }

    @Test
    fun `spine tones are stable and span the reference's six leathers`() {
        val ids = (1..60).map { "book-$it" }

        ids.forEach { id ->
            assertEquals("the tone is derived from the stable id", spineToneFor(id), spineToneFor(id))
        }
        assertEquals(
            "every reference spine colour is reachable",
            SpineTone.entries.toSet(),
            ids.map { spineToneFor(it) }.toSet(),
        )
        assertEquals("the reference has six spine colours", 6, SpineTone.entries.size)
    }
}
