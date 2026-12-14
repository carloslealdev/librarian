package dev.carlos.ereader.ui.reader.spoiler

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import kotlin.math.roundToInt

/**
 * The anti-spoiler mask (M5/T1, PRD R21 "opaque/gradient overlay anchored to the bottom of the
 * screen, covering the last lines while reading").
 *
 * Composition contract: each reader already hosts its floating bottom chrome inside one shared
 * `Box` (the EPUB progress slider and the PDF page slider are `align(Alignment.BottomCenter)`
 * siblings of the rendition). This overlay follows that pattern — it is drawn *above* the reading
 * content and covers a [AntiSpoilerConfig.heightFraction] of that box, i.e. the last lines.
 *
 * Deliberately no `pointerInput` here: a plain drawing box is not hit-testable, so page swipes,
 * pinch-zoom and Readium's tap handling pass straight through to the content underneath. The drag
 * handle for raising/lowering the mask (R22) is a small, separately hit-testable area added in T2.
 *
 * Painting: a vertical brush whose alpha ramp is exactly [AntiSpoilerGeometry.alphaAt] — fully
 * transparent at the mask's top edge, ramping to [AntiSpoilerConfig.opacity] over the softness
 * zone, and holding it to the bottom edge of the screen. Softness 0 paints a uniformly opaque
 * rectangle.
 */
