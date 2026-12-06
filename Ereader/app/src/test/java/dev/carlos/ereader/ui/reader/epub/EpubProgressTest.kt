package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JVM tests for the progress-slider arithmetic of the EPUB reader (M4/T4, S4/R15 "progress slider").
 *
 * The slider speaks 0..1 floats, Readium speaks `totalProgression` doubles, and the label speaks
 * whole percentages — three units for one value. Keeping the conversion here (and out of the
 * composable) means the off-by-one and clamp cases are covered without a device: a slider that
 * cannot reach the last page, or that jumps past the end of the book, is exactly the kind of bug a
 * screenshot test would not catch.
 */
class EpubProgressTest {

    @Test
    fun `a progression becomes the slider position`() {
        assertEquals(0f, EpubProgress.sliderValue(0.0)!!, 0f)
        assertEquals(0.5f, EpubProgress.sliderValue(0.5)!!, 0f)
        assertEquals(1f, EpubProgress.sliderValue(1.0)!!, 0f)
    }

    @Test
    fun `an unknown progression has no slider position`() {
        // Null means "Readium could not compute where we are" (a book with no positions service).
        // The screen hides the slider then: a thumb resting at 0% would claim the user is on the
        // first page of a book they are halfway through.
        assertNull(EpubProgress.sliderValue(null))
        assertNull(EpubProgress.sliderValue(Double.NaN))
    }

    @Test
    fun `a progression outside the book clamps to the slider track`() {
        // Progression is layout maths on a re-laid-out document, so it drifts just outside 0..1. A
        // slider value outside its own range is a visible bug (the thumb is drawn off the track).
        assertEquals(1f, EpubProgress.sliderValue(1.4)!!, 0f)
        assertEquals(0f, EpubProgress.sliderValue(-0.3)!!, 0f)
    }

    @Test
    fun `releasing the slider yields a progression inside the book`() {
        assertEquals(0.0, EpubProgress.progression(0f), 0.0)
        assertEquals(0.25, EpubProgress.progression(0.25f), 0.0)
        assertEquals(1.0, EpubProgress.progression(1f), 0.0)
        // Compose can hand back values a hair outside the range during a fling-to-the-edge.
        assertEquals(1.0, EpubProgress.progression(1.2f), 0.0)
        assertEquals(0.0, EpubProgress.progression(-0.2f), 0.0)
        // A drag value is a Float that may be NaN when the gesture is cancelled mid-flight; passing
        // that to `locateProgression` would ask Readium to find a position that cannot exist.
        assertEquals(0.0, EpubProgress.progression(Float.NaN), 0.0)
    }

    @Test
    fun `slider and progression round trip without losing the position`() {
        val target = 0.4321
        assertEquals(target, EpubProgress.progression(EpubProgress.sliderValue(target)!!), 1e-6)
    }

    @Test
    fun `the fallback jump picks the reading-order link closest to the progression`() {
        // Used only when the publication has no locator service: the best available answer is "the
        // resource that starts at or before this point in the book".
        assertEquals(0, EpubProgress.readingOrderIndex(0.0, linkCount = 10))
        assertEquals(0, EpubProgress.readingOrderIndex(0.09, linkCount = 10))
        assertEquals(3, EpubProgress.readingOrderIndex(0.3, linkCount = 10))
        assertEquals(9, EpubProgress.readingOrderIndex(0.95, linkCount = 10))
        // The end of the book must land on the last resource, never one past it.
        assertEquals(9, EpubProgress.readingOrderIndex(1.0, linkCount = 10))
        assertEquals(0, EpubProgress.readingOrderIndex(0.7, linkCount = 1))
    }

    @Test
    fun `there is no fallback link to pick in an empty spine`() {
        assertEquals(-1, EpubProgress.readingOrderIndex(0.5, linkCount = 0))
    }
}
