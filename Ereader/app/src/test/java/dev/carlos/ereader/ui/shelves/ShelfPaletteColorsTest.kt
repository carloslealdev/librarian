package dev.carlos.ereader.ui.shelves

import androidx.compose.ui.graphics.Color
import dev.carlos.ereader.model.ShelfPalette
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The preset palettes' UI mapping (M9/T4, S2/S2 addendum), measured on the JVM (house pattern:
 * `ThemeContrastTest`).
 *
 * WHAT is pinned and why:
 *  - **the reference's five palettes stay first and unchanged**: the accent colours are the user's Stitch
 *    reference (`design/bookshelves/code.html`, `shelf-terracotta` #B4533C, `shelf-sage` #4A6B53,
 *    `shelf-amber` #A86924, `shelf-plum` #7A3E48, `shelf-cedar` #8A4F2B) and the light container is its
 *    soft plate; M9/T7 grew the list to at least 15 (S2 addendum) without touching those five;
 *  - **at least fifteen uniquely keyed presets, none reusing a retired key**: a duplicated key would
 *    store shelves as the wrong palette, and reusing a retired T1 key would break its fallback pin;
 *  - **legibility in both app themes** (S2): each palette's label/ink colour clears WCAG AA (4.5:1)
 *    on its own container in light AND dark, and its accent clears the non-text bar (3:1) on the
 *    container it is painted on — otherwise the shelf heading or the swatch vanishes in one theme;
 *  - **every preset has its own label**: the picker and the switcher name the palette, and two
 *    presets sharing a name would make the picker ambiguous.
 */
class ShelfPaletteColorsTest {

    private val referenceLightAccents = mapOf(
        ShelfPalette.TERRACOTTA to Color(0xFFB4533C),
        ShelfPalette.SAGE to Color(0xFF4A6B53),
        ShelfPalette.AMBER to Color(0xFFA86924),
        ShelfPalette.PLUM to Color(0xFF7A3E48),
        ShelfPalette.CEDAR to Color(0xFF8A4F2B),
    )

    private val referenceLightContainers = mapOf(
        ShelfPalette.TERRACOTTA to Color(0xFFF5E4DF),
        ShelfPalette.SAGE to Color(0xFFE3ECE5),
        ShelfPalette.AMBER to Color(0xFFF7EBD9),
        ShelfPalette.PLUM to Color(0xFFF2E2E5),
        ShelfPalette.CEDAR to Color(0xFFF2E6DD),
    )

    @Test
    fun `the first five presets are still the reference's five in the reference's order`() {
        // M9/T7 grew the list to 15+: the user's five presets stay first and unchanged, so no existing
        // shelf loses its key or repaints.
        assertEquals(
            listOf("terracotta", "sage", "amber", "plum", "cedar"),
            ShelfPalette.entries.take(5).map { it.key },
        )
    }

    @Test
    fun `the preset list offers at least fifteen uniquely keyed fresh palettes`() {
        val keys = ShelfPalette.entries.map { it.key }

        assertTrue("S2 addendum asks for at least 15 presets, found ${keys.size}", keys.size >= 15)
        assertEquals("two presets must never share a stored key", keys.size, keys.toSet().size)
        listOf("oak", "walnut", "slate", "rose").forEach { retired ->
            assertTrue("the retired T1 key '$retired' must not be a live preset", retired !in keys)
        }
    }

    @Test
    fun `the light theme paints the reference accents and soft plates`() {
        ShelfPalette.entries.take(5).forEach { palette ->
            val colors = ShelfPaletteColors.of(palette, darkTheme = false)
            assertEquals("$palette accent", referenceLightAccents[palette], colors.accent)
            assertEquals("$palette container", referenceLightContainers[palette], colors.container)
        }
    }

    @Test
    fun `the dark theme deepens the plate and lightens the ink`() {
        ShelfPalette.entries.forEach { palette ->
            val light = ShelfPaletteColors.of(palette, darkTheme = false)
            val dark = ShelfPaletteColors.of(palette, darkTheme = true)

            assertTrue(
                "$palette: the dark plate must be darker than the light one",
                luminance(dark.container) < 0.1 && luminance(light.container) > 0.6,
            )
            assertTrue(
                "$palette: the dark ink must be lighter than the plate it is drawn on",
                luminance(dark.onContainer) > luminance(dark.container),
            )
            assertTrue(
                "$palette: the light ink must be darker than the plate it is drawn on",
                luminance(light.onContainer) < luminance(light.container),
            )
        }
    }

    @Test
    fun `every preset stays legible in both app themes`() {
        val shortfalls = mutableListOf<String>()
        var checked = 0
        listOf("light" to false, "dark" to true).forEach { (theme, darkTheme) ->
            ShelfPalette.entries.forEach { palette ->
                val colors = ShelfPaletteColors.of(palette, darkTheme)
                val text = contrastRatio(colors.onContainer, colors.container)
                val accent = contrastRatio(colors.accent, colors.container)
                checked += 1

                println("$theme $palette: text ${text.format()}:1, accent ${accent.format()}:1")
                if (text < 4.5) {
                    shortfalls += "$theme $palette ink on container: ${text.format()}:1 < 4.5 (TEXT)"
                }
                if (accent < 3.0) {
                    shortfalls += "$theme $palette accent on container: ${accent.format()}:1 < 3.0 (UI)"
                }
            }
        }

        assertEquals(
            "every preset must be measured in BOTH app themes, not just the first few",
            ShelfPalette.entries.size * 2,
            checked,
        )
        assertTrue("WCAG contrast shortfalls:\n" + shortfalls.joinToString("\n"), shortfalls.isEmpty())
    }

    @Test
    fun `every preset has its own label`() {
        val labels = ShelfPalette.entries.map { it.labelRes() }

        assertEquals("each preset must resolve a label", ShelfPalette.entries.size, labels.size)
        assertEquals("two presets must never share a label resource", labels.size, labels.toSet().size)
        assertTrue("all labels must be real resources", labels.none { it == 0 })
    }

    // ---------------------------------------------------------------- the WCAG machinery

    private fun Double.format(): String = String.format(Locale.ROOT, "%.2f", this)

    private fun contrastRatio(first: Color, second: Color): Double {
        val lighter = maxOf(luminance(first), luminance(second))
        val darker = minOf(luminance(first), luminance(second))
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun luminance(color: Color): Double =
        0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)

    private fun channel(value: Float): Double {
        val v = value.toDouble()
        return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }
}
