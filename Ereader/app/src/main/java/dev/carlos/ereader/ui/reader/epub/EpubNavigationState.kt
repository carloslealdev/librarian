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

    /**
     * M6/T2 (S2): what the position pill prints — chapter of the book plus the page range of that
     * chapter — derived from the table of contents, the reading order and the live position.
     *
     * WHY it is derived here instead of in the screen: it needs the TOC, the spine and the position
     * list at once, and the chrome should not have to know that three inputs arrive at three
     * different times (the TOC and the position list are read after the publication opens, the
     * position arrives on the first navigator emission). [EpubChapterPosition.None] is the state
     * before any of them lands, and it renders nothing.
     */
    var chapterPosition: EpubChapterPosition by mutableStateOf(EpubChapterPosition.None)
        private set

    // Kept separately so a position update can skip the (allocation-heavy) chapter lookup when the
    // resource did not change: the navigator reports a location on every scroll frame.
    private var currentHref: String? = null
    private var currentFragment: String? = null

    // The two halves of the M6/T2 input: the reading order with its position counts (once per
    // publication) and the live position (every emission). Both are needed, and either can arrive
    // first, which is why every write below re-derives instead of caching a result.
    private var spineHrefs: List<String> = emptyList()
    private var positionCountsPerSpineItem: List<Int> = emptyList()
    private var currentPosition: Int? = null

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
        // The TOC usually arrives after the first position, so it has to re-derive on its own:
        // without this the pill would stay chapterless for the whole session.
        refreshChapterPosition()
    }

    /**
     * Called by the host once, after the publication is open, with the reading order and how many
     * logical positions each spine item holds (M6/T2).
     *
     * WHY counts instead of Readium's locator lists: the pill only needs the *sizes* of the per-spine
     * lists, and keeping plain `Int`s is what lets the derivation stay a JVM-tested function. An
     * empty [positionCountsPerSpineItem] is a publication without a position list, which the pill
     * renders as chapter-only.
     */
    fun updatePositions(spineHrefs: List<String>, positionCountsPerSpineItem: List<Int>) {
        this.spineHrefs = spineHrefs
        this.positionCountsPerSpineItem = positionCountsPerSpineItem
        refreshChapterPosition()
    }

    /**
     * Called by the host on every navigator location. [totalProgression] is always refreshed (the
     * slider must follow the text in both directions) and so is [chapterPosition]; the chapter lookup
     * only runs when the resource or its anchor changed.
     *
     * @param position the locator's `locations.position` (Readium's logical position, 1-based), or
     *   null when the publication has no position list (M6/T2).
     */
    fun updatePosition(
        href: String?,
        fragment: String?,
        totalProgression: Double?,
        position: Int? = null,
    ) {
        this.totalProgression = totalProgression
        val positionChanged = position != currentPosition
        this.currentPosition = position
        if (href == currentHref && fragment == currentFragment) {
            // Same resource: only the page number inside the chapter can have moved.
            if (positionChanged) refreshChapterPosition()
            return
        }
        currentHref = href
        currentFragment = fragment
        currentChapterIndex = EpubTableOfContents.currentIndex(tableOfContents, href, fragment)
        refreshChapterPosition()
    }

    private fun refreshChapterPosition() {
        chapterPosition = EpubChapterPosition.derive(
            chapters = tableOfContents,
            spineHrefs = spineHrefs,
            positionCountsPerSpineItem = positionCountsPerSpineItem,
            currentHref = currentHref,
            currentPosition = currentPosition,
        )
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
