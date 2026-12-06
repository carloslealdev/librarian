package dev.carlos.ereader.ui.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Full-screen immersive reading (M3/T4, PRD R17 "Full-screen immersive mode").
 *
 * WHAT it does: while the composable is in the composition, the status bar and the navigation bar
 * are hidden; the moment it leaves, they are shown again. Nothing else in the app has a
 * tap-to-reveal affordance, so a reader that hid the bars globally would leave the library looking
 * broken (that "restore on dispose" is the whole reason this is an effect and not a one-shot call).
 *
 * WHY `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`: the user must always be able to glance at the clock or
 * the battery. A swipe from the edge reveals the bars temporarily by system gesture, without
 * reflowing the page, which is the standard reading-app behaviour (Kindle, Play Books).
 *
 * WHY this screen and not the Activity: immersive mode is a property of *reading*, not of the app.
 * M6 adds the user-facing settings for it (R17's "keep screen on" lands there too, M3 decision L4).
 */
@Composable
fun ImmersiveReadingEffect() {
    val view = LocalView.current
    DisposableEffect(view) {
        val controller = view.context.findActivity()?.window?.let { window ->
            WindowCompat.getInsetsController(window, view)
        }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())

        onDispose {
            // Runs when the reader leaves: back to the library, or the screen swapped for an error
            // state. Showing unconditionally is safe — it only un-hides bars we hid.
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/**
 * The [Activity] hosting [this] context, or null when the context is not attached to one (a
 * `ContextWrapper` chain is walked because a Compose view's context is often a themed wrapper
 * around the Activity, not the Activity itself).
 */
internal fun Context.findActivity(): Activity? {
    var context: Context? = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}
