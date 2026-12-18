package dev.carlos.ereader.ui.shelves

import androidx.compose.ui.graphics.Color
import dev.carlos.ereader.model.ShelfPalette
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bookcase's own colours (M9/T5, S5): the six spine leathers of the reference and the shelf board
 * painted from the active shelf's palette, measured on the JVM like `ShelfPaletteColorsTest`.
 *
 * WHAT is pinned and why:
 *  - **the spine plates are the reference's six** (`design/bookshelves/code.html`: spine-olive #5B6E52,
 *    spine-ochre #C48A3A, spine-rust #A64B38, spine-slate #4B5D6E, spine-plum #6E424D, spine-walnut
 *    #6B4E3D) in the light theme;
 *  - **a spine title stays legible in both app themes** (S2/S5): the ink clears WCAG AA (4.5:1) on its
 *    own leather, which is why the honeyed ochre takes dark ink in the light theme (the reference's own
 *    `darkInk` flag) while every darker/dark-theme plate takes the light ink;
 *  - **the dark theme deepens the leather** so a spine does not glow on the dark plate;
 *  - **the board is the active palette's** and clears the non-text bar (3:1) against the plate it stands
 *    on in both themes, with a darker lip the board is read by — measured for **every** preset (the T4
 *    five and the M9/T7 growth to 15+), in both themes, never just the first few.
 */
class SpinePaletteColorsTest {

    private val referencePlates = mapOf(
        SpineTone.OLIVE to Color(0xFF5B6E52),
        SpineTone.OCHRE to Color(0xFFC48A3A),
        SpineTone.RUST to Color(0xFFA64B38),
        SpineTone.SLATE to Color(0xFF4B5D6E),
        SpineTone.PLUM to Color(0xFF6E424D),
        SpineTone.WALNUT to Color(0xFF6B4E3D),
    )

    @Test
    fun `the six spine plates are the reference's six leathers`() {
        assertEquals(6, SpineTone.entries.size)
        SpineTone.entries.forEach { tone ->
            assertEquals("$tone plate", referencePlates[tone], SpinePaletteColors.of(tone, darkTheme = false).plate)
        }
    }

    @Test
    fun `every spine title clears WCAG AA in both app themes`() {
        val shortfalls = mutableListOf<String>()
        listOf("light" to false, "dark" to true).forEach { (theme, darkTheme) ->
            SpineTone.entries.forEach { tone ->
                val colors = SpinePaletteColors.of(tone, darkTheme)
                val ratio = contrastRatio(colors.ink, colors.plate)
                println("$theme $tone: ink ${colors.ink} on ${colors.plate} = ${ratio.format()}:1")
                if (ratio < 4.5) {
                    shortfalls += "$theme $tone ink on plate: ${ratio.format()}:1 < 4.5"
                }
            }
        }
        assertTrue("WCAG shortfalls on spine titles:\n" + shortfalls.joinToString("\n"), shortfalls.isEmpty())
    }

    @Test
    fun `the dark theme deepens every leather and keeps the band tied to the ink`() {
        SpineTone.entries.forEach { tone ->
            val light = SpinePaletteColors.of(tone, darkTheme = false)
            val dark = SpinePaletteColors.of(tone, darkTheme = true)

            assertTrue(
                "$tone: the dark spine must be darker than the light one, so it does not glow on the plate",
                luminance(dark.plate) < luminance(light.plate),
            )
            assertTrue("$tone: the band must not be the plate itself", light.band != light.plate && dark.band != dark.plate)
        }
    }

    @Test
    fun `the board is the palette's own and clears the non-text bar in both themes`() {
        var checked = 0
        listOf("light" to false, "dark" to true).forEach { (theme, darkTheme) ->
            ShelfPalette.entries.forEach { palette ->
                val colors = ShelfPaletteColors.of(palette, darkTheme)
                val ratio = contrastRatio(colors.board, colors.container)
                checked += 1

                assertTrue(
                    "$theme $palette board on its plate: ${ratio.format()}:1 < 3.0 (UI component)",
                    ratio >= 3.0,
                )
                assertTrue(
                    "$theme $palette: the board lip must read as a darker edge than the board",
                    luminance(colors.boardLip) < luminance(colors.board),
                )
            }
        }
        assertEquals(
            "every preset's board must be measured in BOTH app themes (M9/T7 grew the list to 15+)",
            ShelfPalette.entries.size * 2,
            checked,
        )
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
