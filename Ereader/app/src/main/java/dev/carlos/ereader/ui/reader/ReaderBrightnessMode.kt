package dev.carlos.ereader.ui.reader

import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import dev.carlos.ereader.data.ReaderBrightness
import dev.carlos.ereader.ui.reader.epub.EpubBrightness

/**
 * The reader's brightness override (M4/T5, spec S3/R14 "brightness").
 *
 * WHAT it does: while this composable is in the composition, the window's brightness follows the
 * setting; the moment it leaves, the override is removed and the screen follows the system again.
 *
 * WHY the restore matters as much as the effect: `screenBrightness` is a property of the *window*, and
 * the window outlives the reader (it is the same window the library is drawn in). A reader that dimmed
 * the screen and walked away would leave the library — and every later screen — stuck at reading
 * brightness. Restoring on dispose is what makes the setting scoped to reading at all.
 *
 * WHY the effect lives in `ui/reader` but is only called by the EPUB reader: the PDF reader keeps the
 * system brightness until M6's global settings screen (out of scope for T5), and putting the effect in
 * the shared reader package means that screen is a one-line addition later rather than a rewrite.
 *
 * @param brightness the stored setting: 0.1..1, or [ReaderBrightness.FOLLOW_SYSTEM] for "no override".
 */
@Composable
fun ReaderBrightnessEffect(brightness: Float) {
    // The Activity window, found through the view: a Compose context is often a themed ContextWrapper,
    // so `findActivity()` walks the chain (the same lookup the immersive effect uses).
    val window = LocalView.current.context.findActivity()?.window

    LaunchedEffect(window, brightness) {
        window ?: return@LaunchedEffect
        // Assign a *copied* LayoutParams: mutating the object in place is the classic way to end up with
        // a window that ignores the change until something else invalidates it.
        window.attributes = window.attributes.apply {
            screenBrightness = EpubBrightness.windowValue(brightness)
        }
    }

    DisposableEffect(window) {
        onDispose {
            window ?: return@onDispose
            window.attributes = window.attributes.apply {
                // The platform's own "no override" value: exactly the sentinel the setting uses, which
                // is why ReaderBrightness.FOLLOW_SYSTEM is -1f and not a nullable column.
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }
}
