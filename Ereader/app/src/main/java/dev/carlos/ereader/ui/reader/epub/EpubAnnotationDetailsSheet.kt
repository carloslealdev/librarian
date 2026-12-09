package dev.carlos.ereader.ui.reader.epub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R

/**
 * The sheet a tapped highlight opens (M6/T10b, S10/R19): the quote, its note, and the two things the user
 * can do about it — edit the note, or delete the annotation.
 *
 * WHY a sheet and not an anchored popup over the text: the tap already tells us *which* annotation the user
 * means, and the 3.4.0 API hands over a `DpRect` and a `DpOffset` that could anchor a popup — but a
 * reflowable page can put that rect under the reader's own chrome (the top bar, the progress slider, the
 * anti-spoiler mask), and a popup clamped away from the text it describes is harder to read than a sheet
 * the user already knows from the bookmarks and search surfaces. The rect is therefore ignored on purpose
 * (recorded in the task report), and the sheet is the same modal surface as every other secondary panel in
 * this reader.
 *
 * WHY editing is not here but in [EpubNoteEditorDialog]: this sheet is what the user reads, and the editor
 * is what they type in. Mixing the two would mean a text field inside a drag surface that closes on a
 * swipe — the one place where the keystrokes could be lost by a gesture.
 *
 * @param annotation the row behind the tapped decoration (already resolved by the caller, so a row that
 *   vanished between the tap and this composition simply never reaches it).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EpubAnnotationDetailsSheet(
    annotation: EpubAnnotationEntry,
    onEditNote: () -> Unit,
    onDelete: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.epub_reader_annotation_details_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 8.dp),
            )

            HorizontalDivider()

            // The quote as stored: verbatim, so the user recognizes the sentence they marked. Clipped
            // here (and not in the rule) because this is the one surface that has room for more than a
            // list row — the label the list shows is the clipped form.
            Text(
                text = annotation.selectedText,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 8,
                overflow = TextOverflow.Ellipsis,
            )

            val note = annotation.note
            if (note != null) {
                Text(
                    text = stringResource(R.string.epub_reader_annotation_note_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onEditNote) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Text(
                        text = stringResource(
                            if (note == null) {
                                R.string.epub_reader_annotation_add_note
                            } else {
                                R.string.epub_reader_annotation_edit_note
                            },
                        ),
                    )
                }
                TextButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Text(text = stringResource(R.string.epub_reader_annotation_delete))
                }
            }
        }
    }
}
