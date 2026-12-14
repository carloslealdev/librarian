package dev.carlos.ereader.data

/**
 * Which page theme the EPUB reader is actually painting right now, and why (M8/T1, spec S1:
 * "el tema oscuro deberia cambiar automaticamente el tema de los lectores a night").
 *
 * Three inputs meet here and they come from three different worlds:
 *
 *  - `appDarkTheme` — the app theme *already resolved* to a boolean by `ui/theme` (`ThemeMode` +
 *    the device flag, see `ThemeResolution.kt`). The reader never sees `ThemeMode`: `ui/theme`
 *    publishes the resolved flag, `ui/reader` only reads a boolean
 *    (`ThemeWiringContractTest` pins that layering).
 *  - `storedTheme` — the global reader theme in DataStore. It cannot tell "never chosen" from
 *    "Day": both read back as [ReaderTheme.DAY], which is exactly why the dark rule cannot be
 *    expressed as "use the stored theme unless it looks untouched".
 *  - `sessionChoice` — a theme the user picked *in this session*, while the book is open. It lives
 *    in the reader screen and dies with it.
 *
 * The precedence, decided with the user for S1 ("Auto al entrar, tu elección gana"):
 *
 *  1. a manual choice wins for the rest of the session — reopening the book is what resets it;
 *  2. otherwise a dark app opens the reader at [ReaderTheme.NIGHT];
 *  3. otherwise the stored theme applies, exactly as it did before this rule existed.
 *
 * Rule 3 is the regression guard: a light app must never notice this function.
 *
 * Pure Kotlin on purpose: every branch is a line in [ReaderThemePolicyTest] instead of a chapter
 * read on a phone.
 */
fun effectiveReaderTheme(
    appDarkTheme: Boolean,
    storedTheme: ReaderTheme,
    sessionChoice: ReaderTheme?,
): ReaderTheme = when {
    sessionChoice != null -> sessionChoice
    appDarkTheme -> ReaderTheme.NIGHT
    else -> storedTheme
}
