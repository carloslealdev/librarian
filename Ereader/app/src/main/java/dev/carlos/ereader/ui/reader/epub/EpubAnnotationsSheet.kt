package dev.carlos.ereader.ui.reader.epub

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import dev.carlos.ereader.data.local.AnnotationEntity

/**
 * The annotation list of the EPUB reader (M6/T10b, S10/R19 "Highlights + notes").
 *
 * WHAT the user gets: a bottom sheet with one row per highlight or note — the note they wrote when there
 * is one, otherwise the text they selected, with the quote under a note. A tap goes there; a long press,
 * or the delete button on the row, removes it. Editing a note happens on the detail sheet a *tap on the
 * highlight in the book* opens, so this list stays a list of places (the same job the bookmarks sheet does)
 * instead of a second editor.
 *
 * WHY it mirrors [EpubBookmarksSheet] shape for shape (modal sheet, titled list, three states, tap to jump,
 * long press *and* a visible delete button, no swipe): a swipe here would be a third horizontal gesture in
 * a surface that is already a drag-to-dismiss sheet, and both lists answer the same question ("take me
 * somewhere I marked"). A reader who learned one knows the other.
 *
 * @param annotations already ordered newest-first (see [EpubAnnotations.newestFirst]).
 * @param onAnnotationSelected a row was tapped: the caller navigates and closes the sheet.
 * @param onDeleteAnnotation a row was removed (long press or the delete button).
 * @param onShareAnnotations the share button in the header was tapped: the caller builds the export
 * text with [EpubAnnotationExport.shareText] and hands it to the platform chooser (S10 export).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EpubAnnotationsSheet(
    annotations: List<EpubAnnotationEntry>,
    onAnnotationSelected: (EpubAnnotationEntry) -> Unit,
    onDeleteAnnotation: (Long) -> Unit,
    onShareAnnotations: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                // Half the screen is enough: these are the places the user chose to keep, and unlike
                // search results they are rarely hundreds.
                .fillMaxHeight(0.6f)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Text(
                    text = stringResource(R.string.epub_reader_annotations_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onShareAnnotations,
                    enabled = annotations.isNotEmpty(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = stringResource(R.string.epub_reader_annotations_share),
                    )
                }
            }

            HorizontalDivider()

            if (annotations.isEmpty()) {
                // One message for "nothing yet" and "the book has not opened yet": neither has anything
                // to show, and the first is by far the common case.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.epub_reader_annotations_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    items(items = annotations, key = { annotation -> annotation.id }) { annotation ->
                        AnnotationRow(
                            annotation = annotation,
                            onSelected = { onAnnotationSelected(annotation) },
                            onDelete = { onDeleteAnnotation(annotation.id) },
                        )
                    }
                }
            }
        }
    }
}

/** One annotation: what it says, the quote behind a note, and how to remove it. */
@Composable
private fun AnnotationRow(
    annotation: EpubAnnotationEntry,
    onSelected: () -> Unit,
    onDelete: () -> Unit,
) {
    // The long press is confirmed with a haptic tick: the row disappearing is the real feedback, but it
    // happens after the layout settle, and a press that did nothing visible for a moment reads as a
    // gesture that was not recognized.
    val haptics = LocalHapticFeedback.current

    ListItem(
        headlineContent = {
            Text(
                // The pure rule can produce an empty label when a row has no text at all (only reachable
                // through a hand-edited table); the fallback belongs here, where the string lives.
                text = annotation.label.ifBlank { stringResource(R.string.epub_reader_annotation_untitled) },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        // Always composed (an empty slot measures to nothing) so a row's height does not change between a
        // plain highlight and a note.
        supportingContent = {
            annotation.detail?.let { detail ->
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailingContent = {
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.epub_reader_annotation_delete),
                )
            }
        },
        modifier = Modifier.combinedClickable(
            onClick = onSelected,
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onDelete()
            },
        ),
    )
}

/**
 * The stored rows as the reader draws them (M6/T10b, S10).
 *
 * The mapping sits next to the sheet, like `toBookmarkEntries`, because it needs the one thing the rules
 * file cannot do itself: decode the stored locator. Everything it then decides (order, labels, which rows
 * to drop) is [EpubAnnotations], which is JVM-tested.
 *
 * WHY a row whose locator cannot be decoded is dropped: see [EpubAnnotations.entries] — a blob that does
 * not decode can only produce a row that fails to navigate and a decoration that fails to draw.
 */
internal fun List<AnnotationEntity>.toAnnotationEntries(): List<EpubAnnotationEntry> =
    EpubAnnotations.entries(this) { locator -> EpubLocatorJson.decode(locator) != null }
