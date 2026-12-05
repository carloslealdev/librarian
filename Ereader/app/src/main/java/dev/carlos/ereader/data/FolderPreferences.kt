package dev.carlos.ereader.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * One DataStore per file per process — the delegate below guarantees that, so two
 * FolderPreferences instances never fight over the same file.
 */
private val Context.folderDataStore by preferencesDataStore(name = FOLDER_DATASTORE_NAME)

/** DataStore file name, exposed so tests/tools can point at the same store. */
internal const val FOLDER_DATASTORE_NAME: String = "folder_settings"

/**
 * Remembers the single folder the user granted (S1 / PRD R1).
 *
 * Why DataStore and not Room or SharedPreferences:
 *  - it is one URI, not a table; a Room table for one row would be overkill;
 *  - DataStore is asynchronous and emits changes as a Flow, so the UI can react when the user
 *    picks a different folder — SharedPreferences only offers blocking reads and listeners;
 *  - it is the modern replacement Google recommends for SharedPreferences.
 *
 * Note that this class stores the *choice*. The permission itself is held by the system, which
 * is what [persistReadPermission] makes survive a reboot.
 */
class FolderPreferences(context: Context) {

    private val appContext: Context = context.applicationContext

    /**
     * The granted folder, or null while the user has not picked one yet.
     *
     * A corrupt/unreadable preferences file emits `emptyPreferences()` instead of crashing the
     * library screen: losing the folder choice is recoverable (pick it again), a crash is not.
     */
    val folderUri: Flow<Uri?> = appContext.folderDataStore.data
        .catch { cause ->
            if (cause is IOException) emit(emptyPreferences()) else throw cause
        }
        .map { preferences ->
            preferences[FOLDER_URI_KEY]
                ?.takeIf { it.isNotBlank() }
                ?.let(Uri::parse)
        }

    /** Called right after the picker returns, before the scan starts. */
    suspend fun setFolderUri(uri: Uri) {
        appContext.folderDataStore.edit { preferences ->
            preferences[FOLDER_URI_KEY] = uri.toString()
        }
    }

    companion object {
        private val FOLDER_URI_KEY = stringPreferencesKey("folder_uri")

        /**
         * Keeps the folder grant alive across app restarts (S1).
         *
         * Opening the document picker only grants a *temporary* read permission that dies with
         * the Activity. `takePersistableUriPermission` asks the system to remember it, which is
         * exactly what the SAF contract allows when the Intent carries
         * FLAG_GRANT_PERSISTABLE_URI_PERMISSION. Without this call the app would look empty after
         * every restart and force the user to pick the folder again.
         *
         * This is a binder call into the system (and it throws SecurityException when the grant
         * was not persistable), so it runs on the IO dispatcher and swallows that error: the
         * folder still works for this session, it just will not survive a restart.
         */
        suspend fun persistReadPermission(context: Context, uri: Uri) {
            withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                } catch (e: SecurityException) {
                    // Not a persistable grant (e.g. a provider that does not support it).
                }
            }
        }
    }
}
