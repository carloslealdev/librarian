package dev.carlos.ereader

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import dev.carlos.ereader.data.ThemeMode
import dev.carlos.ereader.navigation.EreaderNavHost
import dev.carlos.ereader.ui.theme.EreaderTheme

/**
 * Single-Activity architecture: one Activity hosting all screens through Compose
 * navigation. This is the current Android standard; multiple Activities would be
 * legacy (View-based) design.
 *
 * M6/T12 (S19): this is also the app ROOT, and therefore the one place the app theme is read. The stored
 * mode is collected here and handed to the ONE [EreaderTheme] that encloses the whole navigation graph, so
 * the bar, every screen and every dialog are painted from one preference.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = applicationContext as EreaderApplication
        setContent {
            // `initial` is the same "follow the device" a fresh install starts on: the stored value arrives
            // on the first emission (a few frames), and the app must be paintable before it does — a null
            // waiting state would flash an unthemed window instead.
            val themeMode by app.appContainer.appThemePreferences.themeMode
                .collectAsState(initial = ThemeMode.DEFAULT)
            EreaderTheme(themeMode = themeMode) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    EreaderNavHost()
                }
            }
        }
    }
}