@Composable
fun AntiSpoilerOverlay(
    config: AntiSpoilerConfig,
    modifier: Modifier = Modifier,
) {
    val mask = AntiSpoilerPalette.mask
    val maxAlpha = config.opacity.coerceIn(0f, 1f)
    val softness = config.softness.coerceIn(0f, 1f)
    val brush = when {
        softness <= 0f -> Brush.verticalGradient(
            colors = listOf(mask.copy(alpha = maxAlpha), mask.copy(alpha = maxAlpha)),
        )
        softness >= 1f -> Brush.verticalGradient(
            colors = listOf(mask.copy(alpha = 0f), mask.copy(alpha = maxAlpha)),
        )
        else -> Brush.verticalGradient(
            colorStops = arrayOf(
                0f to mask.copy(alpha = AntiSpoilerGeometry.alphaAt(maxAlpha, softness, 0f)),
                softness to mask.copy(alpha = AntiSpoilerGeometry.alphaAt(maxAlpha, softness, softness)),
                1f to mask.copy(alpha = AntiSpoilerGeometry.alphaAt(maxAlpha, softness, 1f)),
            ),
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight(config.heightFraction.coerceIn(0f, 1f))
            .background(brush),
    )
}

/**
 * The drag handle for raising/lowering the mask (M5/T2, PRD R22 "drag from the bottom edge").
 *
 * Arbitration story: this handle is the ONLY hit-testable anti-spoiler node. It is a small pill
 * anchored to the bottom edge of the screen, so page swipes and pinch gestures that start anywhere
 * else — including the bottom corners — still reach the reader underneath. A drag is claimed only
 * when it both starts on the pill and starts inside the bottom edge zone
 * ([AntiSpoilerDrag.isEdgeStart], latched at gesture start), so the filter never eats a gesture
 * that belongs to the readers. On top of that, only *vertical* drags are reported: horizontal
 * movement never adjusts the mask.
 *
 * The pill is drawn light, ringed in [AntiSpoilerPalette.handleBorder]: it does *not* always sit over a
 * dark mask (the gradient is faint near the mask's top edge, and the pill band is inside it on a small
 * screen), so its own two tones have to identify it — see the palette (M6/T13, S12). Vertical drags report
 * raw pixel deltas via [onDragDeltaY]; the owner maps them to height with [AntiSpoilerDrag.drag] so
 * the mask tracks the finger smoothly. A tap on the pill reports [onTap], which is how the style
 * sheet opens (M5/T4).
 *
 * Two gestures, two detectors: [detectVerticalDragGestures] and [detectTapGestures] live in separate
 * `pointerInput` modifiers on the same node, the same way `PdfReaderScreen`'s `ZoomablePage` pairs
 * its zoom and tap detectors. Two `pointerInput` blocks each get their own coroutine and their own
 * hit-test pass, so a drag that never passes touch slop simply also reports a tap, and a real drag
 * cancels the tap detector instead of the two fighting inside one `awaitPointerEventScope`.
 *
 * Placement: the pill is 28 dp tall (the shared [AntiSpoilerGeometry.PILL_HEIGHT_DP]) and the owner
 * stacks it directly on the bottom chrome that is on screen — the readers' slider card or their
 * page-counter pill — with [AntiSpoilerGeometry.pillPlacement], which also derives the default
 * [edgeZonePx]. A pill lifted by less than the chrome would sit behind it and lose its lower half to
 * the chrome's gesture band; one lifted by a fixed amount would float over the page's last lines
 * (M8/T3, S3).
 *
 * Measurement: the pill's top is read with `positionInParent()`, not `positionInWindow()`. The
 * [viewportHeightPx] it is compared against is the height of the owner's reading box, which is the
 * pill's *parent*, while the window also contains the top app bar — with the bar visible the two
 * heights disagree by the bar's height, so a window-relative offset would place the pill outside
 * the bottom edge zone and [AntiSpoilerDrag.isEdgeStart] would always fail. The handle is a direct
 * child of that viewport-sized box (see `AntiSpoilerFilter`), so parent coordinates are the same
 * space as [viewportHeightPx].
 *
 * Accessibility (M6/T13, S12): this is the app's only control drawn without text, so until the pass it
 * had no accessible name at all and a screen reader could not find it. The pill now carries a localized
 * description and an accessibility click that reuses [onTap] — a name TalkBack cannot act on would be
 * half a control, and touch exploration never reaches a custom `pointerInput`. Nothing about the gesture
 * changes: the semantics node adds no hit area and consumes no pointer, which keeps the M5 rule (the
 * pill is the only hit-testable anti-spoiler node and it never eats a reader gesture) intact.
 */
@Composable
fun AntiSpoilerDragHandle(
    viewportHeightPx: Int,
    onDragDeltaY: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onTap: () -> Unit = {},
    edgeZonePx: Int = with(LocalDensity.current) { EDGE_ZONE_DP.roundToPx() },
) {
    var handleTopInParentPx by remember { mutableStateOf(0f) }
    var claimed by remember { mutableStateOf(false) }
    val currentHandleTop by rememberUpdatedState(handleTopInParentPx)
    val currentOnDragDeltaY by rememberUpdatedState(onDragDeltaY)
    val currentOnTap by rememberUpdatedState(onTap)
    val handleDescription = stringResource(R.string.anti_spoiler_handle)

    Box(
        modifier = modifier
            .onGloballyPositioned { handleTopInParentPx = it.positionInParent().y }
            .width(HANDLE_WIDTH_DP.dp)
            .height(AntiSpoilerGeometry.PILL_HEIGHT_DP.dp)
            .clip(HANDLE_SHAPE)
            .background(AntiSpoilerPalette.handle.copy(alpha = AntiSpoilerPalette.handleAlpha))
            // The ring that keeps the pill identifiable when the white body merges with a bright page: the
            // mask under the pill is only as dark as the gradient there, and a white pill on a white page
            // is no pill at all (M6/T13, S12 — see AntiSpoilerPalette.handleBorder). A draw modifier: it
            // adds no hit area, so the M5 rule (one hit-testable anti-spoiler node) is untouched.
            .border(
                width = HANDLE_BORDER_DP.dp,
                color = AntiSpoilerPalette.handleBorder,
                shape = HANDLE_SHAPE,
            )
            // The accessible half of the control. `currentOnTap` is read at invocation time, so the
            // action always calls the latest callback without restarting anything.
            .semantics {
                contentDescription = handleDescription
                role = Role.Button
                onClick(label = handleDescription) {
                    currentOnTap()
                    true
                }
            }
            .pointerInput(viewportHeightPx, edgeZonePx) {
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        claimed = AntiSpoilerDrag.isEdgeStart(
                            startYPx = (currentHandleTop + offset.y).roundToInt(),
                            viewportHeightPx = viewportHeightPx,
                            edgeZonePx = edgeZonePx,
                        )
                    },
                    onDragEnd = { claimed = false },
                    onDragCancel = { claimed = false },
                    onVerticalDrag = { change, dragAmount ->
                        if (claimed) {
                            change.consume()
                            currentOnDragDeltaY(dragAmount)
                        }
                    },
                )
            }
            // Keyed on `Unit` like the drag detector above: keying a detector on the callback would
            // restart it mid-gesture. [currentOnTap] already reads the latest lambda.
            .pointerInput(Unit) {
                detectTapGestures(onTap = { currentOnTap() })
            },
    )
}

private const val HANDLE_WIDTH_DP = 108

/** Thickness (dp) of the pill's ring: a hairline that reads as an edge, not as a second control. */
private const val HANDLE_BORDER_DP = 1

/** The pill's rounded ends, shared by its clip and its ring so the two cannot disagree. */
private val HANDLE_SHAPE = RoundedCornerShape(percent = 50)

/**
 * Default bottom edge zone (dp) inside which a drag may be claimed.
 *
 * Derived from [AntiSpoilerGeometry.pillPlacement] so it always reaches above the pill's top edge
 * (lift + pill height + margin) instead of being a second hand-tuned number that can drift below the
 * pill and make every drag fail [AntiSpoilerDrag.isEdgeStart].
 */
private val EDGE_ZONE_DP = AntiSpoilerGeometry.pillPlacement(
    bottomChromeDp = AntiSpoilerGeometry.SLIDER_CARD_HEIGHT_DP,
    pillHeightDp = AntiSpoilerGeometry.PILL_HEIGHT_DP,
).edgeZoneDp.dp
