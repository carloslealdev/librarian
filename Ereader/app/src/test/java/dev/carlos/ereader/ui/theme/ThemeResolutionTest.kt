package dev.carlos.ereader.ui.theme

import dev.carlos.ereader.data.ThemeMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for turning a stored [ThemeMode] into "paint the dark scheme?" (M6/T12, spec S19).
 *
 * WHY the rule is a pure function instead of a branch inside `EreaderTheme`: the two forced modes are the
 * whole point of the setting ("dark means dark *even* when the phone is in light mode"), and a composable
 * can only be checked on a device. Here both device states are exercised side by side, which is what makes
 * "LIGHT/DARK force" an assertion instead of a hope.
 */
class ThemeResolutionTest {

    @Test
    fun `system follows the device flag`() {
        // S19: "SYSTEM resolves via isSystemInDarkTheme()" — both directions, because a mode that only
        // ever forces dark would look correct in dark mode and wrong in light mode.
        assertTrue(ThemeMode.SYSTEM.resolveDarkTheme(systemInDarkTheme = true))
        assertFalse(ThemeMode.SYSTEM.resolveDarkTheme(systemInDarkTheme = false))
    }

    @Test
    fun `light and dark force their scheme regardless of the device`() {
        // The user's choice outranks the phone's: both device states are checked against both modes, so
        // a stub that just forwarded the flag to every mode cannot pass.
        listOf(true, false).forEach { systemInDarkTheme ->
            assertFalse(
                "LIGHT must stay light with systemInDarkTheme=$systemInDarkTheme",
                ThemeMode.LIGHT.resolveDarkTheme(systemInDarkTheme),
            )
            assertTrue(
                "DARK must stay dark with systemInDarkTheme=$systemInDarkTheme",
                ThemeMode.DARK.resolveDarkTheme(systemInDarkTheme),
            )
        }
    }
}
