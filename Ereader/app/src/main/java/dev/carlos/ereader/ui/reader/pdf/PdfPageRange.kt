package dev.carlos.ereader.ui.reader.pdf

/**
 * Page index helpers shared by the renderer and the pager (M3/T2).
 *
 * Pure on purpose: the renderer needs Android (PdfRenderer, Bitmap), so the index rules — the ones
 * that actually break things when they are off by one — live here where the JVM tests reach them.
 */
object PdfPageRange {

    /**
     * Fits [pageIndex] into `0 until pageCount`.
     *
     * `PdfRenderer.openPage` throws for any index outside the document, and a crash is never the
     * answer for a reader (PRD R6). The clamps matter because the pager index and the document page
     * count come from different places: a restored page can be past the end of an updated file, and
     * a document that reported its page count lazily starts at 0.
     */
    fun clamp(pageIndex: Int, pageCount: Int): Int = when {
        pageCount <= 0 -> 0
        pageIndex < 0 -> 0
        pageIndex > pageCount - 1 -> pageCount - 1
        else -> pageIndex
    }

    /**
     * The "3 / 120" indicator. One-based because users count pages from 1, and empty when the
     * document has no pages so the reader never shows a page that does not exist.
     */
    fun label(currentPage: Int, pageCount: Int): String =
        if (pageCount <= 0) "" else "${clamp(currentPage, pageCount) + 1} / $pageCount"
}
