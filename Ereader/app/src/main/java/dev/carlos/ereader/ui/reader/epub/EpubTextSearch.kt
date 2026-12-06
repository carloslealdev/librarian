// Readium's search API is still marked experimental upstream (M4/L3-c), like the navigator types.
@file:OptIn(ExperimentalReadiumApi::class)

package dev.carlos.ereader.ui.reader.epub

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.search.isSearchable
import org.readium.r2.shared.publication.services.search.search

/**
 * One batch of matches as the engine hands them over: the matches of a single resource, plus the
 * total the engine knows so far (null while it does not know yet).
 */
internal data class EpubSearchBatch(
    val results: List<EpubSearchResult>,
    val totalCount: Int?,
)

/**
 * The in-book search engine of the EPUB reader (M4/T6, S5/R18), as a thin wrapper around Readium's
 * **experimental** API.
 *
 * WHY a wrapper class instead of calling Readium from the host: `@ExperimentalReadiumApi` means the
 * shape can change under us in a minor release, and the API is a small but fiddly one — an async
 * iterator that must be closed, a nullable service, a count that is `Int?`, and `Try` around every
 * step. Keeping all of that in one ~40-line class is what would let a stable API replace it without
 * touching the reader. It is also the only place that knows search is an *EPUB* feature: the PDF
 * reader has no text layer in v1 (PRD decision D3) and never reaches this file.
 *
 * WHAT the caller sees: a cold [Flow] of [EpubSearchBatch]es that is cancelled by cancelling its
 * collection. Two leaks this design closes structurally rather than by inspection:
 *  - the `SearchIterator` is closed in a `finally`, so cancelling the flow (a new query, closing the
 *    panel, leaving the reader) closes it even when it is cancelled mid-`next()`;
 *  - the iteration runs on [Dispatchers.Default] through `flowOn`, because `next()` reads and decodes
 *    the book's resources; doing that on the main thread would freeze the page it is scanning.
 */
internal class EpubTextSearch(
    private val publication: Publication,
    /**
     * The chapter title for a resource href, from the table of contents. Passed in (instead of the
     * publication's TOC) because the host has already flattened it once, and re-walking the nav
     * document per match would be a needless parse while the results are streaming.
     */
    private val chapterTitleFor: (String) -> String?,
) {

    /**
     * Whether this publication can be searched at all.
     *
     * Readium installs a search service for reflowable publications; a fixed-layout or DRM-restricted
     * one may not. The chrome disables the action instead of offering a search that cannot work.
     */
    val isAvailable: Boolean get() = publication.isSearchable

    /**
     * The matches for [query], one batch per resource, in document order.
     *
     * `publication.search` returns null when the publication has no search service; the flow then ends
     * without emitting, which the panel renders as "no results". That is the honest answer for the one
     * case where the service disappears after [isAvailable] said yes.
     *
     * A resource that cannot be decoded (`Try` failure) ends the iteration instead of throwing away the
     * matches already collected: a damaged chapter should not erase the results found in the healthy
     * ones. The count reported to the caller stays whatever was collected, and the panel says how many
     * it found — a partial answer that is visible, not a wrong one.
     */
    fun search(query: String): Flow<EpubSearchBatch> = flow {
        val iterator = publication.search(query) ?: return@flow

        try {
            var collected = 0
            while (true) {
                val collection = iterator.next().getOrNull() ?: break
                val results = collection.locators.map(::toResult)

                // `resultCount` is the engine's own total and can exceed what has arrived; the pure
                // model keeps both numbers (see EpubSearchMatches).
                emit(EpubSearchBatch(results = results, totalCount = iterator.resultCount))

                collected += results.size
                if (collected >= EpubSearch.MAX_RESULTS) break
            }
        } finally {
            // One iterator holds open streams into the EPUB container. Not closing it leaks a file
            // descriptor per keystroke — the classic way a search field kills a long reading session.
            iterator.close()
        }
    }.flowOn(Dispatchers.Default)

    /**
     * One Readium match as a row: a title, a snippet, and the locator to jump to.
     *
     * The locator is serialized here, in the engine, so the row carries its own target: a tap navigates
     * with the exact text position the engine reported, without any re-derivation from the snippet.
     */
    private fun toResult(locator: Locator): EpubSearchResult {
        val href = locator.href.toString()
        return EpubSearchResult(
            title = EpubSearch.chapterTitle(
                locatorTitle = locator.title,
                tocTitle = chapterTitleFor(href),
                href = href,
            ),
            snippet = EpubSearch.snippet(
                before = locator.text.before,
                highlight = locator.text.highlight,
                after = locator.text.after,
            ),
            locator = EpubLocatorJson.encode(locator),
        )
    }
}
