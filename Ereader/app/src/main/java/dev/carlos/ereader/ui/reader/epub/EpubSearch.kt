package dev.carlos.ereader.ui.reader.epub

/**
 * The in-book search rules of the EPUB reader (M4/T6, spec S5 / PRD R18 "Text search inside the
 * book (EPUB only; PDF has no text layer in v1 — D3)").
 *
 * WHY the model is plain Kotlin with no Readium types: a `SearchIterator` needs a live publication
 * and a `Locator` serializes through `org.json`, neither of which exists in a JVM unit test. What the
 * app actually owns is what one result row *says* and how many rows the list may hold, so that lives
 * here and is pinned by [EpubSearchTest]. Turning Readium's `LocatorCollection`s into these rows is
 * the thin wrapper in `EpubTextSearch`.
 *
 * WHY the PDF reader has nothing like this: a PDF has no text layer in v1 (PRD decision D3), so
 * "search" there would have to be OCR. Keeping search out of the shared reader package is what stops
 * a later refactor from wiring it into the PDF chrome by accident.
 */
internal object EpubSearch {

    /**
     * How many matches a single search keeps.
     *
     * The engine can answer a common word with thousands of hits; collecting all of them would mean
     * thousands of serialized locators held in composition state and a list nobody scrolls to the end
     * of. 250 is far more than a reader scans in a search panel, and the header says when the list was
     * cut (see [EpubSearchMatches.hasMore]) instead of pretending the book has 250 matches.
     */
    const val MAX_RESULTS = 250

    /** How much text one result row shows, highlight included. */
    const val SNIPPET_LENGTH = 120

    /** The character that marks text cut from a snippet or a label. */
    private const val ELLIPSIS = "…"

    /**
     * The query to hand to the engine, or null when there is nothing worth searching for.
     *
     * WHY trim instead of "return the raw string": a query of spaces matches every space in the book,
     * so the search UI has to be able to tell "the user cleared the field" apart from "the user typed
     * a word". Inner spacing and case are left alone: the engine's options decide case sensitivity,
     * and rewriting the text would make the highlighted match disagree with the field above it.
     */
    fun normalizeQuery(raw: String): String? = raw.trim().takeIf { it.isNotEmpty() }

    /**
     * One result row's text: a little context, the match, and a little more context.
     *
     * The match is protected first (its length is subtracted from the budget before the two context
     * sides get theirs), because a row whose text does not contain the query is worse than a row with
     * no context at all. Anything cut says so with an ellipsis on the side it was cut.
     *
     * The result never exceeds [maxLength] — one row is two lines of text, and an unbounded snippet
     * would let a single match push the rest of the list off the sheet.
     */
    fun snippet(
        before: String?,
        highlight: String?,
        after: String?,
        maxLength: Int = SNIPPET_LENGTH,
    ): String {
        require(maxLength > 0) { "a snippet needs at least one character" }

        val hit = collapseWhitespace(highlight)
        // Two characters are spent on the spaces that separate the three parts.
        val budget = (maxLength - hit.length - 2).coerceAtLeast(0)
        val lead = context(before, budget / 2, fromTheEnd = true)
        val tail = context(after, budget - budget / 2, fromTheEnd = false)

        val joined = listOf(lead, hit, tail)
            .filter { it.isNotEmpty() }
            .joinToString(" ")

        // Only a highlight longer than the whole snippet can reach this clamp; it is clipped like any
        // other text, and the row still shows the beginning of the match.
        return if (joined.length <= maxLength) joined else clip(joined, maxLength)
    }

    /**
     * The title of a result row.
     *
     * Three sources in decreasing order of specificity: the title Readium bundled with the match (the
     * position list's own name for that location), the table of contents entry that owns the resource,
     * and finally the file name. A book without a nav document is legal EPUB, so the last fallback is
     * not hypothetical — and a row labelled "ch3.xhtml" is still tappable, while an empty row is not.
     */
    fun chapterTitle(locatorTitle: String?, tocTitle: String?, href: String): String {
        collapseWhitespace(locatorTitle).takeIf { it.isNotEmpty() }?.let { return it }
        collapseWhitespace(tocTitle).takeIf { it.isNotEmpty() }?.let { return it }
        return EpubTableOfContents.hrefKey(href).substringAfterLast('/').trim()
    }

