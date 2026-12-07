package dev.carlos.ereader.ui.reader.pdf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import dev.carlos.ereader.ui.reader.ReaderKeepScreenOnRow

/**
 * The reading-settings sheet of the PDF reader (M6/T5, S5/R17 "option keep screen on").
 *
 * WHAT the user gets: the same bottom sheet shape as the EPUB reader's, with the one control that applies
 * to a PDF today — the "keep screen on" switch, bound to the same global preference the EPUB sheet edits.
 *
 * WHY the PDF reader gets its own sheet instead of reusing the EPUB one: six of that sheet's seven
 * controls are reflow settings Readium applies to text (font, spacing, margins, theme), and a PDF page is
 * a bitmap — rendering them here would be controls that visibly do nothing. One honest row beats a sheet
 * full of disabled ones, and the sheet exists so the next PDF-wide setting has a home.
 *
 * WHY a sheet and not a toggle in the top bar: the bar already carries four actions (M6/T4 noted the
 * crowding), and a switch in a bar reads as a mode of the *bar*. This is a reading setting, so it lives
 * with the reading settings.
 *
 * @param keepScreenOn the stored value: the sheet renders it and keeps no local copy.
 * @param onKeepScreenOnChange the new value the user asked for; the screen writes it to the store.
 * @param onDismissRequest closed by the scrim, a swipe, or the system back gesture.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PdfReadingSettingsSheet(
    keepScreenOn: Boolean,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onDismissRequest: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                // Same scaffold as the EPUB sheet: scrollable so a small landscape phone can still
                // reach the last row, and padded off the navigation bar that immersive mode hides.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(
                text = stringResource(R.string.pdf_reader_settings_title),
                style = MaterialTheme.typography.titleLarge,
            )

            ReaderKeepScreenOnRow(
                checked = keepScreenOn,
                onCheckedChange = onKeepScreenOnChange,
            )
        }
    }
}
