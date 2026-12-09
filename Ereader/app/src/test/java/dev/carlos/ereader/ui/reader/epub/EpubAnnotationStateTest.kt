package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JVM tests for the annotation seam between the EPUB engine and the reader chrome (M6/T10b, S10).
 *
 * The split mirrors [EpubBookmarkState]: the host is the only place with a live navigator (it is what
 * reads the selection and what reports a tapped decoration), and the screen is the only place that can
 * write to Room and show a sheet. Neither owns the other, so the two facts they exchange live in this
 * holder — and a holder is testable without a device.
 *
 * WHAT it pins: an action chosen in the selection toolbar arrives as one request carrying *which*
 * action and *which* selection (a request that lost either half would save the wrong shape at the wrong
 * place), a request is consumed exactly once, and a closed navigator leaves nothing behind that could
 * open a sheet for a book that is no longer open.
 */
class EpubAnnotationStateTest {

    private val selection = EpubAnnotationSelection(
        locator = "{\"href\":\"ch1.xhtml\"}",
        selectedText = "the sandworm rose",
    )

    @Test
    fun `a highlight action arrives with its selection`() {
        val state = EpubAnnotationState()

        state.onSelectionAction(EpubAnnotationIntent.HIGHLIGHT, selection)

        assertEquals(EpubAnnotationRequest(EpubAnnotationIntent.HIGHLIGHT, selection), state.request)
    }

    @Test
    fun `a note action arrives with its selection and asks for a note`() {
        // The screen reads the intent to decide the shape it renders: a highlight saves immediately, a
        // note has to open the editor first.
        val state = EpubAnnotationState()

        state.onSelectionAction(EpubAnnotationIntent.NOTE, selection)

        assertEquals(EpubAnnotationIntent.NOTE, state.request?.intent)
        assertEquals(selection, state.request?.selection)
    }

    @Test
    fun `the request is consumed so the same selection is not saved twice`() {
        // The screen handles the request from a composition effect; without the consumption a
        // recomposition would save the same highlight again, which is a duplicate row the user cannot
        // tell apart from a real second highlight.
        val state = EpubAnnotationState()
        state.onSelectionAction(EpubAnnotationIntent.HIGHLIGHT, selection)

        state.consumeRequest()

        assertNull(state.request)
    }

    @Test
    fun `a tapped decoration opens and closes by its annotation id`() {
        // The id is the Room row id stored as the decoration's id, so the sheet can resolve the row from
        // the list the screen already observes — no third copy of the annotation in the state holder.
        val state = EpubAnnotationState()

        state.onDecorationActivated(42L)
        assertEquals(42L, state.activatedId)

        state.closeActivated()
        assertNull(state.activatedId)
    }

    @Test
    fun `closing the navigator drops both the pending request and the open detail`() {
        // Leaving the reader tears the navigator down: a request left over would be handled by a screen
        // for a book that is closing, and an "activated" id would re-open a sheet over an empty reader.
        val state = EpubAnnotationState()
        state.onSelectionAction(EpubAnnotationIntent.NOTE, selection)
        state.onDecorationActivated(7L)

        state.clearHandlers()

        assertNull(state.request)
        assertNull(state.activatedId)
    }

    @Test
    fun `a fresh holder has nothing to show`() {
        val state = EpubAnnotationState()

        assertNull(state.request)
        assertNull(state.activatedId)
    }
}
