package dev.carlos.ereader.ui.reader.pdf

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The state of the PDF table-of-contents sheet (M6/T4, S4/R15): whether it is open, what the "go to
 * page" field holds, and the message for an input the reader refused.
 *
 * WHY a holder instead of three `remember { mutableStateOf(...) }` in the sheet: every rule below is
 * something a user can get wrong by tapping — the sheet opening on top of a stale rejection, a
 * successful jump leaving the sheet open over the page that was asked for, a rejection losing the text
 * that has to be corrected — and as plain state a JVM test can pin them. Same shape as
 * [PdfBookmarkState], which is how the M6/T3 slice made its seam testable; the only Compose dependency
 * here is observable state, never UI.
 *
 * It owns no page count: the document's page count belongs to the pager, so [submit] takes it as an
 * argument. That keeps this file free of `PdfRenderer` and makes "out of range" a function of the
 * document it is submitted against.
 */
@Stable
internal class PdfTocSheetState {

    /** True while the sheet is on screen. Starts closed: the reader opens on the page, not the contents. */
    var isOpen: Boolean by mutableStateOf(false)
        private set

    /** Exactly what the user typed, unparsed: the field must not rewrite a number while it is typed. */
    var pageInput: String by mutableStateOf("")
        private set

    /**
     * Why the last submission was refused, or null when there is nothing to explain.
     *
     * Only rejections live here: a successful jump closes the sheet, and an empty field is not a
     * mistake to report (see [submit]).
     */
    var rejection: PdfTocJump.Rejection? by mutableStateOf(null)
        private set

    /**
     * Show the sheet, clean.
     *
     * The field and the message are reset here rather than on dismiss so that *every* opening is clean,
     * including one that never went through a dismissal (a rotation, a process restart restoring the
     * open flag): a sheet that opens explaining a number it does not hold is worse than no message.
     */
    fun open() {
        isOpen = true
        pageInput = ""
        rejection = null
    }

    /** Hide the sheet, forget the input, and drop any message. */
    fun dismiss() {
        isOpen = false
        pageInput = ""
        rejection = null
    }

    /**
     * The field changed.
     *
     * Any message is dropped: it explained the *previous* text, and leaving it under a number the user
     * is already fixing makes the sheet contradict the field. The text itself is never re-formatted or
     * clamped, so a rejected "999" is still there to be edited.
     */
    fun updateInput(text: String) {
        pageInput = text
        rejection = null
    }

    /**
     * The user submitted the field: returns what [text][pageInput] means for a document with
     * [pageCount] pages.
     *
     * Three outcomes, three behaviors:
     *  - a page the document has closes the sheet (the user asked for a page, so the page is what they
     *    should see next) and resets the field;
     *  - an empty field stays open and says nothing — nothing was typed, so there is nothing to report;
     *  - a rejection stays open, keeps the text and records the message, leaving the reader exactly
     *    where it was. Nothing is navigated, so a rejected input can never land on a broken page.
     */
    fun submit(pageCount: Int): PdfTocJump {
        val outcome = PdfTableOfContents.jump(pageInput, pageCount)
        when (outcome) {
            is PdfTocJump.GoTo -> dismiss()
            PdfTocJump.Blank -> Unit
            is PdfTocJump.Rejection -> rejection = outcome
        }
        return outcome
    }
}
