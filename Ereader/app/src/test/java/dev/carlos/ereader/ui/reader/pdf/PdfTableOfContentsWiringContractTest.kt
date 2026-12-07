package dev.carlos.ereader.ui.reader.pdf

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the PDF table-of-contents wiring (M6/T4, S4/R15).
 *
 * The rules are pinned by [PdfTableOfContentsTest] and [PdfTocSheetStateTest]; what those tests cannot
 * see is *where the grid lives*, and that is the part with a user-visible failure mode:
 *
 *  - the sheet must only exist while it is open. The M5 lesson (S17/R23, restated by the T4 handoff)
 *    is that a Compose node with pointer input intercepts its whole area even when it consumes
 *    nothing, so a contents grid left in the composition would eat the reader's swipes and pinches
 *    while the user is reading a page and no sheet is on screen;
 *  - the grid must stay lazy and reuse the reader's rasterizer. Rendering every page up front turns
 *    "open the contents" of a 500-page PDF into 500 native renders, seconds of blocked work and an
 *    OutOfMemoryError long before the last one;
 *  - the grid must hand the pager a 1-based page through the one existing boundary
 *    ([PdfBookmarkState.goToPage]) instead of doing its own `index - 1` arithmetic.
 *
 * These are contract tripwires over the source text, the same pattern as `EpubChromeWiringContractTest`
 * and `VersionCatalogContractTest`: there is no RED to observe for wiring that does not exist yet, and
 * their job is to make a future refactor fail loudly instead of silently regressing reading.
 */
class PdfTableOfContentsWiringContractTest {

    private val screenFile = File("src/main/java/dev/carlos/ereader/ui/reader/PdfReaderScreen.kt")
    private val sheetFile =
        File("src/main/java/dev/carlos/ereader/ui/reader/pdf/PdfTableOfContentsSheet.kt")

    private val screenText: String by lazy {
        assertTrue("wiring file not found at ${screenFile.absolutePath}", screenFile.exists())
        screenFile.readText()
    }

    private val sheetText: String by lazy {
        assertTrue("sheet file not found at ${sheetFile.absolutePath}", sheetFile.exists())
        sheetFile.readText()
    }

    @Test
    fun `the contents sheet is composed only while it is open`() {
        // Composed inside a guard on the sheet state: closed means the grid is not in the composition
        // at all, so there is nothing over the pager that could claim a swipe or a pinch.
        assertTrue(
            "the sheet must be gated on PdfTocSheetState.isOpen",
            screenText.contains("if (tocState.isOpen)"),
        )
        assertTrue(
            "the guarded branch must compose the contents sheet",
            screenText.contains("PdfTableOfContentsSheet("),
        )
    }

    @Test
    fun `the grid is lazy and reuses the reader's rasterizer and cache`() {
        // One cell per page, derived from the count — never a list of rendered pages.
        assertTrue(
            "the grid item count must come from PdfTableOfContents.cellCount",
            sheetText.contains("PdfTableOfContents.cellCount("),
        )
        assertTrue(
            "the page number of a cell must come from PdfTableOfContents.pageNumber",
            sheetText.contains("PdfTableOfContents.pageNumber("),
        )
        assertTrue(
            "the grid must be lazy: a 500-page document may not render 500 thumbnails up front",
            sheetText.contains("LazyVerticalGrid("),
        )
        assertFalse(
            "the grid must not build a page list up front: a count is what keeps a 500-page book cheap",
            Regex("\\(0 until pageCount\\)").containsMatchIn(sheetText) ||
                Regex("List\\(pageCount\\)").containsMatchIn(sheetText),
        )
        // Same engine as the pages themselves (decision D3: no third-party PDF library), and the same
        // cache machinery, so a thumbnail is rendered once and reused across opens.
        assertTrue(
            "thumbnails must be rasterized by the existing PdfPageRenderer",
            sheetText.contains("renderer.renderPage("),
        )
        assertTrue(
            "thumbnails must be cached in a PdfPageCache",
            sheetText.contains("PdfPageCache<Int, Bitmap>"),
        )
        assertFalse(
            "no other PDF rendering path may sneak in (D3 forbids third-party PDF libraries)",
            sheetText.contains("PdfRenderer(") || sheetText.contains("openPage("),
        )
    }

    @Test
    fun `the sheet adds no gesture layer of its own`() {
        // A grid inside a sheet is a fine place for taps (it is not over the pager), but pointer input
        // here would mean someone re-implemented swipes inside the contents. Taps come from
        // `clickable` on the cell, which keeps accessibility and the ripple working.
        listOf(
            "pointerInput(",
            "detectTapGestures(",
            "awaitEachGesture(",
            "Modifier.draggable(",
        ).forEach { forbidden ->
            assertFalse(
                "the contents sheet must not install `$forbidden`: taps belong to clickable cells",
                sheetText.contains(forbidden),
            )
        }
    }

    @Test
    fun `a tapped thumbnail reaches the pager through the one 1-based boundary`() {
        // Cells and the "go to page" field both speak 1-based pages, exactly like a bookmark row; the
        // 1-based -> 0-based conversion stays in PdfBookmarkState.goToPage.
        assertTrue(
            "a tap must navigate through the existing seam",
            screenText.contains("bookmarkState.goToPage("),
        )
        assertFalse(
            "no second 1-based/0-based conversion may appear in the screen",
            screenText.contains("goToPage(page - 1)") || screenText.contains("goToPage(index"),
        )
    }
}
