package dev.carlos.ereader.ui.reader.epub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R

/**
 * How far one nesting level is indented in the drawer.
 *
 * Fixed dp instead of a relative value: indentation is a typographic cue, and a level that grows
 * proportionally would push a deeply nested section off the sheet on a small phone.
 */
private val INDENT_PER_LEVEL = 16.dp

/**
 * Levels deeper than this are not indented further.
 *
 * A malformed or over-eager nav document can nest arbitrarily deep; past half the sheet's width the
 * titles would be unreadable, so the indentation stops while the depth in the model is preserved.
 */
private const val MAX_INDENT_LEVEL = 4

/**
 * Table of contents of the EPUB reader (M4/T4, S4/R15): the sheet a swipe or the chrome action
 * reveals, listing the publication's chapters in document order.
 *
 * WHY a `LazyColumn` over the flattened tree and not nested composables: a long book has hundreds of
 * rows, and the depth it needs is presentational — one leading padding per level. Flattening also
 * makes the "which row is current" answer a single index, so highlighting is a comparison instead of
 * a tree search on every recomposition.
 *
 * The three states are deliberately distinct: loading (publication still opening), empty (a book
 * without a nav document — legal EPUB), and the list. Showing the empty message while loading would
 * tell the user their book has no contents before we know.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EpubTableOfContentsDrawer(
    state: EpubNavigationState,
    onEntrySelected: (EpubTocEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    ModalDrawerSheet(modifier = modifier) {
        Text(
            text = stringResource(R.string.epub_reader_toc_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 28.dp, end = 16.dp, top = 24.dp, bottom = 12.dp),
        )
        HorizontalDivider()

        when {
            !state.tableOfContentsLoaded -> TocLoading()
            state.tableOfContents.isEmpty() -> TocEmpty()
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                itemsIndexed(
                    items = state.tableOfContents,
                    // Readium's Links have no stable id, but the host hands each node its own: without
                    // a key a scroll position and the ripple would be reused by the wrong row.
                    key = { _, entry -> entry.id },
                ) { index, entry ->
                    NavigationDrawerItem(
                        label = {
                            Text(
                                text = entry.title,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        // The shade of the selected row *is* the "you are reading this" cue. It stays
                        // silent (selected = false) when the position is not in the TOC.
                        selected = index == state.currentChapterIndex,
                        onClick = { onEntrySelected(entry) },
                        modifier = Modifier.padding(
                            start = INDENT_PER_LEVEL * entry.depth.coerceAtMost(MAX_INDENT_LEVEL),
                        ),
                    )
                }
            }
        }
    }
}

/** The publication is still being parsed, so the TOC is not known yet. */
@Composable
private fun TocLoading() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/** A book whose nav document is missing or empty: say so, do not leave the sheet blank. */
@Composable
private fun TocEmpty() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.epub_reader_toc_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
