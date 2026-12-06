package dev.carlos.ereader.ui.reader.spoiler

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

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
    val mask = Color.Black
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
