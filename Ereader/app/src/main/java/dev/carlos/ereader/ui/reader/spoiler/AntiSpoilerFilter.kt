package dev.carlos.ereader.ui.reader.spoiler

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.EreaderApplication
import dev.carlos.ereader.data.BookRepository
import dev.carlos.ereader.data.ReaderPreferences
import dev.carlos.ereader.ui.reader.rememberReaderPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** How long the filter waits after the mask settles before writing its height to the database. */
private const val SPOILER_HEIGHT_WRITE_DEBOUNCE_MS = 500L

/**
 * Where the drag pill sits relative to the bottom edge, and how much of that edge the filter may
 * claim as a drag start — both derived from the bottom chrome the pill stacks on by
 * [AntiSpoilerGeometry.pillPlacement].
 *
 * WHY it is derived: both readers float their bottom chrome in that corner, and a pill lifted by
 * less than the chrome would sit *behind* it — the chrome is composed after the filter, so it would
 * win hit-testing and steal the pill's lower half, and the mask gesture would become unreachable,
 * not just low. The chrome is not a constant though (M8/T3, S3): it is the 84 dp slider card while
 * the reading chrome is up and the ~40 dp page-counter pill while it is hidden, so the reader
 * *measures* the chrome it composes and passes the height here ([AntiSpoilerFilter] takes it as
 * `bottomChromeHeightPx`). Lifting the pill by the measured footprint keeps one visual lane per
 * control — "justo encima de la pill del contador de paginas" — and deriving the edge zone from the
 * same number stops the two from drifting apart again.
 */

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
 * that only pass `bookId`, the stored height and the measured chrome height — no other screen
 * signature changes.
 *
 * T4 adds the other half of the filter's state here too: how the mask *paints* (opacity and gradient
 * softness), stored globally in [ReaderPreferences] and edited from [AntiSpoilerStyleSheet]. The two
 * halves meet in the one [AntiSpoilerConfig] this composable hands to [AntiSpoilerOverlay], which is
 * why the mask repaints the moment a slider is released — the collected style is snapshotted into
 * that config on every recomposition, no reopening required.
 */
