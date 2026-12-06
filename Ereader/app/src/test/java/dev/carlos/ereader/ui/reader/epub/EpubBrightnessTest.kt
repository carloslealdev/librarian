package dev.carlos.ereader.ui.reader.epub

import dev.carlos.ereader.data.ReaderBrightness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the brightness slider (M4/T5, spec S3/R14 "brightness").
 *
 * WHY this arithmetic is tested and the window assignment is not: `Window.attributes.screenBrightness`
 * is an Android API a plain JVM test cannot exercise (the stub throws), but the *mapping* between the
 * three numbers involved is pure and easy to get wrong:
 *  - the stored setting, where a negative value means "follow the system";
 *  - the slider position, a 0..1 fraction where 0 is that follow-the-system position;
 *  - the window override, which must never be 0 (a black, unreadable screen).
 *
 * A single inverted comparison here is invisible in code review and obvious on a phone at night.
 */
class EpubBrightnessTest {

    @Test
    fun `follow system is the slider's zero position`() {
        // The leftmost position is the "follow system" choice, not a brightness of 0: the user must be
        // able to get back to the system setting without hunting for a toggle.
        assertEquals(0f, EpubBrightness.sliderFraction(ReaderBrightness.FOLLOW_SYSTEM), 0f)
        assertEquals(
            ReaderBrightness.FOLLOW_SYSTEM,
            EpubBrightness.brightnessAt(0f),
            0f,
        )
        assertTrue(ReaderBrightness.isFollowSystem(EpubBrightness.brightnessAt(0f)))
    }

    @Test
    fun `the right end of the slider is full brightness`() {
        assertEquals(1f, EpubBrightness.brightnessAt(1f), 0f)
        assertEquals(1f, EpubBrightness.sliderFraction(1f), 0f)
    }

    @Test
    fun `a chosen brightness survives a round trip through the slider`() {
        // The sheet renders the slider from the stored value and stores what the finger released: if
        // those two conversions disagree, the thumb drifts away from the user's choice on every
        // recomposition. Every position on the track is therefore its own exact round trip.
        listOf(0.1f, 0.2f, 0.5f, 0.8f, 1f).forEach { brightness ->
            assertEquals(
                brightness,
                EpubBrightness.brightnessAt(EpubBrightness.sliderFraction(brightness)),
                0.0001f,
            )
        }
    }

    @Test
    fun `a brightness between two positions snaps to the nearest position`() {
        // Only positions the slider can actually produce are stored, otherwise the thumb would sit
        // between two of its own stops after every write.
        assertEquals(0.6f, EpubBrightness.brightnessAt(EpubBrightness.sliderFraction(0.55f)), 0.0001f)
        assertEquals(0.4f, EpubBrightness.brightnessAt(EpubBrightness.sliderFraction(0.44f)), 0.0001f)
        // An exact tie rounds up (Math.round), which is stated here so a refactor cannot change the
        // rounding direction without a test noticing.
        assertEquals(0.5f, EpubBrightness.brightnessAt(EpubBrightness.sliderFraction(0.45f)), 0.0001f)
    }

    @Test
    fun `the slider track has one follow-system position and ten brightness positions`() {
        assertEquals(0f, EpubBrightness.sliderFraction(Float.NaN), 0f)
        assertEquals(0.1f, EpubBrightness.sliderFraction(ReaderBrightness.MIN_OVERRIDE), 0.0001f)
        assertEquals(1f, EpubBrightness.sliderFraction(1f), 0f)
        // The sheet asks Compose for that many intermediate steps, so a drag cannot land between them.
        assertEquals(10, EpubBrightness.SLIDER_RANGE.stepCount)
    }

    @Test
    fun `the window override keeps the follow-system sentinel and floors at the readable minimum`() {
        // Passing -1f through is what makes "follow system" work at all: it is Android's
        // BRIGHTNESS_OVERRIDE_NONE, the value that hands the screen back to the system setting.
        assertEquals(-1f, EpubBrightness.windowValue(ReaderBrightness.FOLLOW_SYSTEM), 0f)
        assertEquals(-1f, EpubBrightness.windowValue(Float.NaN), 0f)

        assertEquals(0.5f, EpubBrightness.windowValue(0.5f), 0f)
        assertEquals(ReaderBrightness.MIN_OVERRIDE, EpubBrightness.windowValue(0.01f), 0f)
        assertEquals(1f, EpubBrightness.windowValue(4f), 0f)
    }

    @Test
    fun `slider positions outside the track are clamped instead of wrapping`() {
        // Compose can report a fraction a hair outside 0..1 during a fling; a wrapped value would
        // flip the screen from darkest to brightest at the end of a drag.
        assertEquals(ReaderBrightness.FOLLOW_SYSTEM, EpubBrightness.brightnessAt(-0.2f), 0f)
        assertEquals(1f, EpubBrightness.brightnessAt(1.2f), 0f)

        // A thumb halfway along the track is 50% brightness: the reserved follow-system position does
        // not shift the scale, it just sits before the first brightness.
        assertEquals(0.5f, EpubBrightness.sliderFraction(0.5f), 0.0001f)
    }
}
