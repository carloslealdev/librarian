package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the reading-position rules of the EPUB reader (M4/T3, S2/R13 "reopen = resume
 * exactly" plus the progress the library card shows).
 *
 * Why these cases and not the Readium objects: a Readium `Locator` is *not* Android-free at test
 * time — its `href` is an abstraction over `android.net.Uri`, and it serializes through `org.json`,
 * which is a stubbed framework class in a JVM unit test. So the decision this file covers is the
 * part the app can get wrong on its own: what percentage a progression means, and when a stored
 * position is worth resuming at all. Converting to/from Readium's types is a two-line delegation
 * (`EpubLocatorJson`) verified on a device in T7.
 */
class EpubReadingPositionTest {

    @Test
    fun `progress comes from the locator's total progression`() {
        assertEquals(42, EpubReadingPosition.progressPercent(totalProgression = 0.42, fallback = 0))
        assertEquals(0, EpubReadingPosition.progressPercent(totalProgression = 0.0, fallback = 37))
        assertEquals(100, EpubReadingPosition.progressPercent(totalProgression = 1.0, fallback = 0))
    }

    @Test
    fun `a locator without total progression keeps the stored progress`() {
        // Readium omits `totalProgression` when it could not compute the position list (a book with
        // no positions service). The column must then keep what the library already shows instead
        // of resetting the user's progress bar to zero because of a rendering detail.
        assertEquals(37, EpubReadingPosition.progressPercent(totalProgression = null, fallback = 37))
    }

    @Test
    fun `a progression outside the book reads as the nearest end`() {
        // Progression is layout maths, so it can drift outside 0..1 on a re-laid-out document. The
        // column feeds a progress bar, and a bar outside its own track is a visible bug.
        assertEquals(100, EpubReadingPosition.progressPercent(totalProgression = 1.5, fallback = 0))
        assertEquals(0, EpubReadingPosition.progressPercent(totalProgression = -0.2, fallback = 100))
    }

    @Test
    fun `a progression is rounded to the nearest percent, not truncated`() {
        // 0.999 truncated is 99: a book read to the last line would look one percent unread.
        assertEquals(100, EpubReadingPosition.progressPercent(totalProgression = 0.999, fallback = 0))
        assertEquals(43, EpubReadingPosition.progressPercent(totalProgression = 0.425, fallback = 0))
        assertEquals(42, EpubReadingPosition.progressPercent(totalProgression = 0.4249, fallback = 0))
    }

    @Test
    fun `a not-a-number progression falls back instead of crashing`() {
        // `Double.roundToInt()` throws on NaN. A locator built from a division by zero (a document
        // whose length could not be measured) must not take the reader down on exit.
        assertEquals(12, EpubReadingPosition.progressPercent(totalProgression = Double.NaN, fallback = 12))
    }

    @Test
    fun `the fallback is clamped as well`() {
        assertEquals(100, EpubReadingPosition.progressPercent(totalProgression = null, fallback = 130))
        assertEquals(0, EpubReadingPosition.progressPercent(totalProgression = null, fallback = -1))
    }
}