    /**
     * [text] with every run of whitespace turned into one space and the ends trimmed.
     *
     * EPUB text arrives as HTML: raw it carries the document's indentation and line breaks. Printed as
     * received, a single match would be a dozen blank lines tall.
     */
    fun collapseWhitespace(text: String?): String = text
        ?.replace(WHITESPACE, " ")
        ?.trim()
        .orEmpty()

    /**
     * [text] clipped to [maxLength], with an ellipsis as the last character when something was cut.
     *
     * A clip of one character cannot hold both an ellipsis and text, so it is a bare ellipsis: an
     * empty string would make a row silently blank.
     */
    fun clip(text: String, maxLength: Int): String = when {
        text.length <= maxLength -> text
        maxLength <= 1 -> ELLIPSIS
        else -> text.take(maxLength - 1).trimEnd() + ELLIPSIS
    }

    /** One side of the highlight, cut to [budget] characters with an ellipsis where it was cut. */
    private fun context(raw: String?, budget: Int, fromTheEnd: Boolean): String {
        val text = collapseWhitespace(raw)
        if (text.isEmpty() || budget <= 0) return ""
        if (text.length <= budget) return text

        // The ellipsis itself takes one of the budgeted characters, so the side never outgrows it.
        val keep = budget - 1
        if (keep <= 0) return ELLIPSIS
        return if (fromTheEnd) ELLIPSIS + text.takeLast(keep) else text.take(keep) + ELLIPSIS
    }

    private val WHITESPACE = Regex("\\s+")
}

/**
 * One row of the search results list (S5).
 *
 * [locator] is the Readium `Locator` JSON of the *exact* match, not a chapter href: a tap has to land
 * on the sentence the user searched for, so the row carries its own target and no index arithmetic or
 * `Locator` decoding happens between the tap and the jump. Keeping it a `String` is also what lets
 * this model stay JVM-testable (see [EpubLocatorJson]).
 */
internal data class EpubSearchResult(
    val title: String,
    val snippet: String,
    val locator: String,
)

/**
 * What the results list holds while the engine streams batches (S5).
 *
 * Readium answers a query with an iterator of `LocatorCollection`s — one collection per resource — so
 * the list grows while the user is already reading it. Two numbers matter and they are not the same:
 * [results] is what we collected (capped at [EpubSearch.MAX_RESULTS]) and [totalCount] is what the
 * engine says the book contains. Keeping both is what lets the header say "1,204 results" while the
 * list shows the first 250, instead of quietly under-reporting the book.
 *
 * Immutable on purpose: the state holder swaps one instance for the next, so a recomposition can
 * never observe a half-appended list.
 */
internal data class EpubSearchMatches(
    val results: List<EpubSearchResult> = emptyList(),
    val totalCount: Int = 0,
) {

    val isEmpty: Boolean get() = results.isEmpty()

    /** True when the book has more matches than the list holds (the header must say so). */
    val hasMore: Boolean get() = totalCount > results.size

    /**
     * This list plus [batch], capped at [EpubSearch.MAX_RESULTS].
     *
     * WHY the cap drops from the tail and not the head: matches arrive in document order, so the ones
     * kept are the ones nearest the start of the book — the region a reader searching their way
     * through a book has already passed. Dropping the head would move the list under the reader's
     * finger as it grows.
     *
     * WHY [reportedCount] only ever raises [totalCount]: the engine may report the count late, and a
     * later, smaller number (an engine quirk, or a re-scan) must not make results disappear from a
     * list the user is looking at.
     */
    fun plus(batch: List<EpubSearchResult>, reportedCount: Int? = null): EpubSearchMatches {
        val reported = maxOf(totalCount, reportedCount ?: 0)

        val room = EpubSearch.MAX_RESULTS - results.size
        if (room <= 0) return copy(totalCount = reported)

        val accepted = if (batch.size <= room) batch else batch.subList(0, room)
        val merged = results + accepted

        // The count is never smaller than what is on screen: a header reading "3 results" above four
        // rows would be visibly wrong.
        return EpubSearchMatches(merged, maxOf(reported, merged.size))
    }
}
