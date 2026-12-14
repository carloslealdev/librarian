package dev.carlos.ereader.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import dev.carlos.ereader.data.ThemeMode

/**
 * The app theme *already resolved* to a dark/light flag (M8/T1, S1: "el tema oscuro deberia cambiar
 * automaticamente el tema de los lectores a night").
 *
 * WHY a composition local and not a `ThemeMode` parameter down the reader path: the resolution rule
 * belongs to this package and nowhere else (`ThemeWiringContractTest` pins it), while the reader only
 * needs the answer. Publishing the resolved boolean keeps `ui/reader` free of `ThemeMode`, of
 * `EreaderTheme` and of `resolveDarkTheme` — it reads one flag and feeds it to the page-theme policy
 * (`data.effectiveReaderTheme`), which is where S1's precedence lives.
 *
 * Default `false`: a reader composed without the wrapper (previews, isolated tests) keeps its stored
 * page theme instead of guessing dark.
 */
val LocalAppDarkTheme = staticCompositionLocalOf { false }

// `internal`, not `private`: the WCAG contrast pass (M6/T13, S12) measures these two palettes on the JVM
// (ThemeContrastTest). Reading the real scheme objects — instead of transcribing their hex values into a
// test — is what keeps the measurement true when a colour or a Material3 token changes underneath us.
internal val DarkColorScheme = darkColorScheme(
    primary = Purple80,
    secondary = PurpleGrey80,
    tertiary = Pink80
)

internal val LightColorScheme = lightColorScheme(
    primary = Purple40,
    secondary = PurpleGrey40,
    tertiary = Pink40

    /* Other default colors to override
    background = Color(0xFFFFFBFE),
    surface = Color(0xFFFFFBFE),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onTertiary = Color.White,
    onBackground = Color(0xFF1C1B1F),
    onSurface = Color(0xFF1C1B1F),
    */
)

@Composable
fun EreaderTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    // S19: SYSTEM follows the device flag; LIGHT and DARK force their scheme regardless of it. The rule
    // lives in ThemeResolution.kt (pure, JVM-tested), not here: this composable can only be seen on a device.
    // WHAT it still does not paint: the book. R14's page theme (day / sepia / night) is applied by Readium
    // inside the rendition and stays an independent inner layer. Since M8/T1 (S1) this wrapper also
    // publishes the resolved flag below, and the reader turns it into ONE entry rule (open at NIGHT in
    // dark) plus a session override the user owns — the page theme itself is never painted from here.
    val darkTheme = themeMode.resolveDarkTheme(isSystemInDarkTheme())
    // S1 (M8/T1): the resolved flag is published for the readers' *entry* rule — a dark app opens the
    // EPUB reader at NIGHT. The book itself is still painted by Readium's page theme (R14), which the
    // user can override per session; what crosses this boundary is the flag, never the mode.
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    CompositionLocalProvider(LocalAppDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}