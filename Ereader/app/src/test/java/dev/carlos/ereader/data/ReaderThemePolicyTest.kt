package dev.carlos.ereader.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the reader page theme policy (M8/T1, spec S1: "el tema oscuro deberia cambiar
 * automaticamente el tema de los lectores a night").
 *
 * WHY the rule is a pure function with tests of its own: the same three inputs arrive from three
 * different places — the app theme is resolved once in `ui/theme`, the stored theme comes from
 * DataStore (which cannot tell "never chosen" from "Day"), and the session choice is a Compose state
 * that lives exactly as long as one open book. Getting the precedence wrong does not crash: it paints
 * the wrong page behind a book the user is reading, which only a test can catch without reading a
 * whole chapter on a phone.
 */
class ReaderThemePolicyTest {

    /**
     * S1: "el tema oscuro deberia cambiar automaticamente el tema de los lectores a night" — a dark
     * app opens the reader at NIGHT whatever the stored theme says. This is the *entry* rule: it
     * applies while the user has not touched the theme in this session.
     */
    @Test
    fun `a dark app opens the reader at NIGHT whatever the stored theme says`() {
        assertEquals(
            ReaderTheme.NIGHT,
            effectiveReaderTheme(appDarkTheme = true, storedTheme = ReaderTheme.DAY, sessionChoice = null),
        )
        assertEquals(
            ReaderTheme.NIGHT,
            effectiveReaderTheme(appDarkTheme = true, storedTheme = ReaderTheme.SEPIA, sessionChoice = null),
        )
        assertEquals(
            ReaderTheme.NIGHT,
            effectiveReaderTheme(appDarkTheme = true, storedTheme = ReaderTheme.NIGHT, sessionChoice = null),
        )
    }

    /**
     * S1's session rule: "si cambiás el tema a mano esa sesión se respeta hasta cerrar el libro" — a
     * manual choice beats the automatic NIGHT for the rest of the session, in both directions (a
     * reader who picked Sepia in dark mode keeps Sepia; a reader who picked Night in light mode keeps
     * Night).
     */
    @Test
    fun `a manual theme choice wins for the rest of the session in either app theme`() {
        assertEquals(
            ReaderTheme.SEPIA,
            effectiveReaderTheme(appDarkTheme = true, storedTheme = ReaderTheme.DAY, sessionChoice = ReaderTheme.SEPIA),
        )
        assertEquals(
            ReaderTheme.DAY,
            effectiveReaderTheme(appDarkTheme = true, storedTheme = ReaderTheme.NIGHT, sessionChoice = ReaderTheme.DAY),
        )
        assertEquals(
            ReaderTheme.NIGHT,
            effectiveReaderTheme(appDarkTheme = false, storedTheme = ReaderTheme.DAY, sessionChoice = ReaderTheme.NIGHT),
        )
    }

    /**
     * The behaviour that must not change: in a light app the stored theme applies exactly as it did
     * before this rule existed (day / sepia / night, S3/R14).
     */
    @Test
    fun `a light app keeps the stored theme exactly as before`() {
        assertEquals(
            ReaderTheme.DAY,
            effectiveReaderTheme(appDarkTheme = false, storedTheme = ReaderTheme.DAY, sessionChoice = null),
        )
        assertEquals(
            ReaderTheme.SEPIA,
            effectiveReaderTheme(appDarkTheme = false, storedTheme = ReaderTheme.SEPIA, sessionChoice = null),
        )
        assertEquals(
            ReaderTheme.NIGHT,
            effectiveReaderTheme(appDarkTheme = false, storedTheme = ReaderTheme.NIGHT, sessionChoice = null),
        )
    }
}
