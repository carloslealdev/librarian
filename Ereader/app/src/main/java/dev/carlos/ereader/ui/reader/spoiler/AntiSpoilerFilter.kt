package dev.carlos.ereader.ui.reader.spoiler

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.EreaderApplication
import dev.carlos.ereader.data.BookRepository
import kotlinx.coroutines.delay

/** How long the filter waits after the mask settles before writing its height to the database. */
private const val SPOILER_HEIGHT_WRITE_DEBOUNCE_MS = 500L

/**
 * Distance (dp) between the bottom edge of the screen and the drag pill.
 *
 * WHY the pill is not at the very bottom: both readers already float their bottom chrome there
 * ([dev.carlos.ereader.ui.reader.ReaderPageSlider] and its EPUB counterpart are `BottomCenter`
 * Material3 sliders about 48 dp tall). A pill on top of a slider would be a target the user cannot
 * reliably hit — the slider is composed after the filter, so it wins hit-testing — and dragging the
 * mask instead of seeking would be equally surprising. Lifting the pill by the slider's height
 * keeps one visual lane per control.
 */
private val DRAG_PILL_BOTTOM_PADDING_DP = 48.dp

/**
 * Bottom zone (dp) a drag may start in for the filter to claim it. Must cover the pill *including*
 * its [DRAG_PILL_BOTTOM_PADDING_DP] offset: the pill's top edge sits ~68-120 dp above the bottom
 * on a phone, so the inherited [AntiSpoilerDragHandle] default of 48 dp would reject every drag.
 */
private val FILTER_EDGE_ZONE_DP = 96.dp

/**
 * The anti-spoiler filter as both readers mount it (M5/T3, PRD R23 "works over both EPUB and PDF
 * readers; height persisted per book").
 *
 * This is the stateful half of the feature: [AntiSpoilerOverlay] only paints and
 * [AntiSpoilerDragHandle] only reports pixels. Here the two are bound to a height that (a) starts
 * from the height the book was left at, (b) follows the drag, and (c) is written back per book so
 * reopening the book restores the same mask.
 *
 * Why persistence lives inside this composable and not in the screens: the readers differ in how
 * they render (Readium's WebView vs. `PdfRenderer` bitmaps) but not at all in how the mask behaves.
 * Keeping the write here means one implementation of the debounce/flush policy and two call sites
 * that only pass `bookId` and the stored height — no screen signature changes.
 */
@Composable
fun AntiSpoilerFilter(
    bookId: String,
    storedHeightFraction: Float?,
    modifier: Modifier = Modifier,
    config: AntiSpoilerConfig = AntiSpoilerConfig.Default,
) {
    val repository = rememberBookRepository()

    // Keyed by book: navigating to another book must re-seed the mask from *that* book's stored
    // height instead of carrying the previous book's mask over.
    var heightFraction by remember(bookId) {
        mutableStateOf(AntiSpoilerGeometry.initialHeightFraction(storedHeightFraction))
    }
    // The height the drag arithmetic is measured against. Zero until the first layout pass, which
    // is why [AntiSpoilerDrag.drag] handles a zero viewport by leaving the fraction untouched.
    var viewportHeightPx by remember(bookId) { mutableStateOf(0) }

    // The height already handed to the writer. The debounced write and the exit flush can describe
    // the same mask, and every UPDATE re-emits the whole `books` table, so the duplicate is not
    // free. Seeded with the *stored* value so merely opening a book writes nothing.
    var savedHeight by remember(bookId) { mutableStateOf(storedHeightFraction) }
    val saveHeight: (Float) -> Unit = { fraction ->
        if (fraction != savedHeight) {
            savedHeight = fraction
            repository.saveSpoilerHeight(bookId = bookId, heightFraction = fraction)
        }
    }
    // The effects below outlive a single recomposition (the debounce even outlives the gesture), so
    // they read the latest writer through a state holder instead of capturing a stale lambda.
    val currentSaveHeight by rememberUpdatedState(saveHeight)
    val currentHeightFraction by rememberUpdatedState(heightFraction)

    // Persistence policy, part 1 — debounce while dragging. A drag emits a delta per frame; writing
    // each one would invalidate the `books` table (and the library Flow behind it) dozens of times
    // for one gesture. 500 ms is the same window the readers use for their positions: longer than a
    // gesture settles, far shorter than a reading session.
    LaunchedEffect(bookId, heightFraction) {
        delay(SPOILER_HEIGHT_WRITE_DEBOUNCE_MS)
        currentSaveHeight(heightFraction)
    }

    // Part 2 — flush on exit. Leaving the reader cancels the effect above, so without this the last
    // half second of dragging would be lost, which is exactly the mask the user expects to find on
    // their next visit. The write is deliberately non-suspending: the repository owns a scope that
    // outlives this composition.
    DisposableEffect(bookId) {
        onDispose { currentSaveHeight(currentHeightFraction) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            // The box is the viewport the mask is a fraction of: reading its height here is what
            // makes a drag mean "the same distance at any screen size".
            .onSizeChanged { viewportHeightPx = it.height },
    ) {
        AntiSpoilerOverlay(
            config = config.copy(heightFraction = heightFraction),
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        AntiSpoilerDragHandle(
            viewportHeightPx = viewportHeightPx,
            onDragDeltaY = { delta ->
                heightFraction = AntiSpoilerDrag.drag(heightFraction, delta, viewportHeightPx)
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                // Above the readers' bottom sliders instead of underneath them; see
                // [DRAG_PILL_BOTTOM_PADDING_DP].
                .padding(bottom = DRAG_PILL_BOTTOM_PADDING_DP),
            edgeZonePx = with(LocalDensity.current) { FILTER_EDGE_ZONE_DP.roundToPx() },
        )
    }
}

/**
 * The app's single [BookRepository], resolved from the process-wide graph.
 *
 * Same lookup as the readers' own resolver: one container, one repository, one write queue, so a
 * mask write and a position write of the same book cannot race through two queues.
 */
@Composable
private fun rememberBookRepository(): BookRepository {
    val context = LocalContext.current
    return remember(context.applicationContext) {
        (context.applicationContext as EreaderApplication).appContainer.bookRepository
    }
}
