package dev.carlos.ereader.ui.reader.spoiler

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the anti-spoiler height *policy* (M5/T3, PRD R23 "height persisted per book").
 *
 * The bug this file pins: the policy used to be split between the composable's state and its
 * writer, and the "already saved" value was seeded from the RAW stored row. A book that had never
 * been adjusted stores `null` while its mask opens at the product default (0.25), so the first
 * debounced write pinned "never adjusted" to 0.25 forever — the exact opposite of the intent that
 * merely opening a book writes nothing.
 *
 * The holder therefore seeds `saved` from the RESOLVED initial value, which makes every open
 * (nothing stored, in-range value, out-of-range value) report "unchanged" until an actual drag
 * moves the mask away from what is on disk.
 */
class SpoilerHeightPolicyTest {

    @Test
    fun `opening a book that was never adjusted needs no write`() {
        val store = SpoilerHeightStore(stored = null)

        assertEquals(AntiSpoilerConfig.Default.heightFraction, store.height, DELTA)
        // Nothing on disk changed: the default mask is what the book opened with.
        assertFalse(store.changedSinceSave())
    }

    @Test
    fun `opening a book with a stored height restores it and needs no write`() {
        val store = SpoilerHeightStore(stored = 0.4f)

        assertEquals(0.4f, store.height, DELTA)
        assertFalse(store.changedSinceSave())
    }

    @Test
    fun `the first drag away from the stored height is a change`() {
        val store = SpoilerHeightStore(stored = 0.4f)

        // Dragging up 100 px over a 1000 px viewport raises the mask by a tenth.
        store.drag(dragDeltaYPx = -100f, viewportHeightPx = 1000)

        assertEquals(0.5f, store.height, DELTA)
        assertTrue(store.changedSinceSave())
    }

    @Test
    fun `marking the height saved clears the pending change`() {
        val store = SpoilerHeightStore(stored = 0.4f)

        store.drag(dragDeltaYPx = -100f, viewportHeightPx = 1000)
        store.markSaved()

        assertEquals(0.5f, store.height, DELTA)
        assertFalse(store.changedSinceSave())
    }

    @Test
    fun `dragging back to the saved height is not a change`() {
        val store = SpoilerHeightStore(stored = 0.4f)

        store.drag(dragDeltaYPx = -100f, viewportHeightPx = 1000)
        store.markSaved()
        store.drag(dragDeltaYPx = -100f, viewportHeightPx = 1000)
        assertTrue(store.changedSinceSave())

        // Back to exactly what is on disk: no second write for a mask that already matches it.
        store.drag(dragDeltaYPx = 100f, viewportHeightPx = 1000)
        assertEquals(0.5f, store.height, DELTA)
        assertFalse(store.changedSinceSave())
    }

    @Test
    fun `an out-of-range stored height seeds the clamped mask without a pending write`() {
        val store = SpoilerHeightStore(stored = 1.7f)

        // Same clamp as [AntiSpoilerGeometry.initialHeightFraction]: a row from an older build or a
        // hand-edited value can never cover more than the viewport.
        assertEquals(1f, store.height, DELTA)
        assertFalse(store.changedSinceSave())
    }

    private companion object {
        const val DELTA = 1e-4f
    }
}
