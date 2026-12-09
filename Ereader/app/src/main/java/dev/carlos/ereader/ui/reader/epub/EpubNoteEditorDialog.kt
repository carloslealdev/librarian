package dev.carlos.ereader.ui.reader.epub

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.carlos.ereader.R

/**
 * The note editor (M6/T10b, S10/R19): one text field, for both ways a note comes into existence.
 *
 * Two entry points share it on purpose:
 *  - the selection menu's **Note** action ([EpubNoteEditorTarget.New]) — S10's "a note = a highlight plus
 *    free text", so the highlight is only stored once the text is confirmed;
 *  - the detail sheet's **Edit note** ([EpubNoteEditorTarget.Existing]) — S10's "editable later", which is
 *    also where a note is cleared back to a plain highlight.
 *
 * The two rules that differ between them live in [EpubAnnotations] (what the field starts with, whether
 * confirm is enabled), so this composable stays a field and a dialog: no decision is made here that a JVM
 * test cannot see.
 *
 * The draft is `rememberSaveable` keyed on the target: a rotation keeps what the user typed (losing typed
 * text to a configuration change is the one thing an editor must never do), while switching to a different
 * annotation starts from the stored text again instead of showing the previous note's draft. It is a plain
 * `String` and not a `TextFieldValue` because a `String` is what the saveable registry can restore without
 * a custom `Saver` — the note is three lines of text, not a document with a cursor position to keep.
 *
 * @param onSave receives the field's text as typed; the caller normalises it (see
 *   [EpubAnnotations.normalizedNote]) because the same rule decides what the database stores.
 */
@Composable
internal fun EpubNoteEditorDialog(
    target: EpubNoteEditorTarget,
    onSave: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    var draft by rememberSaveable(target) {
        mutableStateOf(EpubAnnotations.editorSeed(target))
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = stringResource(
                    when (target) {
                        is EpubNoteEditorTarget.New -> R.string.epub_reader_note_title
                        is EpubNoteEditorTarget.Existing -> R.string.epub_reader_note_edit_title
                    },
                ),
            )
        },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(text = stringResource(R.string.epub_reader_note_placeholder)) },
                // Multiline from three lines up to six: a note is a sentence or two, and a field that
                // grows past the dialog would push the buttons off screen on a small phone.
                singleLine = false,
                minLines = 3,
                maxLines = 6,
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(draft) },
                // Disabled only where saving would create something the user did not ask for: a "Note"
                // with no text is a highlight (S10), and an *edit* may always be saved because clearing
                // the note is how a note becomes a highlight again.
                enabled = EpubAnnotations.canSaveNote(target, draft),
            ) {
                Text(text = stringResource(R.string.epub_reader_note_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(R.string.epub_reader_note_cancel))
            }
        },
    )
}
