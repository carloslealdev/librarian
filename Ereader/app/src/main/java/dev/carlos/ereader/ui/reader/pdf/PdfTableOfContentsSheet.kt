package dev.carlos.ereader.ui.reader.pdf

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R

/**
 * Width a thumbnail is rasterized at.
 *
 * It is a rendering resolution, not a layout size: the bitmap is drawn to whatever width the grid cell
 * ends up with. It is deliberately small — a thumbnail is a page seen from across a room, and every px
 * of width costs height and four bytes of memory until the cache drops it.
 */
private val THUMBNAIL_RENDER_WIDTH = 112.dp

/**
 * How many thumbnails the sheet keeps rasterized.
 *
 * A budget, not a target: at ~112dp wide a thumbnail is a few hundred KB, so sixteen of them stay well
 * inside what a budget phone tolerates while still holding the two or three screens the user scrolls
 * back and forth over. Bigger would only help a reader who scrolls the whole book, who would evict and
 * re-render anyway.
 */
internal const val PDF_TOC_THUMBNAIL_CACHE_ENTRIES = 16

/**
 * The PDF table of contents (M6/T4, S4/R15 interpretation "Miniaturas + salto a página", M6 Log L10).
 *
 * WHAT the user gets: the PDF's visual contents — a grid of page thumbnails, each labelled with the
 * page it opens, plus a "go to page" field for the page whose number they already know. A tap on a
 * thumbnail jumps to that page. It plays the role the EPUB reader's contents drawer plays, so it is
 * opened the same way (the contents action in the top bar) and it lives in the same kind of surface (a
 * sheet over the reader, see `PdfBookmarksSheet`).
 *
 * WHY thumbnails and not an outline: `PdfRenderer` exposes no document outline, and decision D3 forbids
 * the third-party library that would provide one — so the contents a PDF can actually give the user is
 * its pages, seen. The progress slider R15 also mentions already exists and is untouched by this file.
 *
 * LAZINESS is the whole engineering of this file: the grid is told how many cells there are
 * ([PdfTableOfContents.cellCount]) and rasterizes only the cells it is currently showing, one at a
 * time, through the reader's own [PdfPageRenderer], caching the result in [PdfPageCache]. Opening the
 * contents of a 500-page book therefore costs the dozen thumbnails on screen — not 500 native renders
 * and not 500 full-page bitmaps.
 *
 * GESTURES (the M5 rule, restated by the T4 handoff): nothing here is composed while the sheet is
 * closed — the caller gates on [PdfTocSheetState.isOpen] — so the pager keeps every swipe and pinch
 * while the user is reading. Inside the sheet a cell is a plain `clickable`, which is a tap target in a
 * surface that is already over the page, not a gesture layer the reader has to share.
 *
 * @param state the sheet's own state: open/closed, the typed text and the message for a rejected input.
 * @param pageCount the document's page count, from the pager (the sheet never opens the file itself).
 * @param currentPage the page the reader is on, 1-based, or null before the pager reports one; it only
 *   highlights a cell, so a null one highlights nothing.
 * @param thumbnails the cache of already-rasterized thumbnails, owned by the document so it survives
 *   opening and closing this sheet.
 * @param onPageSelected a cell was tapped: a **1-based page**, because that is what every user-facing
 *   surface counts in — the caller converts through [PdfBookmarkState.goToPage], the single boundary.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PdfTableOfContentsSheet(
    state: PdfTocSheetState,
    pageCount: Int,
    currentPage: Int?,
    renderer: PdfPageRenderer,
    thumbnails: PdfPageCache<Int, Bitmap>,
    onPageSelected: (Int) -> Unit,
    onDismissRequest: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                // Nearly the whole screen: the contents of a PDF *is* a wall of pages, and a short
                // sheet would show one row of thumbnails plus a scrollbar.
                .fillMaxHeight(0.9f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.pdf_reader_toc_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 8.dp),
            )

            PdfTocJumpField(
                state = state,
                pageCount = pageCount,
                onJump = onPageSelected,
            )

            HorizontalDivider()

            val cells = PdfTableOfContents.cellCount(pageCount)
            if (cells == 0) {
                // Unreachable through the app (the reader shows its error state for a document with no
                // pages), but an empty sheet with no explanation is worse than one sentence.
                Text(
                    text = stringResource(R.string.pdf_reader_toc_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                )
            } else {
                PdfThumbnailGrid(
                    pageCount = pageCount,
                    cellCount = cells,
                    currentPage = currentPage,
                    renderer = renderer,
                    thumbnails = thumbnails,
                    onPageSelected = onPageSelected,
                )
            }
        }
    }
}

/**
 * The page thumbnails, one cell per page, rasterized as they scroll into view.
 *
 * `GridCells.Adaptive` instead of a fixed column count: three columns is right on a phone and wrong on
 * a tablet, and the cell width is what a thumbnail's resolution should follow anyway.
 */
