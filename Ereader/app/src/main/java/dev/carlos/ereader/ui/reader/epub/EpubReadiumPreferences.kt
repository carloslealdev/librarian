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
 *
 * ## What each Readium preference actually means (3.4.0, verified in the sources jar)
 *
 * `ReflowableWebPreferences` is a bag of `Double`s with three different semantics, and mistaking one for
 * another is what broke the first build: the book opened as a single giant glyph per page. The units are
 * not guessable from the field names — they come from the code that consumes them.
 *
 * | preference       | semantics                                                                  |
 * |------------------|----------------------------------------------------------------------------|
 * | `fontSize`       | **multiplier** over the publisher's size. `ReadiumCssInjector` turns it into `Length.Percent(v)`, i.e. `--USER__fontSize: (v*100)%`, and ReadiumCSS applies that as `font-size` on `:root` *and* `zoom` on `body`. 1.0 = unchanged, default 1.0. |
 * | `lineHeight`     | **unitless CSS line-height** (a multiple of the font size). Injected as-is; ReadiumDocs recommend 1..2. Our 1.5 was already right. |
 * | `letterSpacing`  | **rem**, halved by the injector (`Length.Rem(v / 2)`); recommended 0..0.5. Not used by the app yet. |
 * | `wordSpacing`    | **rem** (`Length.Rem(v)`); recommended 0..1. Not used by the app. |
 * | `paragraphIndent`| **rem** (`Length.Rem(v)`); recommended 0..3. Not used by the app. |
 * | `minMargins`     | **factor over Readium's own 30 dp base gutter** (`LayoutConstants.baseMinMargins = 30.dp`, multiplied in `LayoutResolver`); default 1.0. Not a dp value. |
 * | `columnCount`    | number of columns; null = "as many as fit" (Readium computes it). Left null so pagination follows the screen. |
 * | `scroll`         | false = synthetic pagination (`readium-paged-on`), true = one long column. Default false. |
 * | `fontFamily`     | value class over the CSS family name; null = keep the publisher's fonts. |
 * | theme companions | `LightTheme`/`SepiaTheme`/`DarkTheme` set **only** colours and `overridePublisherColors` — they carry no type scale, so copying them cannot fix or break the sizes. |
 *
 * WHY the conversion lives in [ReflowableStyleValues] instead of inline `copy(…)` arguments: those four
 * numbers are the whole contract with the engine, and they are the part that can be wrong by a factor of
 * sixteen. Keeping them in one pure value makes every one of them assertable on the JVM (the Readium
 * data class itself is not: its static initializer calls `android.graphics.Color.parseColor`, which is a
 * stub in unit tests).
 */
internal fun ReaderSettings.toReadiumPreferences(): ReflowableWebPreferences {
    val style = toReflowableStyleValues()
    // The theme contributes the colours (background, text, links) and the "override the publisher's
    // colours" flag; Readium ships the three palettes as ready-made preferences so the app does not
    // invent its own idea of what sepia is.
    return theme.toReadiumTheme().copy(
        fontFamily = fontFamily.toReadiumFontFamily(),
        fontSize = style.fontSize,
        lineHeight = style.lineHeight,
        minMargins = style.minMargins,
        // S1: the mode is a navigator preference like the rest, so it travels in the same snapshot
        // instead of needing a second write. Applying both at once avoids a reflow per change.
        scroll = style.scroll,
    )
}

/**
 * The engine-facing numbers of a [ReaderSettings] snapshot, already in the units Readium expects.
 *
 * WHY this intermediate value and not the settings themselves: the settings hold *what the user chose*
 * (a size in sp, a gutter in dp) and Readium wants *how to style the engine* (a multiplier, a factor).
 * Naming the second thing separately is what keeps a future reading setting from being forwarded raw by
 * accident — adding a field here means deciding its unit, which is the step the first build skipped.
 */
internal data class ReflowableStyleValues(
    /** Readium's `fontSize`: 1.0 renders the publisher's own size. */
    val fontSize: Double,
    /** Readium's `lineHeight`: a unitless multiple of the font size. */
    val lineHeight: Double,
    /** Readium's `minMargins`: 1.0 renders Readium's 30 dp base gutter. */
    val minMargins: Double,
    /** Readium's `scroll`: false asks for synthetic pagination. */
    val scroll: Boolean,
)

/**
 * Readium's base page gutter in dp: the constant `minMargins` is a factor of.
 *
 * Mirrors `LayoutConstants.baseMinMargins` in readium-navigator-web-reflowable 3.4.0. If a future
 * Readium bumps it, the mapping below stays correct — the *rendered* gutter is what changes, and that is
 * Readium's call, not ours.
 */
internal const val READIUM_BASE_GUTTER_DP: Float = 30f

/**
 * Converts the user-facing settings into the engine's units.
 *
 * WHY a division and not a lookup table: both settings are *linear* in their engine value, and the two
 * bases are constants — the font size is a fraction of the reference size the sheet treats as "normal",
 * and the gutter is a fraction of Readium's base gutter. A table would just be the same arithmetic with
 * more places to get out of date.
 */
internal fun ReaderSettings.toReflowableStyleValues(): ReflowableStyleValues =
    ReflowableStyleValues(
        // The bug this fixes: the old mapping forwarded `fontSizeSp` unchanged, so a stored 16 became a
        // 1600% font size and a 16x zoom. Dividing by the reference size turns "16 sp" into the 1.0
        // Readium reads as "leave the book alone", and 32 sp into 2.0 — the same relationship, expressed
        // in the unit the engine actually uses.
        fontSize = (fontSizeSp / ReaderSettings.REFERENCE_FONT_SIZE_SP).toDouble(),
        // Already a multiplier in the model (1.5 = one and a half line), which is exactly what Readium's
        // unitless CSS `line-height` takes: nothing to convert.
        lineHeight = lineHeight.toDouble(),
        // The other half of the same bug: `minMargins` is a factor, not a dp distance, so the stored 16
        // dp asked for 480 dp of margin per side — on a 411 dp phone that is a negative column width.
        // Dividing by the base gutter makes the sheet's "dp" label literally true on screen.
        minMargins = (marginsDp / READIUM_BASE_GUTTER_DP).toDouble(),
        // Pagination is not disabled by anything in this snapshot: `scroll = false` is what produces
        // ReadiumCSS's `readium-paged-on`, and `columnCount` is left null so Readium decides how many
        // columns fit. A page turn therefore changes the page even though our preferences say nothing
        // about gestures.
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
