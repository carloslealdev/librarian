package dev.carlos.ereader.ui.reader.epub

import androidx.annotation.StringRes
import dev.carlos.ereader.R

/**
 * The items the EPUB reader's own text-selection menu offers (M6/T10b, S10/R19).
 *
 * S10 asks for one obvious step from a selection to a highlight or a note, and Readium's
 * `textSelectionActionModeCallback` is that step: it replaces the Android text-selection action mode with
 * a menu this app builds.
 *
 * **That replacement is the one risk of the feature**, so it is stated plainly: the default WebView
 * items are gone (verified against the 3.4.0 AARs — `RelaxedWebView.startActionMode` wraps the WebView's
 * own callback in a `CallbackDecorator` that delegates *every* method to the custom one, so nothing of
 * Copy/Share/Select all survives on its own). Copy is therefore reimplemented here rather than assumed:
 * the host copies the text it already reads for the annotations, and shows the "copied" feedback the
 * platform shows only from API 33. Everything the platform offered beyond that (Share, Web search,
 * Select all — the last one still reachable by dragging the selection handles) is deliberately not
 * reproduced in this slice: it is listed in the task report as the accepted cost of the seam.
 *
 * The menu itself is this list: ids, labels, and the mapping from the tapped item id back to its action.
 * Keeping it out of the `android.view.ActionMode.Callback` (which cannot run in a JVM test) is what lets
 * [EpubSelectionMenuTest] pin that Copy is still there.
 */
internal enum class EpubSelectionAction(
    /**
     * The id Android hands back in `onActionItemClicked`. Fixed values instead of `ordinal` so that
     * reordering the menu cannot silently change which action a tap runs.
     */
    val itemId: Int,
    @StringRes val labelId: Int,
) {
    /** The platform's Copy, reimplemented: the text goes to the clipboard. */
    COPY(itemId = 1, labelId = R.string.epub_reader_selection_copy),

    /** S10: save a highlight (`note = null`) right where the user selected. */
    HIGHLIGHT(itemId = 2, labelId = R.string.epub_reader_selection_highlight),

    /** S10: the same row plus text, so the editor opens first. */
    NOTE(itemId = 3, labelId = R.string.epub_reader_selection_note),
}

/** The selection menu's contents and the id → action mapping (see [EpubSelectionAction]). */
internal object EpubSelectionMenu {

    /**
     * The items of the menu, in the order they are drawn.
     *
     * Copy first because it is the action every Android selection toolbar puts first, and a reimplemented
     * standard action must not make the user hunt for it. The two new actions follow in S10's own order.
     */
    val actions: List<EpubSelectionAction> = listOf(
        EpubSelectionAction.COPY,
        EpubSelectionAction.HIGHLIGHT,
        EpubSelectionAction.NOTE,
    )

    /** The action for a tapped item id, or null for an id this menu never created. */
    fun actionFor(itemId: Int): EpubSelectionAction? = actions.firstOrNull { it.itemId == itemId }
}
