package dev.carlos.ereader.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R

/**
 * The library's "Backup / restore" sheet (M6/T11, S11 rule 5): the two actions, and nothing else.
 *
 * WHY a sheet and not two top-bar actions: S11 rule 5 puts the feature behind the library's new ⋮ menu, and
 * the two directions of one feature belong on one surface — "export" next to the refresh and layout buttons
 * would read as a third unrelated button, and a restore is not something to leave one accidental tap away.
 *
 * Each action carries one sentence of explanation because the two are easy to confuse and have very
 * different consequences: an export writes a file, a restore replaces the user's reading data. The sheet will
 * move into the Settings screen when T12 creates it (S11 rule 5).
 *
 * The caller composes this only while the sheet is open (`if (backupSheetOpen)`), so nothing sits over the
 * library when it is closed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryBackupSheet(
    onExport: () -> Unit,
    onRestore: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.library_backup_title),
                style = MaterialTheme.typography.titleLarge,
            )

            Text(
                text = stringResource(R.string.library_backup_export_explanation),
                style = MaterialTheme.typography.bodyMedium,
            )
            // Filled button: the harmless direction is the one a hurried tap should find first ("save my
            // data"), while the destructive one is deliberately the outlined second choice.
            Button(onClick = onExport, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.library_backup_export))
            }

            HorizontalDivider()

            Text(
                text = stringResource(R.string.library_backup_restore_explanation),
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.library_backup_restore))
            }
        }
    }
}

/**
 * The restore confirmation (M6/T11, S11 rule 3): what gets wiped, what loads, and an explicit confirm.
 *
 * WHAT it shows: the plan's counts — every current book reset, every bookmark and annotation row deleted,
 * and the matched books, bookmarks and annotations the backup brings back. The skipped entries are named too,
 * because a restore that quietly leaves a book behind looks like a bug from the user's side.
 *
 * WHY it also says the book files are not touched: the wipe is of *reading data*, and a dialog that only says
 * "replace" invites the fear that the folder's files are at risk.
 *
 * WHY the confirm button says "Replace" and not "OK": the user is approving one specific consequence, and
 * the verb is what they are approving.
 */
@Composable
internal fun LibraryBackupRestoreDialog(
    prompt: LibraryBackupPrompt,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val plan = prompt.plan
    val resources = LocalContext.current.resources
    val wiped = resources.getQuantityString(
        R.plurals.library_backup_restore_wiped,
        plan.wipedRecordCount,
        plan.wipedRecordCount,
    )
    val loaded = resources.getQuantityString(
        R.plurals.library_backup_restore_loaded,
        plan.loadedRecordCount,
        plan.loadedRecordCount,
    )

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(R.string.library_backup_restore_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.library_backup_restore_confirm_message))
                Text(wiped, style = MaterialTheme.typography.bodyMedium)
                Text(loaded, style = MaterialTheme.typography.bodyMedium)
                // Only when there is something to report: a "0 skipped" line would be noise on the common
                // case where the backup was made from this very library.
                if (plan.skippedCount > 0) {
                    Text(
                        text = resources.getQuantityString(
                            R.plurals.library_backup_restore_skipped,
                            plan.skippedCount,
                            plan.skippedCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.library_backup_restore_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(R.string.library_backup_restore_cancel))
            }
        },
    )
}
