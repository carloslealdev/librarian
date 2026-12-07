package dev.carlos.ereader.ui.reader.epub

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import dev.carlos.ereader.data.ReaderBrightness
import dev.carlos.ereader.data.ReaderFontFamily
import dev.carlos.ereader.data.ReaderSettingRange
import dev.carlos.ereader.data.ReaderSettings
import dev.carlos.ereader.data.ReaderTheme
import dev.carlos.ereader.ui.reader.ReaderKeepScreenOnRow
import kotlin.math.roundToInt

/**
 * The reading-settings sheet of the EPUB reader (M4/T5, spec S3/R14: font family/size, line spacing,
 * margins, theme, brightness).
 *
 * WHAT the user gets: one bottom sheet with six controls, opened from the `Aa` action in the top bar.
 * A bottom sheet rather than a full screen because the reading text has to stay visible: choosing a
 * theme or a font size is a *comparison* ("is this better?"), and a settings screen that covers the book
 * forces the user to remember what the old page looked like.
 *
 * WHY every control reports a finished value instead of driving the store from here: the sheet is
 * stateless (it renders [settings] and calls back), so it can be previewed and reasoned about without a
 * DataStore. The screen owns the writes.
 *
 * WHY sliders commit on release, not on every pixel: each write is a DataStore round trip *and* a
 * re-layout of the whole book by Readium (the CSS is recomputed and the text re-paginated). Committing
 * while the finger moves would re-flow the book dozens of times per second and fight the gesture. The
 * local drag state below keeps the number under the thumb live so the user still sees where they are.
 *
 * @param settings the current stored settings: the sheet renders whichever values the reader is using.
 * @param onKeepScreenOnChange the new "keep screen on" choice (M6/T5, S5/R17). It is the same stored
 *   preference the PDF reader's settings sheet edits; the screen owns the write.
 * @param onDismissRequest closed by the scrim, a swipe, or the system back gesture.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EpubReadingSettingsSheet(
    settings: ReaderSettings,
    onFontSizeChange: (Float) -> Unit,
    onFontFamilyChange: (ReaderFontFamily) -> Unit,
    onLineHeightChange: (Float) -> Unit,
    onMarginsChange: (Float) -> Unit,
    onThemeChange: (ReaderTheme) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onDismissRequest: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                // Long enough to scroll on a small phone in landscape; the sheet grows with its content
                // but never past the screen, so the reading text stays partly visible.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                // The navigation bar would otherwise sit on top of the last slider: immersive mode hides
                // the bars, and a swipe brings them back over the sheet.
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(
                text = stringResource(R.string.epub_reader_settings_title),
                style = MaterialTheme.typography.titleLarge,
            )

            // S3 "font size": the range and its step come from the model, so the thumb can only land on
            // a size the reader would also accept from storage.
            SettingSlider(
                title = stringResource(R.string.epub_reader_settings_font_size),
                range = ReaderSettings.FONT_SIZE,
                value = settings.fontSizeSp,
                format = { stringResource(R.string.epub_reader_settings_value_sp, it) },
                onCommit = onFontSizeChange,
            )

            SettingChoices(
                title = stringResource(R.string.epub_reader_settings_font_family),
                options = ReaderFontFamily.entries,
                selected = settings.fontFamily,
                label = { it.label() },
                onSelect = onFontFamilyChange,
            )

            SettingSlider(
                title = stringResource(R.string.epub_reader_settings_line_spacing),
                range = ReaderSettings.LINE_HEIGHT,
                value = settings.lineHeight,
                format = { stringResource(R.string.epub_reader_settings_value_multiplier, it) },
                onCommit = onLineHeightChange,
            )

            SettingSlider(
                title = stringResource(R.string.epub_reader_settings_margins),
                range = ReaderSettings.MARGINS,
                value = settings.marginsDp,
                format = { stringResource(R.string.epub_reader_settings_value_dp, it) },
                onCommit = onMarginsChange,
            )

            SettingChoices(
                title = stringResource(R.string.epub_reader_settings_theme),
                options = ReaderTheme.entries,
                selected = settings.theme,
                label = { it.label() },
                onSelect = onThemeChange,
            )

            // S3 "brightness": the slider runs over the stored value's own track, whose leftmost position
            // is the follow-system choice (see EpubBrightness). The label says which of the two is active
            // rather than printing "-1.0" — the sentinel is an implementation detail.
            SettingSlider(
                title = stringResource(R.string.epub_reader_settings_brightness),
                range = EpubBrightness.SLIDER_RANGE,
                value = EpubBrightness.sliderFraction(settings.brightness),
                format = { fraction ->
                    val brightness = EpubBrightness.brightnessAt(fraction)
                    if (ReaderBrightness.isFollowSystem(brightness)) {
                        stringResource(R.string.epub_reader_settings_brightness_system)
                    } else {
                        stringResource(
                            R.string.epub_reader_settings_value_percent,
                            (brightness * 100).roundToInt(),
                        )
                    }
                },
                onCommit = { fraction -> onBrightnessChange(EpubBrightness.brightnessAt(fraction)) },
            )

            // S5/R17 "option keep screen on": the same switch the PDF reader's settings sheet renders
            // (ReaderKeepScreenOnRow), bound to the same global preference. Off means "let the system
            // sleep the screen as usual", which is why the row needs no explanation line.
            ReaderKeepScreenOnRow(
                checked = settings.isKeepScreenOn,
                onCheckedChange = onKeepScreenOnChange,
            )
        }
    }
}

/**
 * A titled slider that edits a [ReaderSettingRange] and reports the released value.
 *
 * Kept private and generic so all four numeric settings share one interaction: the same snapping, the
 * same tick marks, the same "commit on release" rule. A per-setting slider would let them drift apart.
 */
