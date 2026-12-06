package dev.carlos.ereader.ui.reader.epub

import kotlin.math.floor

/**
 * The progress-slider arithmetic of the EPUB reader (M4/T4, S4/R15 "progress slider").
 *
 * Three units describe one value and each conversion has a failure mode worth pinning down:
 *  - Readium reports `totalProgression` as a nullable `Double` in 0..1, or not at all when it could
 *    not compute the position list;
 *  - a Compose `Slider` works in `Float` and can hand back values a hair outside its range;
 *  - the user reads whole percentages.
 *
 * WHY this is an object with no Compose and no Readium types: it is the part the app can get wrong
 * on its own (clamping, NaN, the last step), so it is unit tested on the JVM
 * ([EpubProgressTest]) instead of being inspected on a device.
 */
internal object EpubProgress {

    /**
     * The slider position for [progression], or null when the position is unknown.
     *
     * Null is the answer for a missing or NaN progression, and the screen hides the slider: a thumb
     * parked at 0% would tell a user halfway through a book that they are on the first page. Clamped
     * because `totalProgression` is measured layout and drifts just outside 0..1 when the text is
     * re-laid out; a thumb outside its own track is a visible bug.
     */
    fun sliderValue(progression: Double?): Float? {
        if (progression == null || progression.isNaN()) return null
        return progression.coerceIn(0.0, 1.0).toFloat()
    }

    /**
     * The progression the user asked for by releasing the slider at [sliderValue].
     *
     * NaN maps to the start of the book: Compose reports NaN for a cancelled drag, and handing that
     * to Readium would ask it to locate a position that cannot exist.
     */
    fun progression(sliderValue: Float): Double {
        if (sliderValue.isNaN()) return 0.0
        return sliderValue.toDouble().coerceIn(0.0, 1.0)
    }

    /**
     * Which spine resource to jump to when the publication cannot resolve a progression itself.
     *
     * WHY the "closest link below" rule: resources have very different lengths, so mapping the 0..1
     * progression onto the reading order by index is an approximation. It is only used as a fallback
     * (no `LocatorService`, see `EpubReaderHost`); landing at the start of the resource that contains
     * the point is the closest the app can get without the positions list, and it always lands
     * inside the book. Returns -1 for an empty spine — there is nowhere to go.
     */
    fun readingOrderIndex(progression: Double, linkCount: Int): Int {
        if (linkCount <= 0) return -1
        val clamped = if (progression.isNaN()) 0.0 else progression.coerceIn(0.0, 1.0)
        // floor, so 0.0 is link 0 and 1.0 is clamped onto the last link instead of one past it.
        return floor(clamped * linkCount).toInt().coerceIn(0, linkCount - 1)
    }
}
