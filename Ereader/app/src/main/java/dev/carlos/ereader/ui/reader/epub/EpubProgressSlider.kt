package dev.carlos.ereader.ui.reader.epub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import kotlin.math.abs
import kotlinx.coroutines.delay

/**
 * How close the navigator's reported progression must be to the released value before the thumb
 * trusts the navigator again.
 *
 * A jumped-to position is re-measured by the navigator (it lands on a text position, not on a pixel),
 * so it never comes back exactly equal to the requested value. 1% of the book is far below what a
 * user can see on a phone-width slider but well above that measurement noise.
 */
private const val SYNC_TOLERANCE = 0.01f

/**
 * How long a released jump keeps ownership of the thumb when the navigator does not move.
 *
 * A jump can be a no-op (a resource Readium cannot resolve). Without this the thumb would stay at the
 * requested position forever and lie about where the reader is.
 */
private const val PENDING_TARGET_TIMEOUT_MS = 1_000L

/**
 * Reading-progress slider of the EPUB reader (M4/T4, the EPUB flavor of PRD R15's progress slider).
 *
 * WHY a 0..1 slider here when the PDF reader uses one unit per page: reflowable text has no pages.
 * A "page 37 of 214" in an EPUB is a number the current font size invented, so the honest unit is
 * "how far into the book" — the same `totalProgression` the library card shows.
 *
 * Synchronisation is two-way and deliberately asymmetric, mirroring [dev.carlos.ereader.ui.reader.ReaderPageSlider]:
 * - navigator -> thumb happens on every recomposition, so scrolling moves the slider;
 * - thumb -> navigator only fires when the finger is released. Sending a jump on every drag event
 *   would have the navigator re-lay-out the text under the thumb, and Readium's `goTo` is a suspend
 *   call: the drag would stutter while the book repeatedly repositions itself.
 *
 * The release produces *one* location from the navigator, which travels through the normal emission
 * flow in [EpubReaderHost] (debounced save, no special case). So a slider jump persists exactly like a
 * page turn does — no extra write, and no way for the slider to fight the T3 debounce.
 *
 * @param progression the live position (0..1) from [EpubNavigationState.totalProgression].
 * @param onSeek the position the user asked for, in the same 0..1 unit.
 */
@Composable
internal fun EpubProgressSlider(
    progression: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    // The finger owns the value while it is down (`NaN` = not dragging), otherwise a navigator update
    // arriving mid-drag would snap the thumb back under it.
    var dragValue by remember { mutableStateOf(Float.NaN) }
    // The value the finger released, kept until the navigator reports it: `goTo` is asynchronous, so
    // without this the thumb would flash the old position for a frame after every jump.
    var pendingValue by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(progression, pendingValue) {
        val target = pendingValue ?: return@LaunchedEffect
        if (abs(progression - target) <= SYNC_TOLERANCE) {
            // The navigator arrived (near enough): it owns the thumb again.
            pendingValue = null
            return@LaunchedEffect
        }
        // A jump that does nothing must not leave the slider lying about the position.
        delay(PENDING_TARGET_TIMEOUT_MS)
        if (pendingValue == target) pendingValue = null
    }

    val value = when {
        !dragValue.isNaN() -> dragValue
        else -> pendingValue ?: progression
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        shape = RoundedCornerShape(16.dp),
        // Translucent like the PDF reader's: the text stays visible behind the control.
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val sliderDescription = stringResource(R.string.epub_reader_progress_slider)
            Slider(
                value = value,
                onValueChange = { dragValue = it },
                onValueChangeFinished = {
                    val target = dragValue
                    dragValue = Float.NaN
                    if (!target.isNaN()) {
                        pendingValue = target
                        onSeek(target)
                    }
                },
                valueRange = 0f..1f,
                modifier = Modifier
                    .weight(1f)
                    // TalkBack reads a bare slider as a percentage of an unnamed range; the
                    // description comes from strings.xml so translations stay in one place.
                    .semantics { contentDescription = sliderDescription },
            )
            Text(
                text = stringResource(
                    R.string.epub_reader_progress_percent,
                    // Reuses the library-card rule (round to nearest, clamp to 0..100) instead of
                    // repeating the arithmetic here — one definition of "how far along is this book".
                    EpubReadingPosition.progressPercent(
                        totalProgression = EpubProgress.progression(value),
                        fallback = 0,
                    ),
                ),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.End,
                // Fixed width floor: "8%" and "100%" must not resize the slider under the thumb.
                modifier = Modifier.widthIn(min = 56.dp),
            )
        }
    }
}