@Composable
fun AntiSpoilerFilter(
    bookId: String,
    storedHeightFraction: Float?,
    // The height (px) of the bottom chrome the reader composes — the pill stacks directly on it
    // (M8/T3, S3). `null` until the first layout measures it: the placement then falls back to the
    // old lift and settles one frame later.
    bottomChromeHeightPx: Int? = null,
    modifier: Modifier = Modifier,
) {
    val repository = rememberBookRepository()
    val preferences = rememberReaderPreferences()
    val scope = rememberCoroutineScope()

    // Seed/dedupe/flush policy, keyed by book: navigating to another book must re-seed the mask
    // from *that* book's stored height instead of carrying the previous book's mask over.
    val heightStore = remember(bookId) { SpoilerHeightStore(storedHeightFraction) }
    // Compose recomposes on state reads while [SpoilerHeightStore] stays a plain JVM object, so the
    // height it holds is mirrored here for rendering. The mirror is written only right after a drag
    // mutates the holder, so the two cannot disagree.
    var heightFraction by remember(bookId) { mutableStateOf(heightStore.height) }
    // The height the drag arithmetic is measured against. Zero until the first layout pass, which
    // is why [AntiSpoilerDrag.drag] handles a zero viewport by leaving the fraction untouched.
    var viewportHeightPx by remember(bookId) { mutableStateOf(0) }

    // S4 (R24): how the mask paints. Collected, not copied: DataStore re-emits on every write, so a
    // slider release in the style sheet reaches this state and repaints the mask without reopening
    // the book. `null` is the still-loading / never-stored case, which resolves to the product
    // default — the exact look the mask had before this setting existed.
    val storedStyle by preferences.spoilerStyle.collectAsState(initial = null)
    val style = AntiSpoilerStyle.fromStored(
        opacity = storedStyle?.opacity,
        softness = storedStyle?.softness,
    )
    // Saveable: a rotation with the sheet open should not drop it (same rule as the reader's
    // reading-settings sheet).
    var styleSheetOpen by rememberSaveable { mutableStateOf(false) }

    // The writer. It hands the height to the repository only when the mask differs from what is on
    // disk — so merely opening a book writes nothing — and marks it saved at that very moment, so
    // the debounced write and the exit flush can never describe the same mask twice (every UPDATE
    // re-emits the whole `books` table, so the duplicate is not free).
    val persistHeight: () -> Unit = {
        if (heightStore.changedSinceSave()) {
            val height = heightStore.height
            heightStore.markSaved()
            repository.saveSpoilerHeight(bookId = bookId, heightFraction = height)
        }
    }
    // The effects below outlive a single recomposition (the debounce even outlives the gesture), so
    // they read the latest writer through a state holder instead of capturing a stale lambda.
    val currentPersistHeight by rememberUpdatedState(persistHeight)

    // Persistence policy, part 1 — debounce while dragging. A drag emits a delta per frame; writing
    // each one would invalidate the `books` table (and the library Flow behind it) dozens of times
    // for one gesture. 500 ms is the same window the readers use for their positions: longer than a
    // gesture settles, far shorter than a reading session.
    LaunchedEffect(bookId, heightFraction) {
        delay(SPOILER_HEIGHT_WRITE_DEBOUNCE_MS)
        currentPersistHeight()
    }

    // Part 2 — flush on exit. Leaving the reader cancels the effect above, so without this the last
    // half second of dragging would be lost, which is exactly the mask the user expects to find on
    // their next visit. The write is deliberately non-suspending: the repository owns a scope that
    // outlives this composition.
    DisposableEffect(bookId) {
        onDispose { currentPersistHeight() }
    }

    // M8/T3 (S3): the pill stacks on the bottom chrome that is actually on screen — the measured
    // chrome height is the lift, and the edge zone follows it (see AntiSpoilerGeometry.pillPlacement).
    val pillPlacement = AntiSpoilerGeometry.pillPlacement(
        bottomChromeDp = bottomChromeHeightPx?.let { px -> (px / LocalDensity.current.density).roundToInt() },
        pillHeightDp = AntiSpoilerGeometry.PILL_HEIGHT_DP,
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            // The box is the viewport the mask is a fraction of: reading its height here is what
            // makes a drag mean "the same distance at any screen size".
            .onSizeChanged { viewportHeightPx = it.height },
    ) {
        AntiSpoilerOverlay(
            // The mask renders from the *effective* config: the book's height (per book, R23) and
            // the globally stored paint style (R24). Nothing is hard-coded to the product default
            // any more, and a stored value or slider release changes this expression's inputs, so
            // the mask repaints in place.
            config = AntiSpoilerConfig(
                heightFraction = heightFraction,
                opacity = style.opacity,
                softness = style.softness,
            ),
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        AntiSpoilerDragHandle(
            viewportHeightPx = viewportHeightPx,
            onDragDeltaY = { delta ->
                heightStore.drag(dragDeltaYPx = delta, viewportHeightPx = viewportHeightPx)
                heightFraction = heightStore.height
            },
            onTap = { styleSheetOpen = true },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                // Directly on the bottom chrome (slider card or page-counter pill) instead of at a
                // fixed lift that covered the page's last lines; see [AntiSpoilerGeometry.pillPlacement].
                .padding(bottom = pillPlacement.liftDp.dp),
            edgeZonePx = with(LocalDensity.current) { pillPlacement.edgeZoneDp.dp.roundToPx() },
        )
    }

    if (styleSheetOpen) {
        AntiSpoilerStyleSheet(
            style = style,
            onStyleChange = { next ->
                // One write, one emit: the collected style below is what the mask paints from, so
                // the sheet closes on the same value it just showed. A preset arrives here as a
                // whole style, a slider as a copy of the current one (see the sheet's contract).
                scope.launch { preferences.setSpoilerStyle(opacity = next.opacity, softness = next.softness) }
            },
            onDismissRequest = { styleSheetOpen = false },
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
