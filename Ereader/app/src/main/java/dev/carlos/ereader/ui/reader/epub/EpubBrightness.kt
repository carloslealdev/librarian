package dev.carlos.ereader.ui.reader.epub

import dev.carlos.ereader.data.ReaderBrightness
import dev.carlos.ereader.data.ReaderSettingRange

/**
 * The brightness slider's arithmetic (M4/T5, spec S3/R14 "brightness").
 *
 * Three numbers describe one setting and each conversion between them has a failure mode worth pinning
 * down:
 *  - the stored value, where [ReaderBrightness.FOLLOW_SYSTEM] means "whatever the system says";
 *  - the slider position, a 0..1 fraction whose leftmost position *is* that follow-system choice (the
 *    user must be able to get back to the system setting without finding a second control);
 *  - the window override handed to `Window.attributes.screenBrightness`, which must never be 0 (a black
 *    screen cannot be read and looks like a broken app).
 *
 * WHY the track is discrete: one position is spent on "follow system", so the remaining positions must
 * land on *whole* brightness steps or the two directions stop agreeing — a slider built from a
 * continuous interval loses exactly one value (whichever end the reserved position took) on the way back.
 * Ten positions above the sentinel give exactly 10 %..100 % in 10 % steps, which is also the granularity
 * a user can perceive; both conversions below are therefore exact round trips.
 *
 * WHY this is a plain object with no Android types: the mapping is what can silently invert or wrap, and
 * it is testable on the JVM ([EpubBrightnessTest]). The one Android call — assigning the value to the
 * window — stays in [dev.carlos.ereader.ui.reader.ReaderBrightnessEffect], where a device can observe it.
 */
internal object EpubBrightness {

    /** The follow-system sentinel, re-exported so callers do not reach into the data layer for it. */
    const val FOLLOW_SYSTEM: Float = ReaderBrightness.FOLLOW_SYSTEM

    /**
     * How many brightness positions the track has above the follow-system one.
     *
     * The fraction of a position is `1 / OVERRIDE_POSITIONS`; the sheet's slider uses the same number of
     * steps so the thumb visibly snaps onto these positions.
     */
    const val OVERRIDE_POSITIONS: Int = 10

    /** The slider's own 0..1 track, snapped to the [OVERRIDE_POSITIONS] positions (used by the sheet). */
    val SLIDER_RANGE: ReaderSettingRange =
        ReaderSettingRange(min = 0f, max = 1f, step = 1f / OVERRIDE_POSITIONS)

    /**
     * Slider position showing [brightness]: 0 for follow-system, otherwise one of the override positions.
     *
     * A brightness that is not exactly on a position (a value written by an older build, or the 0.1 floor
     * of [ReaderBrightness.sanitize]) snaps to the nearest one, so the thumb never sits between two
     * positions it can actually produce.
     */
    fun sliderFraction(brightness: Float): Float {
        if (ReaderBrightness.isFollowSystem(brightness)) return 0f
        val index = Math.round(overrideIndex(brightness))
        return index.toFloat() / OVERRIDE_POSITIONS
    }

    /**
     * The setting value at slider position [fraction]; 0 (and anything below) means follow-system.
     *
     * The position is rounded to the nearest override position first, which is what makes this the exact
     * inverse of [sliderFraction] for every value the slider can produce.
     */
    fun brightnessAt(fraction: Float): Float {
        if (fraction.isNaN() || fraction <= 0f) return FOLLOW_SYSTEM
        val index = Math.round(fraction.coerceIn(0f, 1f) * OVERRIDE_POSITIONS)
            .coerceIn(1, OVERRIDE_POSITIONS)
        val steps = (index - 1).toFloat() / (OVERRIDE_POSITIONS - 1)
        return ReaderBrightness.MIN_OVERRIDE +
            steps * (1f - ReaderBrightness.MIN_OVERRIDE)
    }

    /**
     * The value to write into `Window.attributes.screenBrightness`.
     *
     * The sentinel passes through unchanged because it *is* Android's `BRIGHTNESS_OVERRIDE_NONE`: this is
     * the whole reason the stored sentinel is -1. Anything else is floored at the readable minimum so a
     * stale 0 from an older build cannot black the screen out.
     */
    fun windowValue(brightness: Float): Float =
        if (ReaderBrightness.isFollowSystem(brightness)) {
            FOLLOW_SYSTEM
        } else {
            ReaderBrightness.sanitize(brightness)
        }

    /** The override position (1..[OVERRIDE_POSITIONS]) a brightness sits on, as an unrounded number. */
    private fun overrideIndex(brightness: Float): Float {
        val sanitized = ReaderBrightness.sanitize(brightness)
        val span = 1f - ReaderBrightness.MIN_OVERRIDE
        val steps = (sanitized - ReaderBrightness.MIN_OVERRIDE) / span * (OVERRIDE_POSITIONS - 1)
        return steps + 1f
    }
}
