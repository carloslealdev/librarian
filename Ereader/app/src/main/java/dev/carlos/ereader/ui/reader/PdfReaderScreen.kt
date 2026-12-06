package dev.carlos.ereader.ui.reader

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.ui.reader.pdf.PdfPageCache
import dev.carlos.ereader.ui.reader.pdf.PdfPageLayout
import dev.carlos.ereader.ui.reader.pdf.PdfPageRange
import dev.carlos.ereader.ui.reader.pdf.PdfPageRenderer
import dev.carlos.ereader.ui.reader.pdf.PdfZoomState

/**
 * Paged PDF reader (M3/T2, PRD R12 "PDF rendering ... page navigation").
 *
 * One page per pager slot, each rasterized with the framework [android.graphics.pdf.PdfRenderer]
 * (decision D3: no third-party PDF library). The heavy lifting lives in two small collaborators:
 * [PdfPageRenderer] owns the native document and serializes access to it, [PdfPageCache] keeps the
 * pages already rasterized so swiping back is instant (M3 decision L3b).
 *
 * Zoom and pan (T3) are layered on top of the rasterized page: the bitmap is transformed by a
 * `graphicsLayer`, so a pinch never re-renders the PDF (R26). The rules that constrain that
 * transform — how far the page may be magnified and where it stops when dragged — live in the pure
 * [PdfZoomState].
 *
 * Out of scope here: persisting the current page and immersive mode (T4).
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
 *
 * Two gestures share the same finger here — turning the page and panning a zoomed page — so the
 * pager and the page have to agree on who owns a horizontal drag. The contract is
 * [PdfZoomState.isZoomed]: `false` means the drag is a page turn (the page never consumes it),
 * `true` means the drag pans (the page consumes it and the pager is told to stand down below).
 */
@Composable
private fun PdfPager(
    pageCount: Int,
    renderer: PdfPageRenderer,
    cache: PdfPageCache<Int, Bitmap>,
    modifier: Modifier = Modifier,
) {
    // M3/T4: this index is memory-only on purpose. T4 seeds it from the persisted last page
    // (BookEntity.lastPage already exists) and updates the progress percentage as the user reads.
    val pagerState = rememberPagerState(pageCount = { pageCount })
    // One zoom state for the whole reader instead of one per page slot: the user magnifies "the page
    // I am looking at", and a single owner makes the reset below one assignment.
    var zoom by remember { mutableStateOf(PdfZoomState.Identity) }
    // A page turn means a new page at 1x. Keeping 2x across pages would show the next page cropped
    // at a magnification chosen for a different page's layout (M3 decision L3a: the page is the unit
    // of reading, so this is also the granularity of the zoom).
    LaunchedEffect(pagerState.currentPage) { zoom = PdfZoomState.Identity }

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
            // Second half of the gesture arbitration: the page consumes pans while zoomed, but a
            // pager that is still scrolling (a fling started before the pinch) must not be able to
            // turn a page behind a magnified one either. At 1x this is a plain `true`.
            userScrollEnabled = !zoom.isZoomed,
        ) { pageIndex ->
            PdfPageSlot(
                renderer = renderer,
                pageIndex = pageIndex,
                targetWidthPx = targetWidthPx,
                cache = cache,
                // The pager also composes the neighbouring pages for the next swipe; handing them
                // the magnified state would paint their scaled content over the visible page.
                zoom = if (pageIndex == pagerState.currentPage) {
                    zoom
                } else {
                    PdfZoomState.Identity
                },
                onZoomChange = { zoom = it },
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
    zoom: PdfZoomState,
    onZoomChange: (PdfZoomState) -> Unit,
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
            .background(Color.White)
            // A magnified page is wider and taller than its slot; without this it would paint over
            // the neighbouring page the pager keeps composed for the next swipe.
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        if (page != null) {
            ZoomablePage(page = page, zoom = zoom, onZoomChange = onZoomChange)
        } else {
            CircularProgressIndicator()
        }
    }
}

/**
 * The rendered page plus its zoom/pan gestures.
 *
 * WHY `graphicsLayer` instead of re-laying-out or re-rasterizing the page: scaling a layer is a GPU
 * transform of a bitmap that is already in memory, so a pinch costs nothing to redraw (R26 wants a
 * smooth reader). Rasterizing the PDF at 5x would need a 5x-size bitmap — tens of MB for one page,
 * an OutOfMemoryError on a budget phone. The trade-off is soft text at high magnification; v1 accepts
 * it, and this note exists so "render at zoom" stays a decision instead of an oversight.
 */
