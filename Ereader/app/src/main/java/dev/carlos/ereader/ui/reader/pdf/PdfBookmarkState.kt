package dev.carlos.ereader.ui.reader.pdf

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The bookmark seam between the PDF pager ([dev.carlos.ereader.ui.reader.PdfPager]) and the reader
 * chrome (M6/T3, S3 "Bookmarks UI for the PDF reader").
 *
 * It is the PDF counterpart of `EpubBookmarkState` and answers the same two questions the chrome cannot
 * answer on its own:
 *  - **which page am I on** — as a plain 1-based page ([currentPage]), which is what the toggle's icon
 *    and the stored locator both use;
 *  - **go to this page** — a bookmark row was tapped, and only the pager can scroll.
 *
 * WHY the page is 1-based here while the pager counts from 0: everything the user and the database see
 * counts pages from 1 ("Page 7", `{"page":7}`), so the conversion happens once, at the pager boundary
 * ([updatePage] in, [goToPage] out), instead of at every call site. The pager keeps its own 0-based
 * index for free.
 *
 * WHY the jump is a lambda the pager installs: this holder cannot own a `PagerState` — it is created by
 * `rememberPagerState` inside the document, and gone while the book is still opening. Until a pager
 * exists the lambda is a no-op, which is the honest answer for a tap on a row of a book that has not
 * laid out a page yet.
 */
@Stable
internal class PdfBookmarkState {

    /**
     * The page the user is looking at, 1-based, or null before the pager has reported one.
     *
     * Null is what disables the bookmark toggle: a bookmark must not be created for a page nobody can
     * vouch for, and after a document closes ([clearHandlers]) this returns to null.
     */
    var currentPage: Int? by mutableStateOf(null)
        private set

    /**
     * Installed by the pager while a `PagerState` is alive; receives a **0-based pager index**, because
     * it is handed straight to `PagerState.scrollToPage`.
     */
    internal var jumpToPage: (Int) -> Unit = {}

    /**
     * A bookmark row was tapped (M6/T3): go to [page], its stored 1-based page.
     *
     * A tap before a pager exists is a no-op. A page past the end of the current file (the stored
     * bookmark outlived a replaced, shorter edition) is not clamped here: `PagerState.scrollToPage`
     * already coerces its argument into the document's page range.
     *
     * Since M6/T4 this is also the jump of the table of contents (`PdfTableOfContentsSheet`), because a
     * thumbnail and a bookmark row ask the pager the same thing — "go to this 1-based page" — and one
     * seam for both keeps the 1-based/0-based conversion in exactly one place.
     */
    fun goToPage(page: Int) {
        jumpToPage(page - 1)
    }

    /**
     * Called by the pager on every page change (and once when it first composes): the live pager index
     * and the document's page count, both of which the pager already has.
     *
     * The page count is what makes this a 1-based page instead of an index: it is the document's own
     * statement about the pages that exist, and `PdfPageRange.clamp` is the same rule the resume page
     * and the slider use. A document without pages (still opening, or empty) reports null rather than
     * "page 1" of nothing.
     */
    internal fun updatePage(pageIndex: Int?, pageCount: Int?) {
        currentPage = when {
            pageIndex == null || pageCount == null || pageCount <= 0 -> null
            else -> PdfPageRange.clamp(pageIndex, pageCount) + 1
        }
    }

    /** The pager is gone: taps must not scroll a dead state, and no page is bookmarked any more. */
    internal fun clearHandlers() {
        jumpToPage = {}
        currentPage = null
    }
}
