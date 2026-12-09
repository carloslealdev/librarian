package dev.carlos.ereader.ui.library

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.carlos.ereader.EreaderApplication
import dev.carlos.ereader.R
import dev.carlos.ereader.data.backup.BackupRejection
import dev.carlos.ereader.data.backup.ReadingBackup
import dev.carlos.ereader.data.backup.ReadingBackupService
import dev.carlos.ereader.data.backup.RestorePlan
import dev.carlos.ereader.data.backup.RestorePreview
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A restore waiting for its confirmation (M6/T11, S11 rule 3): the decoded backup plus the plan the dialog
 * describes.
 *
 * The document travels with the plan on purpose — confirming hands back exactly the file that was previewed,
 * so a dialog cannot approve one file while the transaction executes another.
 */
internal data class LibraryBackupPrompt(
    val backup: ReadingBackup,
    val plan: RestorePlan,
)

/**
 * What the backup flow has to tell the user, as data instead of a built string (M6/T11).
 *
 * WHY a value: the strings live in `strings.xml` and the counts come from the plan, so the flow decides
 * *what happened* and the screen decides *how to say it* (a snackbar, in this milestone). It also keeps the
 * interesting half — every rejection reason getting its own sentence — visible in one place.
 */
internal sealed interface LibraryBackupMessage {
    data object Exported : LibraryBackupMessage
    data object ExportFailed : LibraryBackupMessage
    data object ReadFailed : LibraryBackupMessage
    data class Rejected(val reason: BackupRejection) : LibraryBackupMessage
    data class Restored(val plan: RestorePlan) : LibraryBackupMessage
}

/**
 * The library's backup entry points (M6/T11, S11 rules 3-5), resolved from the process graph.
 *
 * WHY a controller object instead of four separate parameters: the screen only needs to know what to show
 * (the prompt), where the sheet's two actions go, and how to answer the dialog. Everything else — the SAF
 * launchers, the coroutine lifetime, the file I/O — is Android glue that belongs here and stays thin.
 */
internal class LibraryBackupActions(
    /** The restore waiting for confirmation, or null when no file was picked/previewed. */
    val prompt: LibraryBackupPrompt?,
    /** SAF CreateDocument (S11 rule 4): pick where the JSON goes, then write it. */
    val onExport: () -> Unit,
    /** SAF OpenDocument (S11 rule 3): pick a file, decode it, preview the plan. */
    val onRestore: () -> Unit,
    /** The dialog's confirm: execute the replace-all. Never reachable without a [prompt]. */
    val onConfirm: () -> Unit,
    /** The dialog's cancel: forget the previewed restore, touch nothing. */
    val onDismiss: () -> Unit,
)

/**
 * The name the export suggests to the SAF picker: `ereader-backup-<iso-date>.json` (S11 rule 4).
 *
 * WHY a dated name: CreateDocument pre-fills it, so the user does not have to invent one while looking at a
 * file picker, and the date is what tells two exports of one library apart. ISO order keeps them sorting
 * correctly in any file manager.
 */
internal fun backupFileName(today: LocalDate): String = "ereader-backup-$today.json"

/**
 * The library backup glue (M6/T11, S11 rules 3-5): two SAF launchers, one file read/write, one coroutine scope.
 *
 * WHAT it deliberately does not do: decode, plan, or write the database. Those are the pure core
 * (`BackupJson`, `ReadingRestorePlanner`) and the one transaction (`BackupRestoreDao`), which is what makes
 * the rules testable without a device.
 *
 * WHY the service is resolved here instead of passed in from navigation: the library screen is built from a
 * state snapshot and the navigation graph is outside T11's edit surface; resolving the container is the same
 * lookup `rememberReadingStatusWriter` (T9) and the readers do, so there is still exactly one graph in the
 * process. A `@Preview` has no application graph, and the flow then simply does nothing — a preview must not
 * crash while rendering.
 */
