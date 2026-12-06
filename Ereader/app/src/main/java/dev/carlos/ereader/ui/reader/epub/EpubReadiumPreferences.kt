@file:OptIn(ExperimentalReadiumApi::class)

package dev.carlos.ereader.ui.reader.epub

import dev.carlos.ereader.data.ReaderFontFamily
import dev.carlos.ereader.data.ReaderSettings
import dev.carlos.ereader.data.ReaderTheme
import org.readium.navigator.web.reflowable.preferences.ReflowableWebPreferences
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.shared.ExperimentalReadiumApi

/**
 * The one place where the app's reading settings become Readium preferences (M4/T5, S3/R14).
 *
 * WHY the conversion is a pure function of the settings: the host uses it twice — once as the
 * navigator's *initial* preferences (so a book never flashes at the wrong size before the first frame)
 * and once on every settings change while reading. Two mappings would drift; one is enough.
 *
 * WHY `controller.preferences = controller.preferences.copy(…)`-style assignment and NOT Readium's
 * `PreferencesEditor`: 3.4.0's `PreferencesEditor` is only `readPreferences()/clear()`, not the mutable
 * editor of the 2.x line — there is no per-property "increment/range/clear" API left to drive. The
 * supported 3.x path is the [org.readium.navigator.common.PreferencesController] property setter, which
 * takes a complete `ReflowableWebPreferences` and re-style the live rendition (no reopen, and the locator
 * is preserved). So each change builds a whole snapshot here. That is why the whole settings model is one
 * immutable value: every write is a full snapshot anyway.
 */
internal fun ReaderSettings.toReadiumPreferences(): ReflowableWebPreferences =
    // The theme contributes the colours (background, text, links) and the "override the publisher's
    // colours" flag; Readium ships the three palettes as ready-made preferences so the app does not
    // invent its own idea of what sepia is.
    theme.toReadiumTheme().copy(
        fontFamily = fontFamily.toReadiumFontFamily(),
        fontSize = fontSizeSp.toDouble(),
        lineHeight = lineHeight.toDouble(),
        // Readium 3.4.0 names this `minMargins` (2.x called it `pageMargins`); it is the minimum page
        // gutter in dp, which is the unit the sheet's "margins" slider works in.
        minMargins = marginsDp.toDouble(),
        // S1: the mode is a navigator preference like the rest, so it travels in the same snapshot
        // instead of needing a second write. Applying both at once avoids a reflow per change.
        scroll = isScroll,
    )

/**
 * Maps a theme onto Readium's palette.
 *
 * WHY the toolkit's ready-made palettes and not hand-picked colours: `ReflowableWebPreferences` ships
 * three complete preference snapshots as companion properties (`LightTheme`, `SepiaTheme`, `DarkTheme` —
 * capitalised in 3.4.0). They set the background, the text colour and `overridePublisherColors`, which is
 * the part that actually makes a theme visible on a book whose publisher hard-coded its own colours.
 * Reproducing those three palettes here would mean picking contrast pairs by eye and maintaining them.
 */
private fun ReaderTheme.toReadiumTheme(): ReflowableWebPreferences = when (this) {
    ReaderTheme.DAY -> ReflowableWebPreferences.LightTheme
    ReaderTheme.SEPIA -> ReflowableWebPreferences.SepiaTheme
    ReaderTheme.NIGHT -> ReflowableWebPreferences.DarkTheme
}

/**
 * Maps a font family onto Readium's, or null for "keep the publisher's fonts".
 *
 * Null is the *absence* of the preference, not a magic value: Readium then leaves the book's own
 * `font-family` declarations alone. [FontFamily] is a value class over the CSS family name, and these
 * constants are the ones its CSS injector knows how to serve (the generic CSS families plus OpenDyslexic,
 * whose font file ships inside the navigator AAR).
 */
private fun ReaderFontFamily.toReadiumFontFamily(): FontFamily? = when (this) {
    ReaderFontFamily.PUBLISHER -> null
    ReaderFontFamily.SERIF -> FontFamily.SERIF
    ReaderFontFamily.SANS_SERIF -> FontFamily.SANS_SERIF
    ReaderFontFamily.MONOSPACE -> FontFamily.MONOSPACE
    ReaderFontFamily.OPEN_DYSLEXIC -> FontFamily.OPEN_DYSLEXIC
}
