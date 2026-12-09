package dev.carlos.ereader.ui.reader.epub

import android.content.Context
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem

/**
 * The EPUB reader's text-selection action mode: Copy, Highlight and Note (M6/T10b, S10/R19).
 *
 * WHAT it replaces, and why that is a deliberate decision: Readium forwards this callback to the WebView's
 * text selection (`RelaxedWebView.setCustomSelectionActionModeCallback` → `startActionMode`), and its
 * `CallbackDecorator` delegates *every* method to the custom callback — verified in the 3.4.0 bytecode
 * (M6/L22). So the platform's default items (Copy, Share, Select all…) do not come along for free; they
 * have to be provided here. This menu provides Copy (see [EpubSelectionAction.COPY] and the host's
 * clipboard write) and the two S10 actions, which is the minimum the feature may take away without
 * breaking the standard text flow. The task report records the full list of what was *not* reimplemented.
 *
 * WHY the labels come from [EpubSelectionAction] and not from arguments: the menu's contents are the rule
 * (pinned by [EpubSelectionMenuTest]), and this class is only the Android surface it needs. A floating
 * selection toolbar has no room for three icons plus text, so every item is a labelled row — which is also
 * why the labels have to be short, user-facing strings from `strings.xml`.
 *
 * WHY the tap is handed back instead of handled here: reading the selection is a *suspending* call on the
 * live navigator (it asks the page), and finishing the action mode first would let Chromium clear the
 * selection before it is read. So the host reads the selection, then finishes the mode. That order is the
 * whole reason this callback reports the tap upward with the [ActionMode] in hand.
 *
 * Nothing here writes to Room, touches Readium, or holds an Activity: [context] is only used to resolve
 * the item labels, and the callback is remembered per rendition, so it cannot outlive the book.
 */
internal class EpubTextSelectionActionModeCallback(
    private val context: Context,
    private val onAction: (EpubSelectionAction, ActionMode) -> Unit,
) : ActionMode.Callback {

    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
        // One item per action, in the order the rule states. The action mode only appears when the user
        // has already selected text, so there is no "nothing selected" case to bail out of.
        EpubSelectionMenu.actions.forEachIndexed { order, action ->
            menu.add(Menu.NONE, action.itemId, order, context.getString(action.labelId))
                // A selection toolbar shows ONLY the items marked this way; without it every action
                // would hide in the toolbar's own overflow, which is a second tap for the two actions
                // this feature exists to offer.
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
        return true
    }

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
        // Returning false for an id this menu never created leaves the tap to whoever owns the mode, so an
        // item added by a future platform version is not swallowed here.
        val action = EpubSelectionMenu.actionFor(item.itemId) ?: return false
        onAction(action, mode)
        return true
    }

    override fun onDestroyActionMode(mode: ActionMode) {
        // Nothing to release: the selection concurrency-wise stays where the user left it, and the host
        // has already read (or is about to read) whatever it needs.
    }
}
