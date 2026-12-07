package dev.carlos.ereader.ui.reader.pdf

/**
 * What a submitted "go to page" field means (M6/T4, S4/R15).
 *
 * A sealed result instead of a nullable `Int`: the sheet has to route three different answers
 * (navigate / nothing typed / explain the input), and a nullable page would collapse the last two
 * into "no navigation", which is exactly the case where the user needs to be told why nothing
 * happened.
 */
internal sealed interface PdfTocJump {

    /**
     * The user asked for a page this document has. [page] is 1-based, because that is the number the
     * field holds, the number the cells are labelled with and the number
     * [PdfBookmarkState.goToPage] takes; the single conversion to a pager index lives there.
     */
    data class GoTo(val page: Int) : PdfTocJump

    /**
     * The field is empty (or only whitespace): nothing has been typed yet. Not an error, and
     * deliberately not the same as a rejection, so an empty field never shows a message.
     */
    data object Blank : PdfTocJump

    /** An input the reader refuses, with enough information for the sheet to explain itself. */
    sealed interface Rejection : PdfTocJump

    /** Not a plain page number: letters, decimals, signs, two numbers, non-ASCII digits. */
    data object NotANumber : Rejection

    /**
     * A page number the document does not have (0, one past the last page, a number too large for an
     * `Int`, or any number at all in a document with no pages). Carries [pageCount] so the message can
     * state what the document actually has.
     */
    data class OutOfRange(val pageCount: Int) : Rejection
}

/**
 * The "table of contents" rules of the PDF reader (M6/T4, S4/R15 "Table of contents navigation").
 *
 * The user's decision for R15 (M6 Log L10, verbatim: "Miniaturas + salto a página") is a grid of page
 * thumbnails plus a "go to page" jump — the PDF's visual contents — because `PdfRenderer` exposes no
 * document outline and decision D3 forbids a third-party PDF library that might. The progress slider
 * that R15 also mentions already exists and stays exactly as it is.
 *
 * Two rules live here, and both are pure so a JVM test can pin them without Compose or a device:
 *
 *  - **the grid's shape**: one cell per page, addressed by index, labelled one-based;
 *  - **the jump**: what a typed page number means.
 *
 * WHY the jump REJECTS out-of-range input instead of clamping it: a page is an exact location, so
 * turning a typed "999" into page 120 lands the reader somewhere they did not ask for and gives no
 * signal that anything was adjusted — it reads as a successful jump to a page that happens to look
 * wrong. Rejecting with "this document has 120 pages" and leaving the reader where it was is the only
 * answer that cannot be mistaken for the page the user asked for. Same for the input itself: only
 * ASCII digits are a page, so `3.5`, `-4` and `1e3` are explained rather than silently coerced.
 *
 * This object knows nothing about Compose, the pager or Bitmaps.
 */
internal object PdfTableOfContents {

    /**
     * The number of cells in the thumbnail grid for a document with [pageCount] pages.
     *
     * A count, not a list, on purpose: `LazyVerticalGrid` asks for a count and reports which indices
     * it needs, so opening the contents of a 500-page PDF composes the dozen cells on screen and
     * nothing else. Building a page list here would make that laziness depend on how the caller uses
     * it instead of being guaranteed by the shape of the API.
     *
     * A not-yet-known count (0) and the never-reported negative case both answer 0: the grid refuses a
     * negative item count, and a document with no pages has nothing to show.
     */
    fun cellCount(pageCount: Int): Int = pageCount.coerceAtLeast(0)

    /**
     * The 1-based page number of the cell at 0-based [index], or null when that cell is not a page of
     * this document.
     *
     * Null rather than a clamp: a cell outside `0 until pageCount` cannot be asked for by a lazy grid,
     * so if it ever is, the honest answer is "no page" instead of a neighbouring one. This is the
     * boundary twin of [PdfBookmarkState.updatePage] — the grid is indexed like the pager (0-based)
     * and everything the user reads counts from 1.
     */
    fun pageNumber(index: Int, pageCount: Int): Int? =
        if (index >= 0 && index < pageCount) index + 1 else null

    /**
     * What the "go to page" field holding [text] means for a document with [pageCount] pages.
     *
     * The accepted shape is deliberately narrow — optional surrounding whitespace around ASCII digits,
     * leading zeros allowed — because it is the same rounded format every PDF viewer accepts for a page
     * and because everything else (`3.5`, `-4`, `+3`, `1e3`, `12 13`, Arabic-Indic digits) is either a
     * typo or a different notation, and a reader that guesses is worse than one that asks.
     *
     * The number is 1-based: the user reads "12 / 120" under the page and types `12`.
     */
    fun jump(text: String, pageCount: Int): PdfTocJump {
        val digits = text.trim()
        if (digits.isEmpty()) return PdfTocJump.Blank

        // `it in '0'..'9'` instead of `isDigit()`: Kotlin's `Char.isDigit` is Unicode-aware, so it
        // accepts digits this parser cannot convert and the input would fall through as "too large"
        // instead of "not a page number" — a wrong message for a wrong reason.
        if (!digits.all { it in '0'..'9' }) return PdfTocJump.NotANumber

        // null here is an overflow (more digits than fit in an Int), which is a number the document
        // certainly does not have, not an unparsable one.
        val page = digits.toIntOrNull() ?: return PdfTocJump.OutOfRange(pageCount)

        if (pageCount <= 0 || page < 1 || page > pageCount) return PdfTocJump.OutOfRange(pageCount)
        return PdfTocJump.GoTo(page)
    }
}
