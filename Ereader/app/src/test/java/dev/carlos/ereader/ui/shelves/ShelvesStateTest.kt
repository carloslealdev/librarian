package dev.carlos.ereader.ui.shelves

import dev.carlos.ereader.model.Shelf
import dev.carlos.ereader.model.ShelfPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the shelves section's pure state rules (M9/T4, S1/S2).
 *
 * WHY these live away from the Composables: the ViewModel and the dialogs are thin wrappers around
 * these functions, so this is where the section's decisions are held down without a device —
 * - which shelf is active, including the fallback when the chosen shelf is deleted (S1);
 * - the creation order the switcher lists shelves in (S1);
 * - that the name field validates through the one name rule, `ShelfNameRules` (S2);
 * - which palettes the header strip shows: at most five, always including the active one (S2 addendum,
 *   M9/T7).
 */
class ShelvesStateTest {

    private fun shelf(id: Long, name: String = "Shelf $id", day: Long = id) =
        Shelf(id = id, name = name, palette = ShelfPalette.DEFAULT, createdAtEpochDay = day)

    @Test
    fun `the selected shelf is the active one while it still exists`() {
        val shelves = listOf(shelf(1, day = 10), shelf(2, day = 11), shelf(3, day = 12))

        assertEquals(2L, resolveActiveShelf(shelves, selectedShelfId = 2)?.id)
        // Selection is by id, never by position: a reordered list still resolves the same shelf.
        assertEquals(2L, resolveActiveShelf(shelves.reversed(), selectedShelfId = 2)?.id)
    }

    @Test
    fun `the active shelf falls back to the first shelf when the selected one disappears`() {
        val shelves = listOf(shelf(2, day = 11), shelf(1, day = 10))

        // The remembered id belongs to a deleted shelf (or a restore replaced the list): the section
        // must show a real shelf instead of a dead selection.
        assertEquals(1L, resolveActiveShelf(shelves, selectedShelfId = 99)?.id)
        // …and a fresh section with nothing chosen starts at the first shelf of the list.
        assertEquals(1L, resolveActiveShelf(shelves, selectedShelfId = null)?.id)
    }

    @Test
    fun `no shelves means no active shelf`() {
        assertNull(resolveActiveShelf(emptyList(), selectedShelfId = 1))
        assertNull(resolveActiveShelf(emptyList(), selectedShelfId = null))
    }

    @Test
    fun `shelves list in creation order by day then id`() {
        val shelves = listOf(
            shelf(5, day = 20),
            shelf(3, day = 10),
            shelf(4, day = 10),
            shelf(1, day = 15),
        )

        assertEquals(
            listOf(3L, 4L, 1L, 5L),
            shelvesInCreationOrder(shelves).map { it.id },
        )
        // The rule does not mutate its input (the ViewModel hands the repository list straight in).
        assertEquals(4, shelves.size)
    }

    @Test
    fun `the newly created shelf is the fresh id so a create can switch to it`() {
        val before = listOf(shelf(1, day = 10), shelf(2, day = 11))
        val after = before + shelf(3, day = 11)

        assertEquals(3L, newlyAddedShelf(before, after)?.id)
        // Nothing added (a rename, a palette change, a restore of the same rows) selects nothing.
        assertEquals(null, newlyAddedShelf(before, before))
        assertEquals(null, newlyAddedShelf(emptyList(), emptyList()))
    }

    @Test
    fun `a blank shelf name is rejected through ShelfNameRules and shows the error`() {
        listOf("", "   ", "\t\n").forEach { blank ->
            val submit = ShelfNameField(text = blank).submit()

            assertNull("blank name '$blank' must be rejected", submit.name)
            assertTrue("the rejected submit must show the dialog's error copy", submit.field.showError)
            assertEquals("the typed text is kept so the user can fix it", blank, submit.field.text)
        }
    }

    @Test
    fun `a valid shelf name is trimmed and clears the error`() {
        val rejected = ShelfNameField(text = "  ").submit().field
        assertTrue(rejected.showError)

        val submit = ShelfNameField(text = "  Cozy Classics  ").submit()

        assertEquals("Cozy Classics", submit.name)
        assertFalse(submit.field.showError)
    }

    @Test
    fun `the strip shows the first five presets in preset order when the active one is among them`() {
        // S2 addendum (M9/T7): at most five dots — the preset order's head is the stable default look.
        ShelfPalette.entries.take(5).forEach { active ->
            assertEquals(
                ShelfPalette.entries.take(5),
                stripPalettes(active),
            )
        }
        assertEquals(5, SHELF_STRIP_PALETTE_LIMIT)
    }

    @Test
    fun `the strip always includes the active palette, at most five dots, without duplicates`() {
        ShelfPalette.entries.forEach { active ->
            val shown = stripPalettes(active)

            assertTrue("the active palette $active must be visible in the strip", active in shown)
            assertEquals("the strip shows at most five palettes", 5, shown.size)
            assertEquals("no palette may appear twice in the strip", shown.size, shown.toSet().size)
            // Preset order is kept, so the dots do not jump around as the user switches palettes.
            assertEquals(
                "the strip must stay in preset order",
                shown.sortedBy { palette -> ShelfPalette.entries.indexOf(palette) },
                shown,
            )
        }
    }

    @Test
    fun `an active palette past the fifth takes the last slot instead of a sixth dot`() {
        // Ocean is the sixth preset: the strip keeps the first four and gives the fifth slot to the active
        // palette, so the user can see the current choice without the strip growing past five dots.
        assertEquals(
            listOf(
                ShelfPalette.TERRACOTTA,
                ShelfPalette.SAGE,
                ShelfPalette.AMBER,
                ShelfPalette.PLUM,
                ShelfPalette.OCEAN,
            ),
            stripPalettes(ShelfPalette.OCEAN),
        )
        assertEquals(
            listOf(
                ShelfPalette.TERRACOTTA,
                ShelfPalette.SAGE,
                ShelfPalette.AMBER,
                ShelfPalette.PLUM,
                ShelfPalette.OCHRE,
            ),
            stripPalettes(ShelfPalette.OCHRE),
        )
    }

    @Test
    fun `the strip rule tolerates a shorter preset list and an unknown active palette`() {
        val shorter = listOf(ShelfPalette.OCEAN, ShelfPalette.SAND)

        assertEquals(shorter, stripPalettes(active = ShelfPalette.OCEAN, all = shorter))
        // An active palette outside the given list never crashes or duplicates a dot.
        assertEquals(
            listOf(ShelfPalette.OCEAN, ShelfPalette.SAND),
            stripPalettes(active = ShelfPalette.GRAPHITE, all = shorter),
        )
    }

    @Test
    fun `typing clears a shown name error`() {
        val rejected = ShelfNameField(text = "").submit().field
        assertTrue(rejected.showError)

        val typing = rejected.onTextChange("N")

        assertEquals("N", typing.text)
        assertFalse("the error clears while the user types a new name", typing.showError)
    }
}
