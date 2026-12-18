package dev.carlos.ereader.ui.shelves

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import dev.carlos.ereader.R
import dev.carlos.ereader.model.ShelfPalette

/**
 * The colours one preset palette paints for one resolved app theme (M9/T4, S2).
 *
 * [container] is the shelf board / alcove plate the section paints behind a shelf's books, [onContainer]
 * the ink drawn on it, and [accent] the palette's identity colour (the switcher dot and the swatch).
 */
data class ShelfColors(
    val container: Color,
    val onContainer: Color,
    val accent: Color,
)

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
        )

        ShelfPalette.SAGE -> ShelfColors(
            container = Color(0xFFE3ECE5),
            onContainer = InkLight,
            accent = Color(0xFF4A6B53),
        )

        ShelfPalette.AMBER -> ShelfColors(
            container = Color(0xFFF7EBD9),
            onContainer = InkLight,
            accent = Color(0xFFA86924),
        )

        ShelfPalette.PLUM -> ShelfColors(
            container = Color(0xFFF2E2E5),
            onContainer = InkLight,
            accent = Color(0xFF7A3E48),
        )

        ShelfPalette.CEDAR -> ShelfColors(
            container = Color(0xFFF2E6DD),
            onContainer = InkLight,
            accent = Color(0xFF8A4F2B),
        )
    }

    private fun ShelfPalette.darkColors(): ShelfColors = when (this) {
        ShelfPalette.TERRACOTTA -> ShelfColors(
            container = Color(0xFF35211C),
            onContainer = InkDark,
            accent = Color(0xFFE79379),
        )

        ShelfPalette.SAGE -> ShelfColors(
            container = Color(0xFF1E2A22),
            onContainer = InkDark,
            accent = Color(0xFF8FB89A),
        )

        ShelfPalette.AMBER -> ShelfColors(
            container = Color(0xFF302415),
            onContainer = InkDark,
            accent = Color(0xFFE0A85C),
        )

        ShelfPalette.PLUM -> ShelfColors(
            container = Color(0xFF2E1D21),
            onContainer = InkDark,
            accent = Color(0xFFD48D9A),
        )

        ShelfPalette.CEDAR -> ShelfColors(
            container = Color(0xFF2E211A),
            onContainer = InkDark,
            accent = Color(0xFFD79A6E),
        )
    }

    /** The reference's `light-on-surface`: the dark ink every light plate is read with. */
    private val InkLight = Color(0xFF1C1C19)

    /** The reference's `dark-on-surface`: the light ink every dark plate is read with. */
    private val InkDark = Color(0xFFE6E2DD)
}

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
