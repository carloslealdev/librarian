package dev.carlos.ereader

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import dev.carlos.ereader.navigation.EreaderNavHost
import dev.carlos.ereader.ui.theme.EreaderTheme

/**
 * Single-Activity architecture: one Activity hosting all screens through Compose
 * navigation. This is the current Android standard; multiple Activities would be
 * legacy (View-based) design.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            EreaderTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    EreaderNavHost()
                }
            }
        }
    }
}
