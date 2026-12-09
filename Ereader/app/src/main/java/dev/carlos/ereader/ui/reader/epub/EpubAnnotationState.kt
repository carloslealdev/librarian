package dev.carlos.ereader.ui.reader.epub

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * One selection the user turned into an annotation: where it is and what it says (M6/T10b, S10).
 *
 * [locator] is the serialized Readium `Locator` of the *selection* (not of the reading position), i.e.
 * the range the decoration is later rebuilt from — which is why the same blob both navigates and draws.
 */
internal data class EpubAnnotationSelection(
    val locator: String,
    val selectedText: String,
)

/** Which of S10's two shapes the user picked in the selection menu. */
internal enum class EpubAnnotationIntent {
    /** A highlight: saved immediately, `note = null`. */
    HIGHLIGHT,

    /** A note: the same row, but the user has to type the text first. */
    NOTE,
}

/**
 * One selection action, on its way from the engine to the chrome: *which* shape and *which* selection.
 *
 * Both halves travel together on purpose. A request that left the intent behind would save the wrong
 * shape, and one that left the selection behind would save it at the wrong place — the two ways this
 * feature can silently corrupt the user's reading data.
 */
internal data class EpubAnnotationRequest(
    val intent: EpubAnnotationIntent,
    val selection: EpubAnnotationSelection,
)

/**
 * What the note editor is editing (M6/T10b, S10).
 *
 * Two entry points, one editor: S10's "Note" action creates a note out of a fresh selection, and the
 * detail sheet edits the note of a row that already exists. The rules that differ between them (what the
 * field starts with, when confirm is allowed) live in [EpubAnnotations], so this type only says *what* is
 * being edited.
 */
internal sealed interface EpubNoteEditorTarget {

    /** A selection waiting for its first note text. */
    data class New(val selection: EpubAnnotationSelection) : EpubNoteEditorTarget

    /** The note of an existing annotation, edited from the detail sheet. */
    data class Existing(val id: Long, val note: String?) : EpubNoteEditorTarget
}

/**
 * The annotation seam between the EPUB engine ([EpubReaderHost]) and the reader chrome: M6/T10b,
 * S10/R19 "Highlights + notes".
 *
 * The same split as [EpubBookmarkState]: the host is the only place with a live navigator (it reads the
 * text selection and receives a tapped decoration), and the screen is the only place that can write to
 * Room and show a sheet. Neither owns the other, so the two facts they exchange live here.
 *
 * WHY the state is one request instead of two callbacks: the request is observable, which means the
 * composition that *handles* it is a `LaunchedEffect` keyed on it (one save per selection, not one per
 * recomposition), and a JVM test can pin that a request carries both halves and is consumed exactly once
 * ([EpubAnnotationStateTest]).
 */
@Stable
internal class EpubAnnotationState {

    /** The selection action the chrome still has to complete, or null. */
    var request: EpubAnnotationRequest? by mutableStateOf(null)
        private set

    /** The annotation whose detail sheet is open, by stored row id, or null. */
    var activatedId: Long? by mutableStateOf(null)
        private set

    /**
     * A selection action arrived from the selection toolbar.
     *
     * Called by the host, from a non-suspending action-mode tap: the selection has already been read and
     * serialized by then, so nothing here can suspend or fail.
     */
    internal fun onSelectionAction(intent: EpubAnnotationIntent, selection: EpubAnnotationSelection) {
        request = EpubAnnotationRequest(intent = intent, selection = selection)
    }

    /** A stored decoration was tapped: the detail sheet for that row id may open. */
    internal fun onDecorationActivated(id: Long) {
        activatedId = id
    }

    /**
     * The request was handled (saved, or turned into an open editor).
     *
     * Consuming is what makes the handling idempotent: a recomposition must not save the same highlight a
     * second time.
     */
    fun consumeRequest() {
        request = null
    }

    /** The detail sheet was dismissed. */
    fun closeActivated() {
        activatedId = null
    }

    /**
     * The navigator is gone: nothing here can be acted on any more.
     *
     * A leftover request would be handled by a screen whose book is closing, and a leftover id would
     * re-open a sheet over an empty reader — the two states that must not survive teardown.
     */
    internal fun clearHandlers() {
        request = null
        activatedId = null
    }
}
