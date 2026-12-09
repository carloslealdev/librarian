package dev.carlos.ereader.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the app-wide theme model (M6/T12, spec S19: "tema (oscuro/claro/sistema)").
 *
 * WHY these rules deserve tests of their own: the mode is persisted as an enum *name*, and DataStore
 * hands back whatever was written last — including a name from a future build, a corrupted file or a
 * hand-edited preference. `valueOf` throwing there would make the app unopenable, which is exactly the
 * class of bug a unit test catches and a device does not. The resolution of the mode into "is the app
 * dark?" is tested separately (`ui/theme/ThemeResolutionTest`), because that rule is about the device
 * flag and this file is about what is legal to store.
 */
class ThemeModeTest {

    @Test
    fun `the default follows the system`() {
        // S19: the app follows the device until the user says otherwise. That is also what the app did
        // before the setting existed (`isSystemInDarkTheme()` as the only source), so a fresh install
        // looks exactly like it always did.
        assertEquals(ThemeMode.SYSTEM, ThemeMode.DEFAULT)
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored(null))
    }

    @Test
    fun `every mode survives a storage round trip`() {
        // The store writes `mode.name` and reads it back through this parser, so "what was chosen is what
        // comes back" has to hold for all three — a mode that silently degrades to the default would be
        // a picker that does nothing.
        ThemeMode.entries.forEach { mode ->
            assertEquals(mode, ThemeMode.fromStored(mode.name))
        }
    }

    @Test
    fun `an unknown stored value falls back to the default`() {
        // A downgrade, a renamed case or a hand-edited file: an unknown theme is a cosmetic loss, a
        // crash on open is not. The comparison is deliberately case-SENSITIVE (the store only ever
        // writes `name`), so a lowercased value is an unknown value like any other.
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored("AUTO"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored("dark"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored(""))
    }
}
