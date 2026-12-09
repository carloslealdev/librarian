package dev.carlos.ereader.data

/**
 * The app-wide colour mode (M6/T12, spec S19: "tema (oscuro/claro/sistema)").
 *
 * WHY an enum of three and not a boolean "use dark": "follow the device" is a third answer, not a default
 * for the other two. A boolean would have to encode it as "off", and then a user who picked light could
 * never be told apart from one who never picked anything — the settings screen could not show which row is
 * selected.
 *
 * WHY this is not [ReaderTheme]: R14's page theme (day / sepia / night) paints the *book* inside Readium's
 * rendition, and S19 keeps the two layers independent — a book can stay sepia on a dark app, which is the
 * whole point of setting them separately.
 *
 * Stored as the enum `name` in [AppThemePreferences]; [fromStored] is the only reader, so an unknown value
 * (a future build, a renamed case, a hand-edited file) degrades to [DEFAULT] instead of throwing while the
 * app starts.
 */
enum class ThemeMode {
    LIGHT,
    DARK,

    /** Follow the device's dark-mode setting — what the app did before this preference existed. */
    SYSTEM;

    companion object {

        /**
         * What a fresh install (and an unreadable store) reads as: follow the device.
         *
         * WHY this default: the app painted itself with `isSystemInDarkTheme()` before S19, so "no choice
         * yet" has to look exactly like the build the user upgraded from — nobody's app changes colour on
         * the day the setting appears.
         */
        val DEFAULT: ThemeMode = SYSTEM

        /**
         * Reads a persisted mode name, falling back to [DEFAULT] for anything this build does not know.
         *
         * `valueOf` would throw on an unknown name and take the whole root composable down with it; an
         * unknown theme is a cosmetic loss, and the same rule the reading settings already follow.
         */
        fun fromStored(name: String?): ThemeMode =
            name?.let { stored -> entries.firstOrNull { it.name == stored } } ?: DEFAULT
    }
}
