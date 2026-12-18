package dev.carlos.ereader.ui.shelves

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import dev.carlos.ereader.R
import dev.carlos.ereader.model.ShelfPalette

/**
 * The colours one preset palette paints for one resolved app theme (M9/T4, S2; board since M9/T5, S5).
 *
 * [container] is the alcove plate the section paints behind a shelf's books, [onContainer] the ink drawn
 * on it, [accent] the palette's identity colour (the switcher dot and the swatch), and [board] /
 * [boardLip] the shelf board (the wooden ledge the books stand on) and its darker front edge.
 */
data class ShelfColors(
    val container: Color,
    val onContainer: Color,
    val accent: Color,
    val board: Color,
    val boardLip: Color,
)

/** A spine's leather in one resolved app theme (M9/T5, S5): the plate, the title ink and the band lines. */
data class SpineColors(
    val plate: Color,
    val ink: Color,
    val band: Color,
)

/**
 * The six spine leathers, resolved for one app theme (M9/T5, S5).
 *
 * WHY here and not in the composable: a spine is the reference's own leather (`spine-olive` #5B6E52,
 * `spine-ochre` #C48A3A, `spine-rust` #A64B38, `spine-slate` #4B5D6E, `spine-plum` #6E424D,
 * `spine-walnut` #6B4E3D), not the shelf's palette — the palette paints the alcove and the board, the
 * books keep their own colours like real books on a painted shelf. Keeping the mapping non-composable
 * lets `SpinePaletteColorsTest` measure both themes: the honeyed ochre takes the reference's dark ink,
 * every deeper leather takes the light ink, and the dark theme deepens the leather so a spine does not
 * glow on the dark plate.
 */
object SpinePaletteColors {

    /** Resolves a spine's colours for the app theme resolved to [darkTheme]. */
    fun of(tone: SpineTone, darkTheme: Boolean): SpineColors {
        val lightPlate = when (tone) {
            SpineTone.OLIVE -> Color(0xFF5B6E52)
            SpineTone.OCHRE -> Color(0xFFC48A3A)
            SpineTone.RUST -> Color(0xFFA64B38)
            SpineTone.SLATE -> Color(0xFF4B5D6E)
            SpineTone.PLUM -> Color(0xFF6E424D)
            SpineTone.WALNUT -> Color(0xFF6B4E3D)
        }
        val plate = if (darkTheme) lightPlate.darken(0.72f) else lightPlate
        // The reference's `darkInk` flag: only the honeyed ochre is too light for white lettering.
        val ink = if (!darkTheme && tone == SpineTone.OCHRE) DarkInk else LightInk
        return SpineColors(plate = plate, ink = ink, band = ink.copy(alpha = 0.28f))
    }

    /** The reference's `light-on-primary`: the lettering every dark leather is read with. */
    private val LightInk = Color(0xFFFFFFFF)

    /** The reference's `light-on-surface`: the `darkInk` the honeyed ochre is read with. */
    private val DarkInk = Color(0xFF1C1C19)
}

/**
 * The one mapping from a preset palette to the colours the shelves UI paints (M9/T4, S2).
 *
 * WHY the colours live here and not in `model/Shelf.kt`: a stored shelf row carries only the preset key,
 * so colour is presentation that follows the app theme — the model stays free of `Color`. WHY the input
 * is a plain `darkTheme: Boolean` and never `ThemeMode`: M8's layering rule (`ThemeWiringContractTest`)
 * keeps the resolved flag (`LocalAppDarkTheme`) as the only theme input the screens consume, so no UI
 * file can disagree with the theme painted at the root.
 *
 * The light values are the reference's own pairs (`design/bookshelves/code.html`: `shelf-terracotta`
 * #B4533C on `shelf-terracotta-soft` #F5E4DF, and so on for sage, amber, plum, cedar). The dark values
 * are the same hues deepened so the plate reads as a dark surface while the ink and accent still clear
 * WCAG AA on it (`ShelfPaletteColorsTest` measures both themes).
 */
object ShelfPaletteColors {

    /** Resolves the palette's colours for the app theme resolved to [darkTheme]. */
    fun of(palette: ShelfPalette, darkTheme: Boolean): ShelfColors =
        if (darkTheme) palette.darkColors() else palette.lightColors()

