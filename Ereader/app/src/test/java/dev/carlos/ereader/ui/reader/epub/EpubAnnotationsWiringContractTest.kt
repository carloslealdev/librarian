package dev.carlos.ereader.ui.reader.epub

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for how the reader wires highlights and notes (M6/T10b, S10/R19).
 *
 * The rules are JVM-tested (`EpubAnnotationsTest`, `EpubAnnotationTintsTest`, `EpubAnnotationStateTest`,
 * `EpubSelectionMenuTest`) and so is the S20 partition ([EpubReaderTopBarOverflowContractTest]), so what
 * no JVM test can see is the seam in between — and that seam is where this feature can fail silently:
 *
 * 1. **the repository is observed**, once, for *this* book: annotations that never reach the reader are
 *    highlights the user made and cannot see again (`observeBookmarks` is wired the same way);
 * 2. **the stored rows reach Readium as decorations**, with the tint of their shape and an *activatable*
 *    style (an inactive decoration draws but never reports a tap) — the 3.4.0 API is verified in the
 *    M6/L22 log entry, and this is the wiring that uses it;
 * 3. **the selection menu keeps Copy**: a custom `ActionMode.Callback` replaces the WebView's default
 *    text actions (Readium's `RelaxedWebView` delegates every callback to it — verified in the AAR), so
 *    Copy only survives if this menu provides it. This is the hard constraint of the slice, and it is
 *    the one item here that would be a *regression* rather than a missing feature.
 *
 * Compose UI tests need a device, so — like `EpubChromeWiringContractTest` and
 * `LibrarySearchContractTest` — these read the wiring sources as text.
 */
class EpubAnnotationsWiringContractTest {

    private val screenFile =
        File("src/main/java/dev/carlos/ereader/ui/reader/epub/EpubReaderScreen.kt")
    private val hostFile =
        File("src/main/java/dev/carlos/ereader/ui/reader/epub/EpubReaderHost.kt")
    private val actionModeFile =
        File("src/main/java/dev/carlos/ereader/ui/reader/epub/EpubSelectionMenu.kt")
    private val selectionCallbackFile =
        File("src/main/java/dev/carlos/ereader/ui/reader/epub/EpubTextSelectionActionModeCallback.kt")
    private val sheetFile =
        File("src/main/java/dev/carlos/ereader/ui/reader/epub/EpubAnnotationsSheet.kt")

    private val screenText: String by lazy { read(screenFile) }
    private val hostText: String by lazy { read(hostFile) }
    private val actionModeText: String by lazy { read(actionModeFile) }
    private val callbackText: String by lazy { read(selectionCallbackFile) }
    private val sheetText: String by lazy { read(sheetFile) }

    private fun read(file: File): String {
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private fun String.count(needle: String): Int = windowed(needle.length).count { it == needle }

    /** Whitespace-insensitive form, so re-wrapping the arguments cannot break a tripwire. */
    private fun squashed(text: String): String = text.replace(Regex("\\s+"), "")

    @Test
    fun `the screen observes this book's annotations through the repository`() {
        // One call site, the same shape the bookmarks list uses: `null` bookId means the row vanished
        // between the tap and the open, and observing "" would be a query for a book that does not exist.
        assertEquals(
            "the annotations must be observed exactly once",
            1,
            screenText.count("repository.observeAnnotations("),
        )
        assertTrue(
            "the observation must be keyed on this book (and re-resolved with the repository)",
            screenText.contains("repository.observeAnnotations(bookId)"),
        )
        assertTrue(
            "a missing book id must observe an empty list instead of querying a nonexistent book",
            screenText.contains("flowOf(emptyList())"),
        )
        assertTrue(
            "the decoded rows must be remembered on the stored rows, like the bookmark entries",
            screenText.contains("annotationRows.toAnnotationEntries()"),
        )
    }

    @Test
    fun `the stored annotations reach the rendition as activatable decorations`() {
        val host = squashed(hostText)

        assertTrue(
            "the host must install the annotations on the navigator's decoration controller",
            host.contains("navigator.decorations="),
        )
        assertTrue(
            "a stored locator must be rebuilt into a decoration location (Readium 3.4 API, M6/L22)",
            host.contains("ReflowableWebDecorationLocation(locator)"),
        )
        assertTrue(
            "a decoration must be drawn with the tint of its shape",
            host.contains("Decoration.Style.Highlight(tint=EpubAnnotationTints.of("),
        )
        assertTrue(
            "a decoration must be activatable, or a tap on a highlight can never open it",
            host.contains("isActive=true"),
        )
        assertTrue(
            "the decoration id must be the annotation row id, so a tap resolves to a stored row",
            host.contains("id=Decoration.Id(entry.id.toString())"),
        )
        assertTrue(
            "the rendition must receive the decoration listener",
            host.contains("decorationListener=decorationListener"),
        )
    }

    @Test
    fun `the selection actions are installed as Readium's text selection callback`() {
        assertTrue(
            "the rendition must receive the custom text selection action mode callback",
            squashed(hostText).contains("textSelectionActionModeCallback=textSelectionActionModeCallback"),
        )
        assertTrue(
            "the callback must be built from the one selection-menu rule",
            callbackText.contains("EpubSelectionMenu.actions"),
        )
        assertTrue(
            "a tapped item must be resolved through the same rule",
            callbackText.contains("EpubSelectionMenu.actionFor("),
        )
    }

    @Test
    fun `the custom selection menu keeps Copy working`() {
        // THE hard constraint of the slice. A custom ActionMode.Callback replaces the WebView's default
        // items, so Copy has to be reimplemented, not assumed: the text goes to the clipboard from the
        // selection this host already reads, and the user gets feedback where the platform used to give
        // it (the system toast only exists from API 33).
        val host = squashed(hostText)

        assertTrue(
            "Copy must write the selected text to the clipboard",
            host.contains("clipboard.setPrimaryClip(ClipData.newPlainText("),
        )
        assertTrue(
            "Copy must be handled from the same selection read as the annotations",
            host.contains("EpubSelectionAction.COPY->copySelection("),
        )
        assertTrue(
            "the highlight action must reach the state holder as a request",
            host.contains("onSelectionAction(EpubAnnotationIntent.HIGHLIGHT,"),
        )
        assertTrue(
            "the note action must reach the state holder as a request",
            host.contains("onSelectionAction(EpubAnnotationIntent.NOTE,"),
        )
        assertTrue(
            "a captured selection must clear the live one (the API allows it, M6/L22)",
            host.contains("navigator.clearSelection()"),
        )
        assertTrue(
            "the annotation seam must be reset when the navigator goes away",
            host.contains("annotationState.clearHandlers()"),
        )
    }

    @Test
    fun `the annotation actions reach the repository`() {
        val screen = squashed(screenText)

        assertTrue(
            "a highlight must be stored through the repository",
            screen.contains("repository.saveAnnotation("),
        )
        assertTrue(
            "the locator, the selected text, the note shape and the day must all be supplied",
            screen.contains("locator=selection.locator") &&
                screen.contains("selectedText=selection.selectedText") &&
                screen.contains("note=null"),
        )
        assertTrue(
            "editing a note must update the row instead of re-creating it",
            screen.contains("repository.updateAnnotationNote("),
        )
        assertTrue(
            "deleting must remove the row",
            screen.contains("repository.deleteAnnotation("),
        )
    }

    @Test
    fun `the annotation surfaces are composed only while they are open`() {
        // The M5 rule: nothing is mounted that could sit over the rendition. Every surface here is a
        // ModalBottomSheet or a dialog, each declared in its own file and composed exactly once, gated by
        // its own state.
        assertTrue(
            "the annotations list must be gated on its own state",
            screenText.contains("if (annotationsSheetOpen)"),
        )
        assertEquals(
            "the list sheet must be composed exactly once",
            1,
            screenText.count("EpubAnnotationsSheet("),
        )
        assertEquals(
            "the detail sheet must be composed exactly once",
            1,
            screenText.count("EpubAnnotationDetailsSheet("),
        )
        assertEquals(
            "the note editor must be composed exactly once",
            1,
            screenText.count("EpubNoteEditorDialog("),
        )
        assertTrue(
            "the list must draw in a bottom sheet, not as an overlay over the rendition",
            squashed(sheetText).contains("ModalBottomSheet("),
        )
        assertFalse(
            "no pointerInput may be added over the rendition: use Readium's input listener",
            hostText.contains("pointerInput(") || screenText.contains("pointerInput("),
        )
        assertFalse(
            "no detectTapGestures may be added over the rendition: use Readium's input listener",
            hostText.contains("detectTapGestures(") || screenText.contains("detectTapGestures("),
        )
    }

    @Test
    fun `a tapped row jumps through its stored locator and a tapped highlight resolves to its row`() {
        val screen = squashed(screenText)

        assertTrue(
            "a tapped row must navigate with the stored locator, like a bookmark row",
            screen.contains("navigationState.goToLocator(entry.locator)"),
        )
        assertTrue(
            "a tapped decoration must resolve the annotation id against the observed rows",
            screen.contains("firstOrNull{it.id==annotationId}"),
        )
        assertTrue(
            "the activated decoration must be dropped when its row is already gone",
            screen.contains("annotationState.closeActivated()"),
        )
    }

    @Test
    fun `the overflow entry opens the annotations sheet after closing the menu`() {
        // S20's menu rule, applied to the seventh action: the popup closes, then the sheet opens. The
        // partition itself (four moved / seven total) is pinned by EpubReaderTopBarOverflowContractTest.
        val screen = squashed(screenText)

        assertTrue(
            "the annotations action must be a bar parameter",
            screen.contains("onOpenAnnotations={annotationsSheetOpen=true}"),
        )
        assertTrue(
            "the menu entry must close the popup before opening the sheet",
            screen.contains("overflowOpen=falseonOpenAnnotations()"),
        )
        assertTrue(
            "the menu entry must be labelled from strings.xml",
            screen.contains("text=stringResource(R.string.epub_reader_annotations)"),
        )
        assertTrue(
            "the annotations copy must live in strings.xml (English, project convention)",
            actionModeText.contains("R.string.epub_reader_selection_highlight") &&
                actionModeText.contains("R.string.epub_reader_selection_note"),
        )
    }

    @Test
    fun `copy reads the selection before the action mode finishes`() {
        // Finishing the mode makes Chromium drop the selection; the read has to precede it or Copy is
        // empty on a device. The first mode.finish() (navigator-null branch) is not this one.
        val host = squashed(hostText)
        val read = host.indexOf("navigator.currentSelection()")
        assertTrue("the selection must be read", read >= 0)
        val finish = host.indexOf("mode.finish()", read)
        assertTrue("the mode must be finished after the read", finish > read)
    }
}