@Composable
private fun ColumnScope.PdfThumbnailGrid(
    pageCount: Int,
    cellCount: Int,
    currentPage: Int?,
    renderer: PdfPageRenderer,
    thumbnails: PdfPageCache<Int, Bitmap>,
    onPageSelected: (Int) -> Unit,
) {
    // One resolution for every thumbnail, taken from the density rather than from a measured cell: the
    // grid cannot know a cell's width before laying it out, and re-rendering every thumbnail at the
    // measured width would double the work for a difference nobody can see at this size.
    val targetWidthPx = with(LocalDensity.current) { THUMBNAIL_RENDER_WIDTH.roundToPx() }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 104.dp),
        modifier = Modifier.weight(1f),
        contentPadding = PaddingValues(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // A COUNT and a key, never a list: this is what makes a 500-page document open instantly.
        items(count = cellCount, key = { index -> index }) { index ->
            // The label and the tap payload come from the same function, so a cell can never show one
            // page and open another. A null page is a cell outside the document: render nothing rather
            // than a duplicate of a neighbour.
            val page = PdfTableOfContents.pageNumber(index, pageCount) ?: return@items
            PdfThumbnailCell(
                pageIndex = index,
                page = page,
                renderer = renderer,
                thumbnails = thumbnails,
                targetWidthPx = targetWidthPx,
                selected = page == currentPage,
                onClick = { onPageSelected(page) },
            )
        }
    }
}

/**
 * One page of the contents: its thumbnail and the page number under it.
 *
 * The bitmap is produced on first composition of the cell and kept in [thumbnails], exactly like a
 * reading page in `PdfPageSlot` — scrolling back up a long contents list must not re-rasterize what the
 * user just looked at. [pageIndex] is the pager's 0-based index (what the renderer and the cache are
 * keyed by) and [page] is the 1-based number the user reads; both are handed in already converted, so
 * this composable does no arithmetic of its own.
 */
@Composable
private fun PdfThumbnailCell(
    pageIndex: Int,
    page: Int,
    renderer: PdfPageRenderer,
    thumbnails: PdfPageCache<Int, Bitmap>,
    targetWidthPx: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bitmap by produceState(
        initialValue = thumbnails.get(pageIndex),
        renderer,
        pageIndex,
        targetWidthPx,
    ) {
        if (value != null) return@produceState
        val rendered = renderer.renderPage(pageIndex, targetWidthPx)
        if (rendered != null) {
            // Cache before publishing, like the reading slot: the bitmap stays useful even if the user
            // scrolls past this cell while it is still rendering.
            thumbnails.put(pageIndex, rendered)
            value = rendered
        }
    }

    Column(
        modifier = Modifier
            // A tap target, not a gesture layer: the ripple is the feedback that this is the page the
            // finger is on, and the whole cell (thumbnail + number) is the target.
            .clickable(onClick = onClick)
            .padding(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val shape = RoundedCornerShape(4.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // The border is the "you are here" cue, and it changes width instead of colour only, so
                // it survives a monochrome or high-contrast rendering (S12/T13 will revisit contrast).
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = shape,
                )
                .padding(2.dp),
            contentAlignment = Alignment.Center,
        ) {
            val image = bitmap
            if (image != null) {
                Image(
                    bitmap = remember(image) { image.asImageBitmap() },
                    // Decorative: the cell's text already says which page this is, so a description
                    // here would make TalkBack read the same page number twice.
                    contentDescription = null,
                    // Fill the cell width and keep the page's aspect ratio: PDFs come in every shape,
                    // and a cropped thumbnail is a page the user cannot recognise.
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape),
                )
            } else {
                // A fixed placeholder height, so the grid does not reflow as thumbnails arrive.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
        }
        Text(
            text = stringResource(R.string.pdf_reader_toc_page, page),
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
        )
    }
}

/**
 * The "go to page" field and the message of an input the reader refused.
 *
 * The rule it applies is [PdfTableOfContents.jump] through [PdfTocSheetState.submit], so nothing is
 * parsed here: a rejected input never reaches the pager, and the field keeps what was typed so it can
 * be corrected. The action is inert while the field is empty — "nothing typed yet" is not a mistake to
 * explain, it is a button with nothing to do.
 */
@Composable
private fun PdfTocJumpField(
    state: PdfTocSheetState,
    pageCount: Int,
    onJump: (Int) -> Unit,
) {
    // One submit path for the button and the keyboard's "go" key: two code paths here would be two
    // places for the rejection rule to drift.
    val submit = {
        val outcome = state.submit(pageCount)
        // Only a page the document has navigates; the sheet has already stayed open and recorded the
        // message for everything else.
        if (outcome is PdfTocJump.GoTo) onJump(outcome.page)
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.pageInput,
                onValueChange = state::updateInput,
                modifier = Modifier.weight(1f),
                label = { Text(text = stringResource(R.string.pdf_reader_toc_go_to_page)) },
                singleLine = true,
                isError = state.rejection != null,
                // A numeric keyboard, but no filtering of the input: a field that silently drops what
                // the user typed hides the reason for the message it shows.
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { submit() }),
            )
            Button(
                onClick = submit,
                enabled = state.pageInput.isNotBlank(),
            ) {
                Text(text = stringResource(R.string.pdf_reader_toc_go))
            }
        }

        val rejection = state.rejection
        if (rejection != null) {
            Text(
                // One message per reason: "that is not a number" and "this document has no page 999"
                // ask the user for different corrections.
                text = when (rejection) {
                    PdfTocJump.NotANumber -> {
                        stringResource(R.string.pdf_reader_toc_error_not_a_number)
                    }

                    is PdfTocJump.OutOfRange -> {
                        stringResource(R.string.pdf_reader_toc_error_out_of_range, rejection.pageCount)
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