    private fun ShelfPalette.lightColors(): ShelfColors = when (this) {
        ShelfPalette.TERRACOTTA -> ShelfColors(
            container = Color(0xFFF5E4DF),
            onContainer = InkLight,
            accent = Color(0xFFB4533C),
            board = Color(0xFFB4533C),
            boardLip = Color(0xFFB4533C).darken(0.78f),
        )

        ShelfPalette.SAGE -> ShelfColors(
            container = Color(0xFFE3ECE5),
            onContainer = InkLight,
            accent = Color(0xFF4A6B53),
            board = Color(0xFF4A6B53),
            boardLip = Color(0xFF4A6B53).darken(0.78f),
        )

        ShelfPalette.AMBER -> ShelfColors(
            container = Color(0xFFF7EBD9),
            onContainer = InkLight,
            accent = Color(0xFFA86924),
            board = Color(0xFFA86924),
            boardLip = Color(0xFFA86924).darken(0.78f),
        )

        ShelfPalette.PLUM -> ShelfColors(
            container = Color(0xFFF2E2E5),
            onContainer = InkLight,
            accent = Color(0xFF7A3E48),
            board = Color(0xFF7A3E48),
            boardLip = Color(0xFF7A3E48).darken(0.78f),
        )

        ShelfPalette.CEDAR -> ShelfColors(
            container = Color(0xFFF2E6DD),
            onContainer = InkLight,
            accent = Color(0xFF8A4F2B),
            board = Color(0xFF8A4F2B),
            boardLip = Color(0xFF8A4F2B).darken(0.78f),
        )
    }

    private fun ShelfPalette.darkColors(): ShelfColors = when (this) {
        ShelfPalette.TERRACOTTA -> ShelfColors(
            container = Color(0xFF35211C),
            onContainer = InkDark,
            accent = Color(0xFFE79379),
            board = Color(0xFFE79379),
            boardLip = Color(0xFFE79379).darken(0.78f),
        )

        ShelfPalette.SAGE -> ShelfColors(
            container = Color(0xFF1E2A22),
            onContainer = InkDark,
            accent = Color(0xFF8FB89A),
            board = Color(0xFF8FB89A),
            boardLip = Color(0xFF8FB89A).darken(0.78f),
        )

        ShelfPalette.AMBER -> ShelfColors(
            container = Color(0xFF302415),
            onContainer = InkDark,
            accent = Color(0xFFE0A85C),
            board = Color(0xFFE0A85C),
            boardLip = Color(0xFFE0A85C).darken(0.78f),
        )

        ShelfPalette.PLUM -> ShelfColors(
            container = Color(0xFF2E1D21),
            onContainer = InkDark,
            accent = Color(0xFFD48D9A),
            board = Color(0xFFD48D9A),
            boardLip = Color(0xFFD48D9A).darken(0.78f),
        )

        ShelfPalette.CEDAR -> ShelfColors(
            container = Color(0xFF2E211A),
            onContainer = InkDark,
            accent = Color(0xFFD79A6E),
            board = Color(0xFFD79A6E),
            boardLip = Color(0xFFD79A6E).darken(0.78f),
        )
    }

    /** The reference's `light-on-surface`: the dark ink every light plate is read with. */
    private val InkLight = Color(0xFF1C1C19)

    /** The reference's `dark-on-surface`: the light ink every dark plate is read with. */
    private val InkDark = Color(0xFFE6E2DD)
}

/** Darkens an RGB colour in place (no alpha change) — how a board's lip and a dark spine are derived. */
private fun Color.darken(factor: Float): Color = Color(red * factor, green * factor, blue * factor, alpha)

/**
 * The English name of a preset palette (M9/T4, S2).
 *
 * WHY a resource lookup and not a string on the enum: the label is user-facing copy, so it lives in
 * `res/values/strings.xml` with the rest of the app's copy. The preset keys are the reference's own
 * (`terracotta`, `sage`, `amber`, `plum`, `cedar`); the labels are its Spanish names in English —
 * Terracotta, Forest ("Bosque"), Honey ("Miel"), Plum ("Ciruela"), Cedar ("Cedro").
 */
@StringRes
internal fun ShelfPalette.labelRes(): Int = when (this) {
    ShelfPalette.TERRACOTTA -> R.string.shelf_palette_terracotta
    ShelfPalette.SAGE -> R.string.shelf_palette_sage
    ShelfPalette.AMBER -> R.string.shelf_palette_amber
    ShelfPalette.PLUM -> R.string.shelf_palette_plum
    ShelfPalette.CEDAR -> R.string.shelf_palette_cedar
}
