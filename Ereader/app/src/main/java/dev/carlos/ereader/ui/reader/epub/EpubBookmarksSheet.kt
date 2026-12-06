package dev.carlos.ereader.ui.reader.epub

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
import dev.carlos.ereader.data.local.BookmarkEntity

/**
 * The bookmark list of the EPUB reader (M4/T6, S6/R16 "Bookmarks").
 *
 * WHAT the user gets: a bottom sheet with one row per bookmark — the chapter (or the text) it was made
 * in and how far into the book it is. A tap goes there; a long press, or the delete button on the row,
 * removes it.
 *
 * WHY it reuses the drawer's shape (a titled list of tappable rows, three states: empty, filled, and
 * "nothing yet") instead of inventing a second navigation surface: the table of contents and the
 * bookmark list answer the same question ("take me somewhere else in this book"), so they should look
 * and behave the same. The drawer itself is a modal drawer, which is why this is a sheet: two drawers
 * competing for the same swipe would be a gesture the user has to learn twice.
 *
 * WHY delete is a long press *and* a visible button, and not a swipe: the sheet is already a drag
 * surface (swipe down closes it), so a horizontal swipe-to-delete row adds a third axis to the same
 * gesture vocabulary. A long press is the standard "this row has another action" cue, and the button
 * makes that action discoverable and reachable with a screen reader.
 *
 * @param bookmarks already ordered newest-first (see [EpubBookmarks.newestFirst]).
 * @param onBookmarkSelected a row was tapped: the caller navigates and closes the sheet.
 * @param onDeleteBookmark a row was removed (long press or the delete button).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EpubBookmarksSheet(
    bookmarks: List<EpubBookmarkEntry>,
    onBookmarkSelected: (EpubBookmarkEntry) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onDismissRequest: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                // Half the screen is enough for a bookmark list: unlike search results, these are the
                // places the user chose to keep, and there are rarely hundreds of them.
                .fillMaxHeight(0.6f)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.epub_reader_bookmarks_title),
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
                        text = stringResource(R.string.epub_reader_bookmarks_empty),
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
                        BookmarkRow(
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

/** One bookmark: where it goes, what it is called, how far in it is, and how to remove it. */
@Composable
private fun BookmarkRow(
    bookmark: EpubBookmarkEntry,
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
                // The stored label can be empty for a place with nothing to name it (a blank href and
                // no title); the pure rule documents that, and the fallback belongs here, where the
                // translated string is available.
                text = bookmark.label.ifBlank { stringResource(R.string.epub_reader_bookmark_untitled) },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        // Always composed (an empty slot measures to nothing) so the row does not change height when a
        // book without a positions list has no percentage to show.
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
                    contentDescription = stringResource(R.string.epub_reader_bookmark_delete),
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
 * The stored rows as the sheet draws them (M4/T6, S6).
 *
 * WHY the mapping is here and not in the repository: it needs three things the data layer does not own
 * — the display order ([EpubBookmarks.newestFirst]), the progress percentage (from the locator's own
 * `totalProgression`, clamped by [EpubReadingPosition]) and the decoded position the toggle compares.
 *
 * WHY a row whose locator cannot be decoded is dropped: the locator *is* the bookmark's target, so a
 * corrupt blob can only produce a row that fails to navigate. This cannot happen through the app (the
 * blob is written by `EpubLocatorJson` from a live locator); it is the manual-edit/partial-write case,
 * and hiding an unopenable row is better than offering a tap that does nothing.
 */
internal fun List<BookmarkEntity>.toBookmarkEntries(): List<EpubBookmarkEntry> =
    EpubBookmarks.newestFirst(
        mapNotNull { entity ->
            val locator = EpubLocatorJson.decode(entity.locator) ?: return@mapNotNull null

            EpubBookmarkEntry(
                id = entity.id,
                label = entity.label,
                // Null when the book has no positions list: the row then hides the percentage instead
                // of printing a 0% that would be a guess.
                progressPercent = locator.locations.totalProgression?.let { totalProgression ->
                    EpubReadingPosition.progressPercent(totalProgression = totalProgression, fallback = 0)
                },
                createdAtEpochDay = entity.createdAtEpochDay,
                locator = entity.locator,
                position = EpubBookmarkPosition(
                    href = locator.href.toString(),
                    progression = locator.locations.progression,
                    position = locator.locations.position,
                ),
            )
        },
    )
