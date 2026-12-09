package dev.carlos.ereader.ui.theme

import dev.carlos.ereader.data.ThemeMode

/**
 * Turns the stored [ThemeMode] into the boolean `MaterialTheme` wants (M6/T12, spec S19).
 *
 * WHY this is a pure function in its own file instead of a branch inside [EreaderTheme]: the interesting
 * half of the setting is that LIGHT and DARK *override* the device, and a composable can only be observed
 * on a device. Here both device states are one JVM test away ([ThemeResolutionTest]).
 *
 * The `when` is exhaustive on purpose: a fourth mode must fail to compile until someone decides whether it
 * is dark, instead of falling into whichever branch the compiler picked.
 */
internal fun ThemeMode.resolveDarkTheme(systemInDarkTheme: Boolean): Boolean = when (this) {
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
    // S19: SYSTEM is the only mode that asks the platform, via `isSystemInDarkTheme()` at the call site.
    ThemeMode.SYSTEM -> systemInDarkTheme
}