@Composable
private fun ZoomablePage(
    page: Bitmap,
    zoom: PdfZoomState,
    onZoomChange: (PdfZoomState) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // The fitted page (what ContentScale.Fit draws) is the reference for every clamp bound.
        val layout = remember(page, constraints) {
            PdfPageLayout.fit(
                viewportWidth = constraints.maxWidth.toFloat(),
                viewportHeight = constraints.maxHeight.toFloat(),
                pageWidth = page.width.toFloat(),
                pageHeight = page.height.toFloat(),
            )
        }
        // The gesture coroutines live as long as the slot. They read the latest zoom and layout
        // through these holders: a `pointerInput` *key* would restart the detector, and the zoom
        // value changes during the very pinch that changes it — keying on it would cancel every
        // pinch right after it started working.
        val currentZoom = rememberUpdatedState(zoom)
        val currentLayout = rememberUpdatedState(layout)
        val currentOnZoomChange = rememberUpdatedState(onZoomChange)

        Image(
            bitmap = remember(page) { page.asImageBitmap() },
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                // Both gesture modifiers sit OUTSIDE graphicsLayer on purpose: a pointer input node
                // that is itself transformed receives positions already mapped back through the
                // scale, so a pan would follow the finger at 1/scale speed. Outside, the deltas are
                // plain viewport pixels — exactly the space PdfZoomState expects.
                .pointerInput(Unit) {
                    detectPdfZoomGestures(
                        zoom = currentZoom,
                        layout = currentLayout,
                        onZoomChange = { next -> currentOnZoomChange.value(next) },
                    )
                }
                .pointerInput(Unit) {
                    // Double tap is the one-gesture way in and out of a zoom. A single tap has no
                    // meaning in a reader, so this detector only listens for the pair; it never
                    // consumes drags, which is why page turning still works underneath.
                    detectTapGestures(
                        onDoubleTap = { tap ->
                            currentOnZoomChange.value(
                                currentZoom.value.doubleTapped(tap.x, tap.y, currentLayout.value),
                            )
                        },
                    )
                }
                .graphicsLayer {
                    // Scale about the viewport center (the default TransformOrigin.Center) and then
                    // translate: the same order PdfZoomState assumes when it computes the offsets.
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.offsetX
                    translationY = zoom.offsetY
                },
        )
    }
}

/**
 * Zoom + pan detector for one page (M3/T3, PRD R12 "zoom, pan").
 *
 * WHY hand-written instead of `detectTransformGestures`/`Modifier.transformable`: those two claim the
 * gesture — they consume every position change once touch slop is passed — and the very same drag
 * has to mean "pan the page" when magnified and "turn the page" when not. Only a detector that
 * decides per gesture can express that. The decision, in order:
 *
 * 1. A second finger means pinch: always ours, since the pager has no meaning for two fingers.
 * 2. A single finger at 1x belongs to the pager: we never consume it, so page turning works.
 * 3. A single finger while magnified is ours as soon as it passes touch slop. Below slop it stays
 *    unconsumed so the double-tap detector next door still sees its taps.
 *
 * Consumption *is* the arbitration: Compose dispatches pointer events to inner modifiers first in
 * the Main pass, so the page sees the move, consumes it, and the pager's drag detector cancels (it
 * refuses consumed position changes). `userScrollEnabled = !zoom.isZoomed` in [PdfPager] is the belt
 * to this pair of braces.
 */
private suspend fun PointerInputScope.detectPdfZoomGestures(
    zoom: State<PdfZoomState>,
    layout: State<PdfPageLayout>,
    onZoomChange: (PdfZoomState) -> Unit,
) {
    val touchSlop = viewConfiguration.touchSlop
    awaitEachGesture {
        // requireUnconsumed = false: the double-tap detector consumes every down event already.
        awaitFirstDown(requireUnconsumed = false)
        var ownsGesture = false
        var travelBeforeClaim = 0f
        do {
            val event = awaitPointerEvent()
            val pinching = event.changes.count { it.pressed } > 1
            val pan = event.calculatePan()
            if (!ownsGesture) {
                travelBeforeClaim += pan.getDistance()
                ownsGesture = pinching || (zoom.value.isZoomed && travelBeforeClaim > touchSlop)
            }
            if (ownsGesture) {
                val centroid = event.calculateCentroid(useCurrent = true)
                val zoomChange = event.calculateZoom()
                if (zoomChange != 1f || pan != Offset.Zero) {
                    onZoomChange(
                        zoom.value.transformed(
                            zoomChange = zoomChange,
                            panX = pan.x,
                            panY = pan.y,
                            focusX = centroid.x,
                            focusY = centroid.y,
                            layout = layout.value,
                        ),
                    )
                }
                // Consume the movement so the pager cannot also read it as a page turn (and so the
                // double-tap detector does not read a slow pan as the first half of a double tap).
                event.changes.forEach { change ->
                    if (change.positionChanged()) change.consume()
                }
            }
        } while (event.changes.any { it.pressed })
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
