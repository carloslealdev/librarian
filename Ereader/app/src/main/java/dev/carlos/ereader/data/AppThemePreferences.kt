package dev.carlos.ereader.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * One DataStore per file per process — the delegate below guarantees that, so two [AppThemePreferences]
 * instances never fight over the same file.
 */
private val Context.appThemeDataStore by preferencesDataStore(name = APP_THEME_DATASTORE_NAME)

/** DataStore file name, exposed so tests/tools can point at the same store. */
internal const val APP_THEME_DATASTORE_NAME: String = "app_theme"

/**
 * Remembers the app-wide colour mode (M6/T12, spec S19: light / dark / system).
 *
 * WHY a store of its own instead of a new key inside [ReaderPreferences]: an app theme is a property of the
 * app, not of how a book is read, and `ReaderSettings` is the contract M4 verified for the *reader* (font,
 * margins, page theme, brightness...). Adding an app-level flag there would widen that snapshot — and every
 * recomposition that applies it — for a value the rendition never consumes. The shape, though, is
 * deliberately the same as [ReaderPreferences] and [FolderPreferences]: asynchronous, one key, emits on
 * every write so the root repaints without a restart.
 *
 * WHY a Flow and not a one-shot read: the picker writes while the app is running. A one-shot read would
 * apply the new theme on the next cold start — a setting that looks broken until you restart the app.
 */
class AppThemePreferences(context: Context) {

    private val appContext: Context = context.applicationContext

    /**
     * The current mode, emitting again on every write.
     *
     * A corrupt or unreadable file emits `emptyPreferences()` instead of throwing: this Flow is collected at
     * the app root, so an error escaping here is an app that cannot start. Losing the choice is recoverable
     * (pick it again).
     */
    val themeMode: Flow<ThemeMode> = appContext.appThemeDataStore.data
        .catch { cause ->
            if (cause is IOException) emit(emptyPreferences()) else throw cause
        }
        .map { preferences -> ThemeMode.fromStored(preferences[THEME_MODE_KEY]) }

    /** Stores the chosen mode as its enum [name][ThemeMode.name] — the value [ThemeMode.fromStored] reads. */
    suspend fun setThemeMode(mode: ThemeMode) {
        appContext.appThemeDataStore.edit { preferences ->
            preferences[THEME_MODE_KEY] = mode.name
        }
    }

    private companion object {
        // The ONE key of the app theme: the root reads it and the Settings picker writes it, and no
        // second key (an `epub_theme_mode` copy, a per-screen override) may ever split the choice.
        val THEME_MODE_KEY = stringPreferencesKey("theme_mode")
    }
}
