package dev.carlos.ereader.data

import dev.carlos.ereader.model.ShelfDisplayMode
import dev.carlos.ereader.model.ShelfDisplayModeRules
import dev.carlos.ereader.model.ShelfNameRules
import dev.carlos.ereader.model.ShelfPalette
import dev.carlos.ereader.model.ShelfPaletteRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JVM tests for the pure shelf rules (M9/T1, S2/S6).
 *
 * WHY these live away from the UI and Room: the stored key of a palette and the stored name of a
 * display mode are persisted strings, so a rename of an enum entry or a different default would
 * silently change what an existing shelf looks like — and an unreadable stored value must fall back
 * instead of crashing a screen. Both are data contracts, tested without a device.
 */
class ShelfRulesTest {

    @Test
    fun `the preset palettes have stable keys`() {
        // Pinned on purpose: the key is what `shelves.paletteKey` stores (and what a backup carries),
        // so changing one would turn every existing shelf with that palette into the default.
        assertEquals(
            listOf("terracotta", "sage", "amber", "plum", "cedar"),
            ShelfPalette.entries.map { it.key },
        )
        assertEquals(ShelfPalette.TERRACOTTA, ShelfPalette.DEFAULT)
    }

    @Test
    fun `a known palette key resolves to its palette`() {
        ShelfPalette.entries.forEach { palette ->
            assertEquals(palette, ShelfPaletteRules.fromStored(palette.key))
            assertEquals(palette.key, ShelfPaletteRules.storedKeyFromInput(palette.key))
        }
    }

    @Test
    fun `an unknown or missing palette key falls back to the default palette`() {
        // The pre-reference keys ("oak", "walnut", "slate", "rose") are unknown now that the presets
        // follow the user's reference; a row still carrying one must fall back, never crash.
        listOf(null, "", "   ", "neon", "TERRACOTTA", "oak", "walnut", "slate", "rose", "sage ").forEach { stored ->
            assertEquals(
                "stored palette key '$stored' must fall back instead of crashing",
                ShelfPalette.DEFAULT,
                ShelfPaletteRules.fromStored(stored),
            )
            assertEquals(
                "stored palette key '$stored' must normalise to the default key",
                ShelfPalette.DEFAULT.key,
                ShelfPaletteRules.storedKeyFromInput(stored),
            )
        }
    }

    @Test
    fun `the default display mode is deterministic per book id`() {
        // Pinned values (Java String.hashCode, floorMod 2): an untouched shelf must keep the same
        // mixed spine-and-cover look across builds and devices.
        assertEquals(ShelfDisplayMode.SPINE, ShelfDisplayModeRules.defaultFor("book-1"))
        assertEquals(ShelfDisplayMode.COVER, ShelfDisplayModeRules.defaultFor("book-2"))
        assertEquals(ShelfDisplayMode.SPINE, ShelfDisplayModeRules.defaultFor("a"))
        assertEquals(ShelfDisplayMode.COVER, ShelfDisplayModeRules.defaultFor("b"))
    }

    @Test
    fun `the derived default produces both modes across real-looking ids`() {
        val modes = (1..20).map { ShelfDisplayModeRules.defaultFor("book-$it") }.toSet()
        assertEquals(setOf(ShelfDisplayMode.SPINE, ShelfDisplayMode.COVER), modes)
    }

    @Test
    fun `a stored display mode resolves when known and falls back to the derived default otherwise`() {
        assertEquals(ShelfDisplayMode.SPINE, ShelfDisplayModeRules.fromStored("SPINE", "book-2"))
        assertEquals(ShelfDisplayMode.COVER, ShelfDisplayModeRules.fromStored("COVER", "book-1"))
        // Unknown / absent values must never crash; they take the same stable default as a new link.
        listOf(null, "", "FRONT_COVER", "spine").forEach { stored ->
            assertEquals(
                "stored display mode '$stored' must fall back for book-1",
                ShelfDisplayModeRules.defaultFor("book-1"),
                ShelfDisplayModeRules.fromStored(stored, "book-1"),
            )
            assertEquals(
                "stored display mode '$stored' must fall back for book-2",
                ShelfDisplayModeRules.defaultFor("book-2"),
                ShelfDisplayModeRules.fromStored(stored, "book-2"),
            )
        }
    }

    @Test
    fun `a shelf name is trimmed and a whitespace-only name is rejected`() {
        assertEquals("My Shelf", ShelfNameRules.validated("  My Shelf  "))
        assertEquals("My Shelf", ShelfNameRules.validated("My Shelf"))
        assertEquals("Shelf", ShelfNameRules.validated("Shelf"))
        listOf("", " ", "   ", "\t", "\n", " \t\n ").forEach { blank ->
            assertNull("blank name '$blank' must be rejected", ShelfNameRules.validated(blank))
        }
    }
}
