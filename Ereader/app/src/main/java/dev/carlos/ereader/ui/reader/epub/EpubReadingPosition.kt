package dev.carlos.ereader.ui.reader.epub

import kotlin.math.roundToInt

/**
 * The reading-position rules of the EPUB reader that do not need Readium (M4/T3, S2/R13).
 *
 * WHY a separate object with no Readium types: a Readium `Locator` cannot be built in a JVM unit
 * test — its `href` is an abstraction over `android.net.Uri` and it serializes through `org.json`,
 * both of which are stubs there. The arithmetic below is exactly the part this app owns (a
 * progression becomes the percentage the library card shows), so it stays plain Kotlin and is
 * covered by [EpubReadingPositionTest]. The conversion to/from Readium's types is the two-line
 * [EpubLocatorJson] delegation, verified on a device (T7).
 */
internal object EpubReadingPosition {

    /**
     * The 0..100 progress a locator means, or [fallback] when the locator carries no total
     * progression.
     *
     * Why `totalProgression` and not `progression`: `progression` is the position *inside the current
     * resource* (one chapter), so a book on chapter 9 of 10 would show a single-digit percentage.
     * `totalProgression` is the position in the whole publication, which is what the library renders.
     *
     * Why [fallback] instead of 0: Readium only provides `totalProgression` when it could compute the
     * position list. A book without one (no positions service) must keep the progress the library
     * already shows rather than claim the user went back to the start.
     */
    fun progressPercent(totalProgression: Double?, fallback: Int): Int {
        val stored = fallback.coerceIn(0, 100)
        val progression = totalProgression ?: return stored

        // `roundToInt()` throws on NaN, and a progression is layout maths that can produce one (a
        // document whose length could not be measured). Taking the reader down on exit is worse than
        // keeping the previous percentage.
        if (progression.isNaN()) return stored

        // Rounded, not truncated: truncating 0.999 would show a book read to its last line as 99%
        // done. Clamped because the progression is computed from measured layout and can drift just
        // outside 0..1; a progress bar outside its own track is a visible bug.
        return (progression * 100).roundToInt().coerceIn(0, 100)
    }
}
