package dev.carlos.ereader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the reading-settings model (M4/T5, spec S3/R14 "reading settings: font family/size,
 * line spacing, margins, theme (day / sepia / night), brightness").
 *
 * WHY these rules deserve tests of their own: the model is the only place that knows what a *valid*
 * setting is. DataStore hands back whatever was written last — including values from a future version,
 * a corrupted file, or a hand-edited preference — and every one of them ends up in Readium's CSS or in
 * `Window.attributes.screenBrightness`. A font size of 900 or a brightness of 0 is not a crash, it is a
 * book that opens unusable, which is exactly the class of bug a unit test catches and a device does not.
 */
class ReaderSettingsTest {

    @Test
    fun `the defaults read like a printed page and follow the system brightness`() {
        val settings = ReaderSettings.fromStored()

        assertEquals(16f, settings.fontSizeSp, 0f)
        // Publisher's own fonts: the least surprising choice for a book nobody has configured yet.
        assertEquals(ReaderFontFamily.PUBLISHER, settings.fontFamily)
        assertEquals(1.5f, settings.lineHeight, 0f)
        assertEquals(16f, settings.marginsDp, 0f)
        assertEquals(ReaderTheme.DAY, settings.theme)
        assertEquals(ReaderBrightness.FOLLOW_SYSTEM, settings.brightness, 0f)
        // A printed book is paged: same default as EpubReadingMode.PAGINATED (S1).
        assertFalse(settings.isScroll)
        // S5/R17 "option keep screen on": off unless the reader asked for it, because a fresh install
        // that pins the screen awake drains a battery nobody chose to spend.
        assertFalse(settings.isKeepScreenOn)
    }

    @Test
    fun `keep screen on survives a storage round trip without disturbing the other settings`() {
        // M6/T5 (S5/R17): one global preference read by BOTH readers, so its stored value has to come
        // back exactly as it was written, and an absent key has to read as the same "off" a fresh
        // install has.
        assertFalse(ReaderSettings.fromStored().isKeepScreenOn)
        assertTrue(ReaderSettings.fromStored(isKeepScreenOn = true).isKeepScreenOn)
        assertFalse(ReaderSettings.fromStored(isKeepScreenOn = false).isKeepScreenOn)

        val stored = ReaderSettings.fromStored(isKeepScreenOn = true, fontSizeSp = 20f)
        assertTrue(stored.isKeepScreenOn)
        assertEquals(20f, stored.fontSizeSp, 0f)
        assertEquals(ReaderTheme.DAY, stored.theme)
    }

    @Test
    fun `a stored value for one setting does not reset the others`() {
        // What a partially written DataStore file looks like: the merging rule (absent key -> default)
        // is what keeps an upgrade that adds a setting from wiping the ones already chosen.
        val settings = ReaderSettings.fromStored(fontSizeSp = 22f, theme = "NIGHT")

        assertEquals(22f, settings.fontSizeSp, 0f)
        assertEquals(ReaderTheme.NIGHT, settings.theme)
        assertEquals(ReaderFontFamily.PUBLISHER, settings.fontFamily)
        assertEquals(1.5f, settings.lineHeight, 0f)
        assertEquals(16f, settings.marginsDp, 0f)
        assertEquals(ReaderBrightness.FOLLOW_SYSTEM, settings.brightness, 0f)
        assertFalse(settings.isScroll)
        assertFalse(settings.isKeepScreenOn)
    }

    @Test
    fun `an enum name this build does not know falls back to the default`() {
        // Enum names are persisted as strings; a downgrade (or a renamed case) must not throw while
        // reopening the reader.
        val settings = ReaderSettings.fromStored(theme = "SOLARIZED", fontFamily = "COMIC_SANS")

        assertEquals(ReaderTheme.DAY, settings.theme)
        assertEquals(ReaderFontFamily.PUBLISHER, settings.fontFamily)
    }

    @Test
    fun `out of range numbers are clamped to what the reader can render`() {
        assertEquals(32f, ReaderSettings.fromStored(fontSizeSp = 900f).fontSizeSp, 0f)
        assertEquals(12f, ReaderSettings.fromStored(fontSizeSp = 0.5f).fontSizeSp, 0f)
        assertEquals(2.2f, ReaderSettings.fromStored(lineHeight = 9f).lineHeight, 0f)
        assertEquals(1.0f, ReaderSettings.fromStored(lineHeight = 0.1f).lineHeight, 0f)
        assertEquals(48f, ReaderSettings.fromStored(marginsDp = 400f).marginsDp, 0f)
        assertEquals(0f, ReaderSettings.fromStored(marginsDp = -40f).marginsDp, 0f)
    }

    @Test
    fun `a non-finite stored number falls back to the default`() {
        // `Preferences` can hold any Float; NaN would silently make Readium emit an invalid CSS length
        // and a blank page, which is much harder to diagnose than a default font size.
        assertEquals(16f, ReaderSettings.fromStored(fontSizeSp = Float.NaN).fontSizeSp, 0f)
        assertEquals(1.5f, ReaderSettings.fromStored(lineHeight = Float.POSITIVE_INFINITY).lineHeight, 0f)
    }

    @Test
    fun `brightness keeps the follow-system sentinel and never renders the screen black`() {
        // Follow system is Android's own "no override" value, so it survives a round trip through the
        // store and straight into `Window.attributes.screenBrightness` (see ReaderBrightnessEffect).
        assertEquals(-1f, ReaderBrightness.FOLLOW_SYSTEM, 0f)
        assertTrue(ReaderBrightness.isFollowSystem(ReaderSettings.fromStored().brightness))

        assertEquals(-1f, ReaderSettings.fromStored(brightness = -1f).brightness, 0f)

        // A user-chosen 0% would be an unreadable screen: the floor is the readable minimum.
        assertEquals(
            ReaderBrightness.MIN_OVERRIDE,
            ReaderSettings.fromStored(brightness = 0f).brightness,
            0f,
        )
        assertEquals(0.5f, ReaderSettings.fromStored(brightness = 0.5f).brightness, 0f)
        assertEquals(1f, ReaderSettings.fromStored(brightness = 2f).brightness, 0f)
    }

    @Test
    fun `line spacing and font size move in the steps the sheet exposes`() {
        // The UI edits settings one step at a time; a fractional residue (16.000001) stored here would
        // make the label and the slider disagree after a few taps.
        assertEquals(17f, ReaderSettings.FONT_SIZE.increase(16f), 0f)
        assertEquals(15f, ReaderSettings.FONT_SIZE.decrease(16f), 0f)
        assertEquals(1.6f, ReaderSettings.LINE_HEIGHT.increase(1.5f), 0.0001f)
        assertEquals(24f, ReaderSettings.MARGINS.increase(20f), 0f)
    }

    @Test
    fun `stepping past the ends of a range stops at the end`() {
        assertEquals(32f, ReaderSettings.FONT_SIZE.increase(32f), 0f)
        assertEquals(12f, ReaderSettings.FONT_SIZE.decrease(12f), 0f)
        assertEquals(0f, ReaderSettings.MARGINS.decrease(0f), 0f)
    }

    @Test
    fun `a slider position and a setting value are two views of the same number`() {
        val range = ReaderSettings.FONT_SIZE

        // The sheet's sliders work in 0..1 so one composable can serve every range.
        assertEquals(0f, range.fraction(range.min), 0f)
        assertEquals(1f, range.fraction(range.max), 0f)
        assertEquals(0.5f, range.fraction(22f), 0f)
        assertEquals(22f, range.valueAt(0.5f), 0f)

        // A slider can hand back a hair outside its track; both directions clamp instead of wrapping.
        assertEquals(range.min, range.valueAt(-0.5f), 0f)
        assertEquals(range.max, range.valueAt(1.5f), 0f)
        assertEquals(1f, range.fraction(range.max * 10f), 0f)

        // And every value it produces is one the reader can store: snapped onto a step.
        assertEquals(17f, range.valueAt(0.26f), 0f)
    }

    @Test
    fun `a value handed to the range is snapped onto its step`() {
        val range = ReaderSettings.FONT_SIZE

        assertEquals(16f, range.snap(16.4f), 0f)
        assertEquals(17f, range.snap(16.6f), 0f)
        // Already-rendered values survive a round trip through the store unchanged.
        assertEquals(16f, range.snap(range.snap(16.4f)), 0f)
    }
}