@Composable
private fun SettingSlider(
    title: String,
    range: ReaderSettingRange,
    value: Float,
    format: @Composable (Float) -> String,
    onCommit: (Float) -> Unit,
) {
    // The finger owns the value while it is down (null = not dragging). Without this the slider would
    // snap back to the stored value on every recomposition caused by an unrelated settings write.
    var dragged by remember { mutableStateOf<Float?>(null) }
    val fraction = dragged ?: range.fraction(value)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                // While dragging, print the value the finger is on, not the one still stored: the label
                // is the only feedback the user has until they release.
                text = format(dragged?.let(range::valueAt) ?: value),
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
                if (released != null) onCommit(range.valueAt(released))
            },
            // One tick per stored value: the thumb visibly lands on the same sizes the reader stores
            // (Compose wants the number of positions *between* the ends).
            steps = (range.stepCount - 1).coerceAtLeast(0),
            modifier = Modifier.semantics { contentDescription = title },
        )
    }
}

/**
 * A titled row of single-choice chips, used for themes and font families.
 *
 * WHY chips and not a dropdown: the options are few, they are the whole point of the control (nobody
 * opens "font" to pick the third item blindly), and a chip row shows the current choice without a tap.
 */
@Composable
private fun <T> SettingChoices(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = title, style = MaterialTheme.typography.titleSmall)
        Row(
            // Horizontally scrollable so five font names fit on a narrow phone without shrinking the
            // tap targets below the accessibility minimum.
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(text = label(option)) },
                )
            }
        }
    }
}

/** The user-visible name of a font choice (S3): the enum name is storage, this is the label. */
@Composable
private fun ReaderFontFamily.label(): String = stringResource(
    when (this) {
        ReaderFontFamily.PUBLISHER -> R.string.epub_reader_settings_font_publisher
        ReaderFontFamily.SERIF -> R.string.epub_reader_settings_font_serif
        ReaderFontFamily.SANS_SERIF -> R.string.epub_reader_settings_font_sans_serif
        ReaderFontFamily.MONOSPACE -> R.string.epub_reader_settings_font_monospace
        ReaderFontFamily.OPEN_DYSLEXIC -> R.string.epub_reader_settings_font_dyslexic
    },
)

/** The user-visible name of a theme (S3): "Night", not "NIGHT". */
@Composable
private fun ReaderTheme.label(): String = stringResource(
    when (this) {
        ReaderTheme.DAY -> R.string.epub_reader_settings_theme_day
        ReaderTheme.SEPIA -> R.string.epub_reader_settings_theme_sepia
        ReaderTheme.NIGHT -> R.string.epub_reader_settings_theme_night
    },
)
