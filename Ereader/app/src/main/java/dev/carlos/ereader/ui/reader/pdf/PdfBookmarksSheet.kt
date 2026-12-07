package dev.carlos.ereader.ui.reader.pdf

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.BookmarkBorder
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

/**
 * The bookmark list of the PDF reader (M6/T3, S3 "Bookmarks UI for the PDF reader"; PRD R16/R25).
 *
 * WHAT the user gets: the same bottom sheet the EPUB reader shows — one row per bookmark, a tap goes to
 * it, a long press or the delete button removes it — with the page number where the EPUB reader has the
 * chapter. The formats differ (a page is exact, a Readium locator is not), the interaction does not, and
 * a reader who uses both should not have to learn this list twice.
 *
 * WHY it mirrors `EpubBookmarksSheet` line for line instead of sharing one composable: the row content is
 * format-specific (a page number vs a chapter title plus a percentage) and the two entries are different
 * types. A shared "generic row" would need a slot per field to hide that difference, which is more code
 * than the duplication it removes. If a third format arrives, this is the place to reconsider.
 *
 * WHY delete is a long press *and* a visible button, and not a swipe: the sheet is already a drag
 * surface (swipe down closes it), so a horizontal swipe-to-delete row adds a third axis to the same
 * gesture vocabulary. A long press is the standard "this row has another action" cue, and the button
 * makes that action discoverable and reachable with a screen reader.
 *
 * @param bookmarks already ordered newest-first (see [PdfBookmarks.newestFirst]).
 * @param onBookmarkSelected a row was tapped: the caller goes to the page and closes the sheet.
 * @param onDeleteBookmark a row was removed (long press or the delete button).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PdfBookmarksSheet(
    bookmarks: List<PdfBookmarkEntry>,
    onBookmarkSelected: (PdfBookmarkEntry) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onDismissRequest: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                // Half the screen is enough for a bookmark list: these are the places the user chose to
                // keep, and there are rarely hundreds of them.
                .fillMaxHeight(0.6f)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.pdf_reader_bookmarks_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 8.dp),
            )

            HorizontalDivider()

            if (bookmarks.isEmpty()) {
                // One message for "no bookmarks yet" and "the book has not opened yet": neither has
                // anything to show, and the first is by far the common case.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BookmarkBorder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.pdf_reader_bookmarks_empty),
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
                    items(items = bookmarks, key = { bookmark -> bookmark.id }) { bookmark ->
                        PdfBookmarkRow(
                            bookmark = bookmark,
                            onSelected = { onBookmarkSelected(bookmark) },
                            onDelete = { onDeleteBookmark(bookmark.id) },
                        )
                    }
                }
            }
        }
    }
}

/** One bookmark: which page it opens, how far in it is, and how to remove it. */
@Composable
private fun PdfBookmarkRow(
    bookmark: PdfBookmarkEntry,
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
                // The label is rendered from the page, never read from the row: a PDF bookmark stores ""
                // there on purpose, so the list follows the user's language and cannot show a stale or
                // translated string out of the table. [bookmark.label] is kept in the type because the
                // column is shared with the EPUB reader.
                text = stringResource(R.string.pdf_reader_bookmark_label, bookmark.page),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        // Always composed (an empty slot measures to nothing) so the row does not change height when a
        // row has no percentage to show. Every PDF row is in that state today (see
        // [PdfBookmarkEntry.progressPercent]); the slot exists so both readers' sheets look the same and
        // a future "percent of the document" needs no layout change. The format is the EPUB sheet's,
        // because it is the same "12%" glyph.
        supportingContent = {
            bookmark.progressPercent?.let { percent ->
                Text(
                    text = stringResource(R.string.epub_reader_progress_percent, percent),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        trailingContent = {
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.pdf_reader_bookmark_delete),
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
