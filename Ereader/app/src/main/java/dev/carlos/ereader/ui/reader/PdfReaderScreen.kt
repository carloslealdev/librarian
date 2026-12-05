package dev.carlos.ereader.ui.reader

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.ui.reader.pdf.PdfPageCache
import dev.carlos.ereader.ui.reader.pdf.PdfPageRange
import dev.carlos.ereader.ui.reader.pdf.PdfPageRenderer

/**
 * Paged PDF reader (M3/T2, PRD R12 "PDF rendering ... page navigation").
 *
 * One page per pager slot, each rasterized with the framework [android.graphics.pdf.PdfRenderer]
 * (decision D3: no third-party PDF library). The heavy lifting lives in two small collaborators:
 * [PdfPageRenderer] owns the native document and serializes access to it, [PdfPageCache] keeps the
 * pages already rasterized so swiping back is instant (M3 decision L3b).
 *
 * Out of scope here: zoom/pan gestures (T3), persisting the current page and immersive mode (T4).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfReaderScreen(
    book: Book?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = book?.title ?: stringResource(R.string.reader_unknown_book),
                        maxLines = 1,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        val contentModifier = Modifier
            .padding(innerPadding)
            .fillMaxSize()
        val uri = book?.uri?.takeIf { it.isNotBlank() }
        if (uri == null) {
            // No file to read (the row disappeared between the tap and the open): same error state,
            // because from the user's point of view the book cannot be opened.
            PdfErrorState(modifier = contentModifier)
        } else {
            PdfDocument(uri = uri, modifier = contentModifier)
        }
    }
}

/** Opening state of the document itself, before any page can be shown. */
private sealed interface PdfDocumentState {
    data object Loading : PdfDocumentState
    data class Ready(val pageCount: Int) : PdfDocumentState
    data object Error : PdfDocumentState
}

/**
 * Opens the document and swaps between the three states.
 *
 * Opening is suspending work on the renderer's IO thread; `produceState` gives us that coroutine
 * and cancels it automatically when the screen leaves the composition.
 */
@Composable
private fun PdfDocument(uri: String, modifier: Modifier = Modifier) {
    val contentResolver = LocalContext.current.contentResolver
    val renderer = remember(uri) {
        val parsed = Uri.parse(uri)
        // The lambda runs on a background thread inside the renderer, never here: the reader must
        // not block the main thread on file access, and a revoked SAF grant surfaces as null there.
        PdfPageRenderer { contentResolver.openFileDescriptor(parsed, "r") }
    }
    // Closing releases the native document. It is safe while a render is in flight: the renderer
    // waits for that render instead of closing underneath it.
    DisposableEffect(renderer) {
        onDispose { renderer.close() }
    }

    // The cache belongs to this screen instance: a rotation (which recreates the activity) throws
    // away bitmaps that would be the wrong width anyway, while swipes inside one session stay fast.
    val cache = remember(renderer) { PdfPageCache<Int, Bitmap>() }

    val document by produceState<PdfDocumentState>(PdfDocumentState.Loading, renderer) {
        val pageCount = renderer.pageCount()
        value = when {
            pageCount == null -> PdfDocumentState.Error
            pageCount <= 0 -> PdfDocumentState.Error
            else -> PdfDocumentState.Ready(pageCount)
        }
    }

    when (val state = document) {
        PdfDocumentState.Loading -> PdfLoadingState(modifier = modifier)
        PdfDocumentState.Error -> PdfErrorState(modifier = modifier)
        is PdfDocumentState.Ready -> PdfPager(
            pageCount = state.pageCount,
            renderer = renderer,
            cache = cache,
            modifier = modifier,
        )
    }
}

/**
 * The pages themselves: one slot per document page, plus the "3 / 120" indicator.
 *
 * Why a pager and not a scrollable column: a PDF is paged, so snapping one page per swipe is the
 * natural reading gesture, and the pager already knows which page is visible (T4 needs that to
 * persist the reading position).
 */
@Composable
private fun PdfPager(
    pageCount: Int,
    renderer: PdfPageRenderer,
    cache: PdfPageCache<Int, Bitmap>,
    modifier: Modifier = Modifier,
) {
    // M3/T4: this index is memory-only on purpose. T4 seeds it from the persisted last page
    // (BookEntity.lastPage already exists) and updates the progress percentage as the user reads;
    // T3 wraps each page in zoom/pan gestures.
    val pagerState = rememberPagerState(pageCount = { pageCount })

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // Render at the width the page will actually occupy, so the bitmap is neither upscaled
        // (blurry text) nor wasted memory. Reading it from the layout instead of the screen size
        // also handles split-screen and other multi-window sizes.
        val targetWidthPx = with(LocalDensity.current) { maxWidth.roundToPx() }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            // Rasterize one neighbour ahead: the next swipe then shows content instead of a
            // spinner. Safe because PdfPageRenderer serializes access to the native document.
            beyondViewportPageCount = 1,
        ) { pageIndex ->
            PdfPageSlot(
                renderer = renderer,
                pageIndex = pageIndex,
                targetWidthPx = targetWidthPx,
                cache = cache,
            )
        }

        Text(
            text = PdfPageRange.label(pagerState.currentPage, pageCount),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f))
                .padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

/**
 * One page of the document.
 *
 * Renders on first composition of the slot and keeps the result in [cache], so scrolling back to a
 * page never re-rasterizes it. While the first render is running the slot shows a spinner instead
 * of a blank area, which is also the state for a page too broken to render.
 */
@Composable
private fun PdfPageSlot(
    renderer: PdfPageRenderer,
    pageIndex: Int,
    targetWidthPx: Int,
    cache: PdfPageCache<Int, Bitmap>,
) {
    val bitmap by produceState(
        initialValue = cache.get(pageIndex),
        renderer,
        pageIndex,
        targetWidthPx,
    ) {
        if (value != null) return@produceState
        val rendered = renderer.renderPage(pageIndex, targetWidthPx)
        if (rendered != null) {
            // Cache before publishing: the bitmap stays useful even if this coroutine is cancelled
            // because the user swiped past the page while it was rendering.
            cache.put(pageIndex, rendered)
            value = rendered
        }
    }

    val page = bitmap
    Box(
        modifier = Modifier
            .fillMaxSize()
            // Explicit white: the reading surface is paper, not the app theme (dark mode included),
            // and PDF pages are transparent.
            .background(Color.White),
        contentAlignment = Alignment.Center,
    ) {
        if (page != null) {
            Image(
                bitmap = remember(page) { page.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun PdfLoadingState(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/** PRD R6: an unreadable file explains itself and never crashes the reader. */
@Composable
private fun PdfErrorState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.error,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.pdf_reader_unreadable),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
}
