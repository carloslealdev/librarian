package dev.carlos.ereader.ui.reader.spoiler

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import kotlin.math.roundToInt

/**
 * The anti-spoiler style sheet (M5/T4, PRD R24 "configurable opacity, gradient softness, and quick
 * presets").
 *
 * WHAT the user gets: tapping the drag pill opens one compact bottom sheet with three ways to change
 * how hard the mask hides — an opacity slider, a gradient-softness slider and three preset chips.
 * A bottom sheet rather than a settings screen, for the same reason the reading-settings sheet is one
 * (see `EpubReadingSettingsSheet`): tuning the filter is a *comparison* ("can I still read the last
 * line?"), so the page and the mask have to stay visible while the sheet is open.
 *
 * WHY the sheet is stateless: it renders the [style] it is given and reports a finished style back.
 * The owner (`AntiSpoilerFilter`) does the storing, so this composable can be previewed and reasoned
 * about without a DataStore, and there is exactly one place that knows how the style is persisted.
 *
 * WHY each control reports a WHOLE style rather than one field: the two numbers are only meaningful
 * together (opacity 0 hides nothing whatever the softness is), so every control hands back the pair
 * it wants and never a lone field. A preset applies its pair wholesale; a slider copies the other
 * field from the style it is rendering.
 *
 * @param style the style the mask is painting right now: the sliders and the selected chip follow it.
 * @param onStyleChange a finished style to store (on slider release, or on a chip tap).
 * @param onDismissRequest closed by the scrim, a swipe, or the system back gesture.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AntiSpoilerStyleSheet(
    style: AntiSpoilerStyle,
    onStyleChange: (AntiSpoilerStyle) -> Unit,
    onDismissRequest: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                // The navigation bar would otherwise sit on top of the last slider: immersive mode
                // hides the bars, and a swipe brings them back over the sheet.
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(
                text = stringResource(R.string.anti_spoiler_title),
                style = MaterialTheme.typography.titleLarge,
            )

            // Presets first: they are the one-tap answer, and a user who is happy with a look never
            // has to touch a slider. The chips show which look is active by exact match — a style
            // dragged away from every preset simply leaves all three unselected.
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.anti_spoiler_presets),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AntiSpoilerPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = preset.style == style,
                            onClick = { onStyleChange(style.withPreset(preset)) },
                            label = { Text(text = preset.label()) },
                        )
                    }
                }
            }

            // S4 "opacity": how much the mask hides at its bottom edge. 0 makes the filter invisible
            // (the user can effectively switch it off without leaving the sheet).
            StyleSlider(
                title = stringResource(R.string.anti_spoiler_opacity),
                value = style.opacity,
                onCommit = { opacity -> onStyleChange(style.copy(opacity = opacity)) },
            )

            // S4 "gradient softness": the slice of the mask used by the fade. 0 is a hard edge,
            // 1 fades from the very top of the mask — the strongest gradient.
            StyleSlider(
                title = stringResource(R.string.anti_spoiler_softness),
                value = style.softness,
                onCommit = { softness -> onStyleChange(style.copy(softness = softness)) },
            )
        }
    }
}

/**
 * A titled 0..1 slider that reports the value the finger released on.
 *
 * Same interaction rule as the reading-settings sliders (`EpubReadingSettingsSheet`), repeated here
 * because that helper is private to the EPUB package: while the finger is down the local drag state
 * owns the thumb, so the slider cannot snap back to the stored value on a recomposition caused by an
 * unrelated change; only the release is committed. Committing per pixel would write the DataStore
 * dozens of times per gesture.
 */
@Composable
private fun StyleSlider(
    title: String,
    value: Float,
    onCommit: (Float) -> Unit,
) {
    // null = the finger is not down. Any non-null value is what the thumb should show right now.
    var dragged by remember { mutableStateOf<Float?>(null) }
    val fraction = dragged ?: value.coerceIn(0f, 1f)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                // While dragging, print where the finger is, not what is still stored: the label is
                // the only feedback the user has until they release.
                text = stringResource(
                    R.string.anti_spoiler_value_percent,
                    percentOf(dragged ?: value),
                ),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = fraction,
            onValueChange = { dragged = it.coerceIn(0f, 1f) },
            onValueChangeFinished = {
                val released = dragged
                dragged = null
                if (released != null) onCommit(released)
            },
        )
    }
}

/** The user-visible name of a preset (S4): the enum name is the model, this is the label. */
@Composable
private fun AntiSpoilerPreset.label(): String = stringResource(
    when (this) {
        AntiSpoilerPreset.LIGHT -> R.string.anti_spoiler_preset_light
        AntiSpoilerPreset.BALANCED -> R.string.anti_spoiler_preset_balanced
        AntiSpoilerPreset.FULL -> R.string.anti_spoiler_preset_full
    },
)

/**
 * The 0..100 a slider prints for a 0..1 value.
 *
 * WHY this survives as code and is not a string resource: the clamp and the rounding are arithmetic,
 * not language — only the "%" around it is text (see `R.string.anti_spoiler_value_percent`).
 */
private fun percentOf(value: Float): Int = (value.coerceIn(0f, 1f) * 100).roundToInt()
