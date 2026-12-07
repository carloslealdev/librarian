package dev.carlos.ereader.ui.reader

import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.carlos.ereader.R

/**
 * "Keep screen on" while reading (M6/T5, spec S5 / PRD R17 "option keep screen on").
 *
 * WHAT it does: while this composable is in the composition *and* the setting is on, the window carries
 * [WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON], so the display does not dim or lock mid-page. The
 * moment the toggle goes off, or the reader leaves the composition, the flag is cleared.
 *
 * WHY a window flag and not a wake lock: the flag is scoped to the window and the system drops it as soon
 * as the window stops being visible, so it costs no permission and cannot keep the device awake behind a
 * screen the user is not looking at. A `PARTIAL_WAKE_LOCK` would do exactly that (and needs a permission).
 *
 * WHY the dispose branch matters as much as the effect: the window outlives the reader (it is the same
 * window the library is drawn in). A flag left set would keep the device awake on the shelf, on the
 * settings screen, everywhere — the same reasoning as [ReaderBrightnessEffect]'s restore.
 *
 * WHY it lives in `ui/reader` and is called by BOTH readers: this is a preference of reading, not of a
 * file format, and there is exactly one stored boolean behind the two entry points (see
 * [dev.carlos.ereader.data.ReaderPreferences.KEEP_SCREEN_ON_KEY]).
 *
 * @param enabled the stored setting: true means "do not let the screen sleep while I read".
 */
@Composable
fun ReaderKeepScreenOnEffect(enabled: Boolean) {
    // The Activity window, found through the view: a Compose context is often a themed ContextWrapper,
    // so `findActivity()` walks the chain (the same lookup the immersive and brightness effects use).
    val window = LocalView.current.context.findActivity()?.window

    // Toggling off clears the flag on the same frame the switch moves: a `LaunchedEffect` re-runs on
    // every change of `enabled`, so "off" is not something the user has to leave the reader to get.
    LaunchedEffect(window, enabled) {
        window ?: return@LaunchedEffect
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(window) {
        onDispose {
            window ?: return@onDispose
            // Unconditional on purpose: clearing a flag that is not set is a no-op, and it is the only
            // way to be sure the library never inherits a reader's decision to stay awake.
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

/**
 * The "keep screen on" row shared by both readers' settings sheets (S5).
 *
 * WHAT the user gets: the toggle's label on the left, the switch on the right — the same shape as the
 * sliders' header rows in the EPUB sheet ([Arrangement.SpaceBetween] + centered vertically +
 * `titleSmall`), because it sits among them.
 *
 * WHY one composable and not a copy per sheet: the two sheets must describe the same stored preference.
 * Two copies would be two chances to word the label differently, or to forget the screen-reader label on
 * one of them.
 *
 * @param checked the stored value: the switch renders it, and it never keeps a local copy (the DataStore
 *   flow is the single source of truth, exactly like the sliders).
 * @param onCheckedChange the new value the user asked for; the caller writes it to the store.
 */
@Composable
internal fun ReaderKeepScreenOnRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(R.string.reader_keep_screen_on)

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            // The label takes the free space so a long translation wraps next to the switch instead of
            // pushing it off the row.
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            // The visible text is not part of the switch's own semantics, so without this a screen
            // reader would announce an unlabelled switch (S12's rule, applied where the control is new).
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}
