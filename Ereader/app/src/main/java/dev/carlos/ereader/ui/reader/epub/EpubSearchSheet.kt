package dev.carlos.ereader.ui.reader.epub

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R

/**
 * The in-book search panel of the EPUB reader (M4/T6, S5/R18 "Text search inside the book").
 *
 * WHAT the user gets: a bottom sheet with a query field, a live count, and the matches as the engine
 * finds them. A bottom sheet (not a full screen) because search is a *detour*: the result list is read
 * with half an eye on the page underneath, and closing the sheet returns to exactly the page the user
 * was on.
 *
 * WHY the state lives outside this file ([EpubSearchState]): the engine belongs to the host (it needs
 * the open publication and a coroutine scope that outlives a recomposition), while this file is only
 * the drawing. The panel therefore renders `state` and reports a query change — nothing here knows how
 * a search is performed, which keeps it previewable and keeps the Readium types out of the UI.
 *
 * The four states are deliberately distinct, and the empty one is the important one: a blank list while
 * [EpubSearchStatus.SEARCHING] would tell a user their word is not in the book before the engine has
 * finished walking it.
 *
 * @param onResultSelected a row was tapped: the caller navigates and closes the sheet.
 * @param onDismissRequest closed by the scrim, a swipe down, or the back gesture.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EpubSearchSheet(
    state: EpubSearchState,
    onResultSelected: (EpubSearchResult) -> Unit,
    onDismissRequest: () -> Unit,
) {
    // Focus the field as soon as the sheet appears: opening search and then having to tap the field is
    // one tap of pure ceremony, and the keyboard is what the user came for.
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    // Read once, outside the non-composable callbacks below: `LocalSoftwareKeyboardController.current`
    // is a composable read, so it cannot be resolved from an IME action or a row's onClick.
    val keyboard = LocalSoftwareKeyboardController.current

    ModalBottomSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                // Tall on purpose: a result list of five visible rows is a result list the user has to
                // scroll before they can even judge whether the word is in the book. The remaining fifth
                // of the screen still shows the page, so the sheet never hides the context completely.
                .fillMaxHeight(0.85f)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.epub_reader_search_title),
                style = MaterialTheme.typography.titleLarge,
            )

            OutlinedTextField(
                value = state.query,
                onValueChange = state::onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                singleLine = true,
                placeholder = { Text(text = stringResource(R.string.epub_reader_search_placeholder)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                    )
                },
                trailingIcon = {
                    // Clearing is a real action (it stops the engine), so it gets a button instead of
                    // the user holding backspace until the field is empty.
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { state.onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.epub_reader_search_clear),
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                // Results arrive while typing (the engine is restarted on every change), so the IME's
                // search key only dismisses the keyboard: there is nothing left to trigger.
                keyboardActions = KeyboardActions(
                    onSearch = { keyboard?.hide() },
                ),
            )

            SearchStatus(state = state)

            HorizontalDivider()

            // `weight(1f)` so the list takes the rest of the sheet and scrolls, instead of the sheet
            // growing with the results.
            Box(modifier = Modifier.weight(1f)) {
                SearchResults(
                    state = state,
                    onResultSelected = { result ->
                        // The keyboard would otherwise stay up over the page the user just jumped to.
                        keyboard?.hide()
                        onResultSelected(result)
                    },
                )
            }
        }
    }
}

/**
 * The line under the field: what the engine is doing, and how much it found.
 *
 * The "nothing found" sentence is *not* printed here — the list area below owns it ([SearchResults]),
 * because that is where the user looks after typing. Printing it in both places was the first version of
 * this file, and it read like two different answers to the same question.
 */
@Composable
private fun SearchStatus(state: EpubSearchState) {
    val line = when {
        !state.available -> stringResource(R.string.epub_reader_search_unavailable)

        state.status == EpubSearchStatus.SEARCHING -> stringResource(R.string.epub_reader_search_searching)

        state.status == EpubSearchStatus.FAILED -> stringResource(R.string.epub_reader_search_failed)

        // DONE with nothing collected: [SearchResults] prints the "no results" sentence instead.
        state.status != EpubSearchStatus.DONE || state.matches.isEmpty -> ""

        // The engine found more than the list holds: saying "250 results" would understate the book, so
        // the header says how many were kept.
        state.matches.hasMore -> stringResource(
            R.string.epub_reader_search_results_truncated,
            state.matches.totalCount,
            state.matches.results.size,
        )

        else -> pluralStringResource(
            R.plurals.epub_reader_search_results,
            state.matches.totalCount,
            state.matches.totalCount,
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.status == EpubSearchStatus.SEARCHING) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        }
        Text(
            text = line,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The matches, one row per match: the chapter, then the sentence around it. */
@Composable
private fun SearchResults(
    state: EpubSearchState,
    onResultSelected: (EpubSearchResult) -> Unit,
) {
    val results = state.matches.results
    if (results.isEmpty()) {
        if (state.status != EpubSearchStatus.DONE) {
            // The states that need words (searching, failed, unavailable) are already explained above the
            // divider; leaving this area empty keeps the sheet from looking broken before the first batch
            // arrives, without saying anything twice.
            return
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.epub_reader_search_empty, state.query.trim()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        items(
            items = results,
            // The serialized locator is unique per match and stable while the list grows, so a new
            // batch does not recycle the ripple or the scroll position of a row that already exists.
            key = { result -> result.locator },
        ) { result ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onResultSelected(result) }
                    .padding(vertical = 8.dp),
            ) {
                Text(
                    text = result.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // A match without a snippet is legal (an engine that reports no context); the row then
                // shows the title alone instead of an empty second line.
                if (result.snippet.isNotEmpty()) {
                    Text(
                        text = result.snippet,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
