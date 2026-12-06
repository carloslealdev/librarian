package dev.carlos.ereader.ui.reader.epub

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * What the bookmark action creates: the position to jump back to (a serialized Readium `Locator`) and
 * the label the list will show. Both are decided where the live locator and the table of contents are
 * available (the host), see [EpubBookmarkState.captureCurrent].
 */
internal data class EpubBookmarkCandidate(
    val locator: String,
    val label: String,
)

/**
 * The bookmark seam between the EPUB engine ([EpubReaderHost]) and the reader chrome: M4/T6, S6/R16
 * "Bookmarks".
 *
 * Two things the chrome needs and only the host can answer:
 *  - **where am I** — as plain values ([EpubBookmarkPosition]), so the button can show "already
 *    bookmarked here" without decoding the stored locators on every position change;
 *  - **capture this place now** — a bookmark must point at the *current* locator, not at the one the
 *    debounced position writer last stored (up to half a second old, and up to a whole page away if the
 *    user just turned the page).
 *
 * WHY the capture is a lambda the host installs: the state holder cannot hold the navigator (it is
 * recreated by Readium and gone when the book closes). Until a navigator exists the lambda returns
 * null, which the chrome renders as a disabled button — the honest state while the book is still
 * opening.
 */
@Stable
internal class EpubBookmarkState {

    /** The live position, or null before the navigator has reported one. */
    var currentPosition: EpubBookmarkPosition? by mutableStateOf(null)
        private set

    /** Installed by the host while a navigator is alive; returns null otherwise. */
    internal var captureCurrent: () -> EpubBookmarkCandidate? = { null }

    /**
     * The bookmark the button would create right now, or null when there is no position to bookmark.
     *
     * Called from a tap, never from composition: it serializes the current locator, which is a small
     * but real amount of work (Readium's `Locator.toJSON`).
     */
    fun candidate(): EpubBookmarkCandidate? = captureCurrent()

    /** Called by the host on every navigator location. */
    internal fun updatePosition(position: EpubBookmarkPosition?) {
        currentPosition = position
    }

    /** The navigator is gone: the button must not offer to bookmark a position nobody can vouch for. */
    internal fun clearHandlers() {
        captureCurrent = { null }
        currentPosition = null
    }
}
