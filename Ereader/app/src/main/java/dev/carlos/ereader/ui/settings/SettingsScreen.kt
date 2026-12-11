package dev.carlos.ereader.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import dev.carlos.ereader.data.ThemeMode
import dev.carlos.ereader.ui.library.LibraryBackupRestoreDialog
import dev.carlos.ereader.ui.library.LibraryBackupSheet
import dev.carlos.ereader.ui.library.rememberLibraryBackup
import dev.carlos.ereader.ui.library.text
import kotlinx.coroutines.launch

/**
 * The Settings screen (M6/T12, spec S19): the app theme, and the backup/restore entry the library bar used
 * to hold.
 *
 * WHY one screen reached from a gear and not a menu of settings scattered across the app: S19 decided the
 * app gets ONE settings surface — a new screen from the library top bar that later also hosts
 * About/licenses (T17). A theme switch inside a reader's reading sheet would look like a per-book setting,
 * and it is not: it repaints the library, the settings screen and every future screen.
 *
 * WHY the backup section moved here (S11 rule 5, "it migrates into the Settings screen when T12 creates
 * it"): the library's ⋮ menu existed only to host that one entry, so the entry took the gear slot with it
 * and the library bar lost a 48dp action instead of gaining one. The sheet, the confirmation dialog and the
 * SAF glue are the T11 implementation, reused as they are — a copy would be a second restore path to keep
 * in step with the replace-all transaction.
 *
 * WHAT it takes and why: the current [ThemeMode] and a callback. The screen owns no storage: the mode comes
 * from the store the root reads, and the write goes through the one setter in the graph, so the checkmark
 * can never disagree with the theme being painted.
 *
 * The screen is painted by the app theme like everything else, so switching to dark repaints it immediately
 * (that is the visible proof the setting works — S12/R28 audits the contrast later, in both themes).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The sheet and its flow are session state, like the library's were: a rotation with the sheet open
    // simply closes it, and nothing about either is a preference.
    var backupSheetOpen by remember { mutableStateOf(false) }
    // One snackbar host for the screen: the backup flow reports an export, a rejection or a restore summary
    // here, because a transient message is the right weight for "nothing was changed".
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val backup = rememberLibraryBackup(
        onMessage = { message -> scope.launch { snackbarHostState.showSnackbar(message.text(context)) } },
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
        ) {
            SettingsSectionTitle(text = stringResource(R.string.settings_theme_title))
            Text(
                text = stringResource(R.string.settings_theme_explanation),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            // A single-choice GROUP: the rows share one role, so TalkBack announces "one of three" instead of
            // three independent toggles (the accessibility pass of S12 refines the rest).
            Column(modifier = Modifier.selectableGroup()) {
                // The enum is the source of the rows: a fourth mode would appear here for free, and the
                // label resolver below would not compile until it was given words.
                ThemeMode.entries.forEach { mode ->
                    ThemeModeRow(
                        mode = mode,
                        selected = mode == themeMode,
                        onSelect = { onThemeModeChange(mode) },
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SettingsSectionTitle(text = stringResource(R.string.library_backup_title))
            Text(
                text = stringResource(R.string.settings_backup_explanation),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            // The one way in, and the T11 sheet behind it: a restore stays two deliberate taps away, exactly
            // as it was when this row lived in the library's ⋮ menu.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { backupSheetOpen = true }
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.SettingsBackupRestore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = stringResource(R.string.library_backup),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            // About / licenses (S16, S19): its own section on this same surface — a section title, its rows and
            // a divider. It deliberately does not get a screen of its own: a second gear-like entry point is what
            // S19 decided against.
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SettingsSectionTitle(text = stringResource(R.string.settings_about_title))
            Text(
                text = stringResource(R.string.settings_about_explanation),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            // The whole notice is rendered, not truncated behind a link: Play's attribution requirement is that the
            // notice is reachable in-app, and a legal text that a user has to expand is one more chance to get it
            // wrong. It scrolls with the settings column, so 1,900 characters cost no extra interaction.
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_about_licenses_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = READIUM_LICENSE_ATTRIBUTION,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        text = READIUM_LICENSE_TEXT,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
            // The Scaffold's inner padding already carries the navigation-bar inset, so this is breathing
            // room under the last row, not a second inset.
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    // S11 rules 3-5: composed only while it is open, and it closes itself before a picker opens (a SAF
    // picker over an open sheet would leave the sheet to come back into view over the file dialog).
    if (backupSheetOpen) {
        LibraryBackupSheet(
            onExport = {
                backupSheetOpen = false
                backup.onExport()
            },
            onRestore = {
                backupSheetOpen = false
                backup.onRestore()
            },
            onDismissRequest = { backupSheetOpen = false },
        )
    }

    // The confirmation appears only for a previewed, decoded backup: a refused file has no plan, so it can
    // never raise a dialog that offers to wipe anything (S11 rule 2).
    backup.prompt?.let { prompt ->
        LibraryBackupRestoreDialog(
            prompt = prompt,
            onConfirm = backup.onConfirm,
            onDismissRequest = backup.onDismiss,
        )
    }
}

/**
 * One theme choice: a radio row where the whole row is the tap target.
 *
 * WHY the button takes no `onClick` of its own: two tap targets a few dp apart is how a user taps "Light"
 * and gets nothing (or the wrong row) — the row carries the selection and the radio only draws the state,
 * which is the Material guidance for radio groups.
 */
@Composable
private fun ThemeModeRow(
    mode: ThemeMode,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(modifier = Modifier.width(16.dp))
        Text(text = stringResource(mode.labelRes()), style = MaterialTheme.typography.bodyLarge)
    }
}

/** The words each mode is offered under. Exhaustive, so a new mode cannot ship without a label. */
@StringRes
private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
    ThemeMode.SYSTEM -> R.string.settings_theme_system
}

/**
 * A section heading inside the screen's single scrolling column.
 *
 * WHY not `ListItem`/`Preference` components: those are Compose-lifecycle and preference-library specific
 * (and the latter needs a second state model next to DataStore). A heading plus plain rows keeps the screen
 * on the Material3 surface the rest of the app already uses, which is also what the accessibility pass can
 * audit in both themes.
 */
@Composable
private fun SettingsSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Start,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
