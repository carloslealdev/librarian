package dev.carlos.ereader.ui.theme

import androidx.compose.ui.graphics.Color

val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)

val Purple40 = Color(0xFF6650a4)
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)

/**
 * Ink for marks painted on the reader's paper plate (M6/T13, S12 contrast).
 *
 * The PDF reader paints its reading surface white in every app theme on purpose — the page is paper, not a
 * themed surface (`PdfPageSlot`) — so anything drawn on it has to be dark in *both* themes. The theme's
 * `primary` cannot serve: it is lavender in the dark scheme, which measures 1.70:1 on white, i.e. a
 * spinner nobody can see. This is the light scheme's primary, the value the plate's marks already looked
 * like in the light theme (6.46:1 on white), now named so it stays true in the dark one.
 *
 * Measured by `ThemeContrastTest`: change either this colour or the plate and the pair is recomputed.
 */
val PaperInk = Color(0xFF6650A4)