package dev.carlos.ereader.ui.reader.epub

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The navigation seam between the EPUB engine ([EpubReaderHost]) and the reading chrome
 * ([EpubReaderScreen]): M4/T4, S4/R15 ("Table of contents navigation + progress slider").
 *
 * WHY a state holder instead of passing the Readium controller up: the controller only exists once
 * the rendition has a viewport, it is recreated by Readium, and every call on it is `suspend`. The
 * chrome should not know any of that — it wants "what is the table of contents", "where am I" and
 * "take me there". This object is that vocabulary, and it holds *plain* values ([EpubTocEntry],
 * `Double`, `Int`), so the chrome stays free of Readium types and stays previewable.
 *
 * WHY the jump handlers are mutable fields: they are installed by the host when a live controller
 * appears and cleared when it goes away. Until then they are no-ops, which is what makes a tap
 * during loading harmless instead of a crash.
 */
@Stable
internal class EpubNavigationState {

    /**
     * The flattened table of contents. Empty both before the publication is open and for a book
     * without a nav document, which is why [tableOfContentsLoaded] exists: the drawer must say
     * "this book has no contents" only in the second case.
     */
    var tableOfContents: List<EpubTocEntry> by mutableStateOf(emptyList())
        private set

    /** True once the host has read the publication's TOC, even when the book has none. */
    var tableOfContentsLoaded: Boolean by mutableStateOf(false)
        private set

    /** Row of [tableOfContents] the reader is currently in, or null when the position is not in it. */
    var currentChapterIndex: Int? by mutableStateOf<Int?>(null)
        private set

    /**
     * Live position in the whole publication (0..1), straight from the navigator's locator. Null
     * until the navigator reports one, and for a book Readium could not compute positions for — in
     * which case the screen hides the slider rather than showing a thumb stuck at 0%.
     */
    var totalProgression: Double? by mutableStateOf<Double?>(null)
        private set

    // Kept separately so a position update can skip the (allocation-heavy) chapter lookup when the
    // resource did not change: the navigator reports a location on every scroll frame.
    private var currentHref: String? = null
    private var currentFragment: String? = null

    /** Installed by the host while a navigator is alive; no-ops otherwise. */
    internal var jumpToProgression: (Double) -> Unit = {}
    internal var jumpToEntry: (EpubTocEntry) -> Unit = {}

    /**
     * Installed by the host while a navigator is alive: jump to a serialized Readium `Locator`.
     *
     * WHY a locator blob and not a model type: the two places that send the reader somewhere else
     * without knowing the position (a search result and a bookmark, M4/T6) already carry exactly that
     * blob — it is what the engine produced and what the database stores. Decoding it is the host's job
     * (it is the only place that may name Readium types), so the chrome can keep passing plain strings.
     */
    internal var jumpToLocator: (String) -> Unit = {}

    /** Called by the host once the publication's TOC has been read (S4). */
    fun updateTableOfContents(entries: List<EpubTocEntry>) {
        tableOfContents = entries
        tableOfContentsLoaded = true
        currentChapterIndex = EpubTableOfContents.currentIndex(entries, currentHref, currentFragment)
    }

    /**
     * Called by the host on every navigator location. [totalProgression] is always refreshed (the
     * slider must follow the text in both directions); the chapter lookup only runs when the
     * resource or its anchor changed.
     */
    fun updatePosition(href: String?, fragment: String?, totalProgression: Double?) {
        this.totalProgression = totalProgression
        if (href == currentHref && fragment == currentFragment) return
        currentHref = href
        currentFragment = fragment
        currentChapterIndex = EpubTableOfContents.currentIndex(tableOfContents, href, fragment)
    }

    /** S4: the slider asked for a position in the whole book (0..1). */
    fun seekTo(progression: Double) {
        jumpToProgression(progression)
    }

    /** S4: a table-of-contents row was tapped. */
    fun goTo(entry: EpubTocEntry) {
        jumpToEntry(entry)
    }

    /**
     * S5/S6: a search result or a bookmark was tapped (M4/T6). Same contract as [goTo]: the chrome
     * asks, the host navigates, and a tap before a navigator exists is a no-op.
     */
    fun goToLocator(locator: String) {
        jumpToLocator(locator)
    }

    /** The navigator is gone (the publication closed): taps must not reach a dead controller. */
    internal fun clearJumpHandlers() {
        jumpToProgression = {}
        jumpToEntry = {}
        jumpToLocator = {}
    }
}
