package dev.carlos.ereader.ui.reader.epub

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The three states the search panel can be in (M4/T6, S5/R18).
 *
 * [SEARCHING] is separate from "[DONE] with no results" on purpose: an empty list while the engine is
 * still walking the book is not "this book does not contain the word", and telling the user that would
 * be a lie they act on.
 */
internal enum class EpubSearchStatus { IDLE, SEARCHING, DONE, FAILED }

/**
 * The search seam between the EPUB engine ([EpubReaderHost]) and the search panel: M4/T6, S5/R18
 * "Text search inside the book".
 *
 * WHY a state holder and not a callback: the panel *asks* for a search (the user types), while only the
 * host has the publication and a scope that can run the engine's iterator. This object is the
 * vocabulary between them — "here is a query", "here is a batch", "stop" — and it holds only plain
 * values ([EpubSearchMatches], [EpubSearchStatus]), so the panel stays free of Readium types and stays
 * previewable.
 *
 * WHY the handlers are mutable fields: they are installed by the host when a live navigator appears and
 * cleared when it goes away, exactly like `EpubNavigationState`'s jump handlers. Until then a keystroke
 * is a no-op instead of a crash.
 */
@Stable
internal class EpubSearchState {

    /** What the user typed, exactly as typed: the field is theirs, including its inner spacing. */
    var query: String by mutableStateOf("")
        private set

    var status: EpubSearchStatus by mutableStateOf(EpubSearchStatus.IDLE)
        private set

    /** What the results list draws, capped at [EpubSearch.MAX_RESULTS] by the engine's batches. */
    var matches: EpubSearchMatches by mutableStateOf(EpubSearchMatches())
        private set

    /**
     * True once the open publication said it has a search service.
     *
     * The chrome disables the search action until then instead of opening a panel that can only say
     * "this book cannot be searched": a book still opening is not a book without search.
     */
    var available: Boolean by mutableStateOf(false)
        internal set

    /** Installed by the host while a navigator is alive; no-ops otherwise. */
    internal var runSearch: (String) -> Unit = {}
    internal var cancelSearch: () -> Unit = {}

    /**
     * The user typed (or cleared) the field.
     *
     * Clearing stops the engine instead of leaving it to walk a book nobody is waiting for: on a large
     * EPUB that iterator holds resources open and burns battery for a list that will be thrown away.
     * Every new query cancels the previous one for the same reason — the host replaces the search job.
     */
    fun onQueryChange(raw: String) {
        query = raw
        // The previous query's matches are dropped immediately: results for a word that is no longer in
        // the field would be read as results for this one. The list refills as batches arrive.
        matches = EpubSearchMatches()

        val normalized = EpubSearch.normalizeQuery(raw)
        if (normalized == null) {
            cancelSearch()
            status = EpubSearchStatus.IDLE
            return
        }

        status = EpubSearchStatus.SEARCHING
        runSearch(normalized)
    }

    /** One batch arrived from the engine (called by the host, off the search field's thread). */
    internal fun onBatch(batch: EpubSearchBatch) {
        matches = matches.plus(batch.results, batch.totalCount)
    }

    /** The engine reached the end of the book (or the cap) without failing. */
    internal fun onFinished() {
        status = EpubSearchStatus.DONE
    }

    /** The engine threw: the panel says so instead of showing an empty list as an answer. */
    internal fun onFailed() {
        status = EpubSearchStatus.FAILED
    }

    /** The panel is closed: stop the search and forget the query, so reopening starts clean. */
    fun reset() {
        cancelSearch()
        query = ""
        status = EpubSearchStatus.IDLE
        matches = EpubSearchMatches()
    }

    /** The navigator is gone (the publication closed): a keystroke must not reach a dead engine. */
    internal fun clearHandlers() {
        cancelSearch()
        // A cancelled search never reaches onFinished(), so without this the panel would spin for ever
        // after the rendition is recreated (a settings change can do that, M4/T5) with a live sheet.
        if (status == EpubSearchStatus.SEARCHING) status = EpubSearchStatus.IDLE
        runSearch = {}
        cancelSearch = {}
        available = false
    }
}