@Composable
internal fun rememberLibraryBackup(onMessage: (LibraryBackupMessage) -> Unit): LibraryBackupActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val service: ReadingBackupService? = remember(context.applicationContext) {
        (context.applicationContext as? EreaderApplication)?.appContainer?.readingBackupService
    }
    var prompt by remember { mutableStateOf<LibraryBackupPrompt?>(null) }

    // S11 rule 4: the export picks the file with SAF CreateDocument as `application/json`. Cancelling the
    // picker is a non-event: the user changed their mind, which needs no snackbar.
    val createDocument = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(JSON_MIME_TYPE),
    ) { uri: Uri? ->
        if (uri != null && service != null) {
            scope.launch {
                val json = service.exportJson(LocalDate.now().toEpochDay())
                // The write happens off the main thread: it is a real file on a real storage provider.
                val written = withContext(Dispatchers.IO) { writeJson(context, uri, json) }
                onMessage(if (written) LibraryBackupMessage.Exported else LibraryBackupMessage.ExportFailed)
            }
        }
    }

    // S11 rule 3: the restore picks the file with SAF OpenDocument, then decodes and plans — still writing
    // nothing. A file that is not a backup of this version stops here, with a message and no plan.
    val openDocument = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null && service != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) { readText(context, uri) }
                if (text == null) {
                    onMessage(LibraryBackupMessage.ReadFailed)
                } else {
                    when (val preview = service.preview(text)) {
                        is RestorePreview.Ready -> prompt = LibraryBackupPrompt(preview.backup, preview.plan)
                        is RestorePreview.Rejected -> onMessage(LibraryBackupMessage.Rejected(preview.reason))
                    }
                }
            }
        }
    }

    return LibraryBackupActions(
        prompt = prompt,
        onExport = { createDocument.launch(backupFileName(LocalDate.now())) },
        // `application/json` plus `text/plain`: file providers do not agree on the MIME type of a `.json`
        // file (some storage apps report `text/plain` or an octet stream), and a picker that greys out the
        // user's own backup is worse than one that lets them pick a file the decoder then refuses.
        onRestore = { openDocument.launch(JSON_MIME_TYPES) },
        onConfirm = {
            val confirmed = prompt
            if (confirmed != null) {
                prompt = null
                if (service != null) {
                    scope.launch {
                        val applied = service.restore(confirmed.backup)
                        onMessage(LibraryBackupMessage.Restored(applied))
                    }
                }
            }
        },
        onDismiss = { prompt = null },
    )
}

/** The one sentence a [LibraryBackupMessage] becomes. Plurals are why this needs the resources. */
internal fun LibraryBackupMessage.text(context: Context): String {
    val resources = context.resources
    return when (this) {
        LibraryBackupMessage.Exported -> resources.getString(R.string.library_backup_export_done)
        LibraryBackupMessage.ExportFailed -> resources.getString(R.string.library_backup_export_failed)
        LibraryBackupMessage.ReadFailed -> resources.getString(R.string.library_backup_read_failed)
        is LibraryBackupMessage.Rejected -> resources.getString(
            when (reason) {
                BackupRejection.UNKNOWN_FORMAT -> R.string.library_backup_rejected_format
                BackupRejection.UNKNOWN_VERSION -> R.string.library_backup_rejected_version
                BackupRejection.MALFORMED -> R.string.library_backup_rejected_malformed
            },
        )
        is LibraryBackupMessage.Restored -> buildString {
            append(
                resources.getQuantityString(
                    R.plurals.library_backup_restored,
                    plan.loadedRecordCount,
                    plan.loadedRecordCount,
                ),
            )
            // The skipped entries are a report, not a failure: their book is simply not in this library.
            if (plan.skippedCount > 0) {
                append('\n')
                append(
                    resources.getQuantityString(
                        R.plurals.library_backup_restore_skipped,
                        plan.skippedCount,
                        plan.skippedCount,
                    ),
                )
            }
        }
    }
}

/**
 * Writes the export to the document the user picked.
 *
 * WHY `"wt"`: truncate. Opening an existing document without it leaves whatever the file had after the new
 * JSON, which would turn a valid export into a file with trailing garbage the strict decoder refuses.
 *
 * @return false when the provider refused the write, so the user hears about it instead of assuming a backup
 * exists.
 */
private fun writeJson(context: Context, uri: Uri, json: String): Boolean = try {
    context.contentResolver.openOutputStream(uri, "wt")?.use { stream ->
        stream.write(json.toByteArray(Charsets.UTF_8))
    } != null
} catch (_: Exception) {
    false
}

/** Reads the picked document, or null when it cannot be read (a revoked grant, a provider error). */
private fun readText(context: Context, uri: Uri): String? = try {
    context.contentResolver.openInputStream(uri)?.use { stream ->
        stream.readBytes().toString(Charsets.UTF_8)
    }
} catch (_: Exception) {
    null
}

private const val JSON_MIME_TYPE = "application/json"

private val JSON_MIME_TYPES = arrayOf(JSON_MIME_TYPE, "text/plain")
