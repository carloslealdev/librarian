package dev.carlos.ereader.ui.library

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import dev.carlos.ereader.data.ReadingStatus
import dev.carlos.ereader.model.BookFormat

/**
 * The library's "Sort & filter" sheet (M6/T7, S7/R7 "Sort: recent, title, author, progress. Filter:
 * format, status").
 *
 * WHAT it is: one sheet with everything R7 asks for — a radio group for the single-choice order, one chip
 * group per filter dimension (multi-select), and a "Clear" action. Two separate surfaces (a sort menu and
 * a filter menu) would make the library's state invisible in two places while the list shows its result in
 * a third.
 *
 * WHY "Clear" clears the chips and not the order: every order is a valid view of the library and "Recent"
 * is the default, so clearing chips is the only "undo" the sheet has. Resetting the order as well would
 * silently change the list the user is looking at for a reason they did not ask for.
 *
 * The caller composes this only while the sheet is open (`if (sortFilterOpen)`), so nothing sits over the
 * library when it is closed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibrarySortFilterSheet(
    sort: LibrarySort,
    filters: LibraryFilters,
    onSortSelected: (LibrarySort) -> Unit,
    onFormatToggled: (BookFormat) -> Unit,
    onStatusToggled: (ReadingStatus) -> Unit,
    onClear: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.library_sort_filter_title),
                style = MaterialTheme.typography.titleLarge,
            )

            LibrarySortChoices(sort = sort, onSortSelected = onSortSelected)

            HorizontalDivider()

            // Formats and statuses are two dimensions, so they are two groups: a row that mixed them
            // would read as "EPUB or Reading", which is not what either chip means.
            ChipGroup(title = stringResource(R.string.library_filter_format)) {
                BookFormat.entries.forEach { format ->
                    LibraryFilterChip(
                        label = format.name,
                        selected = format in filters.formats,
                        onClick = { onFormatToggled(format) },
                    )
                }
            }

            ChipGroup(title = stringResource(R.string.library_filter_status)) {
                ReadingStatus.entries.forEach { status ->
                    LibraryFilterChip(
                        // The card's own label mapping, so a chip cannot name a status differently from
                        // the badge that reports it.
                        label = readingStatusLabel(status),
                        selected = status in filters.statuses,
                        onClick = { onStatusToggled(status) },
                    )
                }
            }

            TextButton(
                onClick = onClear,
                // Disabled instead of hidden: the action keeps its place, so the sheet does not jump
                // while the user is picking chips, and the disabled state says nothing is selected.
                enabled = !filters.isEmpty,
            ) {
                Text(stringResource(R.string.library_filter_clear))
            }
        }
    }
}

/**
 * The order choice: a radio group, because exactly one order is always in effect.
 *
 * Each row is selectable as a whole (not just the radio button's dot), with the radio role so TalkBack
 * announces "selected" — a screen reader label pass (S12/T13) builds on this.
 */
@Composable
private fun LibrarySortChoices(
    sort: LibrarySort,
    onSortSelected: (LibrarySort) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.library_sort_title),
            style = MaterialTheme.typography.titleSmall,
        )
        LibrarySort.entries.forEach { option ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = option == sort,
                        role = Role.RadioButton,
                        onClick = { onSortSelected(option) },
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // onClick = null: the row owns the click, otherwise the dot and the row would be two
                // targets for one choice.
                RadioButton(selected = option == sort, onClick = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = sortLabel(option), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** A titled row of multi-select chips, one per value of a filter dimension. */
@Composable
private fun ChipGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = title, style = MaterialTheme.typography.titleSmall)
        Row(
            // Horizontally scrollable like the reader's chip rows: three status labels on a 360dp phone
            // would otherwise shrink the tap targets below the accessibility minimum.
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun LibraryFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text = label) },
    )
}

/** The user-visible name of an order (S7): the enum names are state, not UI copy. */
@Composable
private fun sortLabel(sort: LibrarySort): String = stringResource(
    when (sort) {
        LibrarySort.RECENT -> R.string.library_sort_recent
        LibrarySort.TITLE -> R.string.library_sort_by_title
        LibrarySort.AUTHOR -> R.string.library_sort_by_author
        LibrarySort.PROGRESS -> R.string.library_sort_progress
    },
)
