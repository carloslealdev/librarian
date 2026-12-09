package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JVM tests for the selection-menu rule of the EPUB reader (M6/T10b, S10).
 *
 * S10 asks for "one obvious step" from a text selection to a highlight or a note, and this app does it
 * through Readium's `textSelectionActionModeCallback` — which is the Android text-selection action mode
 * *replaced* by our own menu. That replacement is the one place where a new feature can silently take a
 * standard action away from the user, so the menu's contents are a rule with its own test: Copy must be
 * there (it is what the platform used to draw), and the two new actions must be there too.
 *
 * What is not testable on the JVM: whether Android renders these items in the floating toolbar. That is
 * the T18 device smoke.
 */
class EpubSelectionMenuTest {

    @Test
    fun `copy survives the custom selection menu`() {
        // The hard constraint of the slice: a custom ActionMode.Callback replaces the WebView's default
        // items (verified in the 3.4.0 bytecode: Readium's RelaxedWebView delegates every callback to
        // the custom one), so Copy is only available if this menu provides it.
        assertEquals(
            listOf(EpubSelectionAction.COPY, EpubSelectionAction.HIGHLIGHT, EpubSelectionAction.NOTE),
            EpubSelectionMenu.actions,
        )
    }

    @Test
    fun `copy is the first item, so the familiar action keeps its place`() {
        // Reader's muscle memory: copy is the leftmost item of every selection toolbar on Android.
        assertEquals(EpubSelectionAction.COPY, EpubSelectionMenu.actions.first())
    }

    @Test
    fun `a selection offers exactly one highlight action and one note action`() {
        // S10 names the two shapes; a second entry for either would be a menu that asks the user to
        // choose between two ways of doing the same thing.
        assertEquals(1, EpubSelectionMenu.actions.count { it == EpubSelectionAction.HIGHLIGHT })
        assertEquals(1, EpubSelectionMenu.actions.count { it == EpubSelectionAction.NOTE })
        assertEquals("nothing else may be added without a test", 3, EpubSelectionMenu.actions.size)
    }

    @Test
    fun `menu item ids are unique and map back to their action`() {
        // Android hands the tap back as a bare item id, so the ids are the only link between the menu
        // the user saw and the action that runs. A duplicate id would run the wrong action.
        val ids = EpubSelectionMenu.actions.map { it.itemId }
        assertEquals("item ids must be unique", ids.size, ids.toSet().size)

        EpubSelectionMenu.actions.forEach { action ->
            assertEquals(action, EpubSelectionMenu.actionFor(action.itemId))
        }
        assertNull(EpubSelectionMenu.actionFor(itemId = 0))
        assertNull(EpubSelectionMenu.actionFor(itemId = 99))
    }

    @Test
    fun `every action has its own label`() {
        // The menu draws no icons (the platform's toolbar has no room for three more), so the label is
        // the whole meaning of the row — and three rows sharing one label would be unusable.
        val labels = EpubSelectionMenu.actions.map { it.labelId }

        assertEquals("each action needs its own string", labels.size, labels.toSet().size)
    }
}
