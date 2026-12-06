package dev.carlos.ereader.ui.reader.epub

import dev.carlos.ereader.data.ReaderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the app-settings → Readium-preferences mapping (M4/T5, spec S3/R14).
 *
 * WHY this file exists at all: the first implementation fed Readium the *user-facing* numbers, and the
 * book opened as one giant letter per page. Readium's 3.4.0 preferences are not all the same kind of
 * number — `fontSize` is a multiplier over the publisher's size (it reaches the WebView as
 * `--USER__fontSize: 1600%`), `minMargins` is a factor over Readium's own 30 dp gutter — so a mapping
 * that "looks like a plausible CSS value" is silently wrong by orders of magnitude. These tests pin the
 * semantics of every field the app fills, and they fail loudly if anyone goes back to passing raw px/sp.
 *
 * WHY the assertions are on [ReflowableStyleValues] and not on `ReflowableWebPreferences` itself: the
 * Readium data class cannot be constructed on the JVM. Its static initializer builds the three theme
 * companions, which call `android.graphics.Color.parseColor` — a stub under the mockable android.jar.
 * So [toReflowableStyleValues] is the deepest testable point, and `toReadiumPreferences` is a one-line
 * copy of these values into the engine type (verified by reading, not by running).
 */
class EpubReadiumPreferencesTest {

    @Test
    fun `the default font size is the neutral multiplier and not a pixel value`() {
        val style = ReaderSettings().toReflowableStyleValues()

        // The regression this whole file is about: the broken build produced 16.0 here, which Readium
        // turned into `font-size: 1600%` / `zoom: 16`.
        assertEquals(1.0, style.fontSize, 1e-9)
        assertTrue(
            "a multiplier, not a size: got ${style.fontSize}",
            style.fontSize in 0.5..3.0,
        )
    }

    @Test
    fun `a font size in sp becomes a multiplier over the reference size`() {
        // 16 sp is "the size the book's designer chose" (Readium's 100%); the rest scale around it.
        assertEquals(0.75, ReaderSettings(fontSizeSp = 12f).toReflowableStyleValues().fontSize, 1e-9)
        assertEquals(1.0, ReaderSettings(fontSizeSp = 16f).toReflowableStyleValues().fontSize, 1e-9)
        assertEquals(1.25, ReaderSettings(fontSizeSp = 20f).toReflowableStyleValues().fontSize, 1e-9)
        assertEquals(2.0, ReaderSettings(fontSizeSp = 32f).toReflowableStyleValues().fontSize, 1e-9)
    }

    @Test
    fun `every font size the sheet can produce stays inside a sane multiplier range`() {
        // The sheet's track is the model's range, so this covers every value a user can reach — the
        // failure mode to prevent is "the slider's ends are reasonable sp numbers but absurd zooms".
        val range = ReaderSettings.FONT_SIZE
        var size = range.min
        while (size <= range.max) {
            val multiplier = ReaderSettings(fontSizeSp = size).toReflowableStyleValues().fontSize
            assertTrue(
                "font size $size sp mapped to multiplier $multiplier",
                multiplier in 0.5..3.0,
            )
            size += range.step
        }
    }

    @Test
    fun `line height is already the unitless multiplier Readium takes`() {
        // Readium resolves this into `line-height: <number>` (CSS allows a unitless line-height as a
        // multiple of the font size), so 1.5 must arrive as 1.5 — no conversion, no unit.
        //
        // The tolerance is float-sized on purpose: the model stores a Float, so 2.2f arrives as
        // 2.20000004768… — the *absence of a conversion* is what these assertions prove, not bit equality.
        assertEquals(1.5, ReaderSettings().toReflowableStyleValues().lineHeight, 1e-6)
        assertEquals(1.0, ReaderSettings(lineHeight = 1f).toReflowableStyleValues().lineHeight, 1e-6)
        assertEquals(2.2, ReaderSettings(lineHeight = 2.2f).toReflowableStyleValues().lineHeight, 1e-6)
    }

    @Test
    fun `margins in dp become a factor over Readium's base gutter`() {
        // Readium multiplies `minMargins` by its own 30 dp base gutter (LayoutConstants.baseMinMargins),
        // so the factor that reproduces "N dp of gutter" is N / 30. Passing 16 here — as the broken
        // build did — asks for 480 dp of margin per side, which on a 411 dp phone makes the column
        // width negative.
        fun marginsDpFor(marginsDp: Float): Double =
            ReaderSettings(marginsDp = marginsDp).toReflowableStyleValues().minMargins * 30.0

        assertEquals(1.0, ReaderSettings(marginsDp = 30f).toReflowableStyleValues().minMargins, 1e-6)
        assertEquals(0.0, ReaderSettings(marginsDp = 0f).toReflowableStyleValues().minMargins, 1e-6)

        // The round trip is what the user was promised by the sheet's "dp" label. The tolerance is
        // float-sized: the factor is computed from a Float dp value, so it comes back within a
        // ten-thousandth of a dp — far below one physical pixel, and far from the old 16x error.
        for (dp in listOf(0f, 4f, 16f, 32f, 48f)) {
            assertEquals(dp.toDouble(), marginsDpFor(dp), 1e-4)
        }
    }

    @Test
    fun `the default margins never squeeze the column to nothing`() {
        // A page gutter wider than half the screen leaves no room for text. With the mapping above the
        // widest slider position (48 dp) is 96 dp of total gutter on a 411 dp Pixel 7 — a quarter of the
        // width, which still leaves a readable column.
        val widest = ReaderSettings(marginsDp = ReaderSettings.MARGINS.max)
            .toReflowableStyleValues()
            .minMargins * 30.0
        assertTrue("total gutter ${widest * 2} dp on a 411 dp screen", widest * 2 < 411.0 / 2)
    }

    @Test
    fun `the default mode asks for pagination and not for scrolling`() {
        // S1: paginated is the default. Readium resolves `scroll = false` into `readium-paged-on`, so a
        // wrong default here would disable page turns instead of merely changing the layout.
        assertFalse(ReaderSettings().toReflowableStyleValues().scroll)
        assertFalse(ReaderSettings(isScroll = false).toReflowableStyleValues().scroll)
        assertTrue(ReaderSettings(isScroll = true).toReflowableStyleValues().scroll)
    }

    @Test
    fun `a stored font size keeps the meaning the sheet gave it`() {
        // Values written by the broken build must not be re-mapped: the sheet always printed sp, so 16
        // stored means "16 sp" and now maps to the neutral multiplier. No DataStore migration, and a
        // user who dragged the slider to the minimum keeps the size they chose.
        assertEquals(
            1.0,
            ReaderSettings.fromStored(fontSizeSp = 16f).toReflowableStyleValues().fontSize,
            1e-9,
        )
        assertEquals(
            0.75,
            ReaderSettings.fromStored(fontSizeSp = 12f).toReflowableStyleValues().fontSize,
            1e-9,
        )
        // PRESERVE: the model still clamps before the mapping, so a corrupt stored 900 sp cannot reach
        // Readium as a 56x zoom.
        assertEquals(
            2.0,
            ReaderSettings.fromStored(fontSizeSp = 900f).toReflowableStyleValues().fontSize,
            1e-9,
        )
    }
}
