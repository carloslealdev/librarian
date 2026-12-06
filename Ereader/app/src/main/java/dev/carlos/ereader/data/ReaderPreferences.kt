package dev.carlos.ereader.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * One DataStore per file per process — the delegate below guarantees that, so two [ReaderPreferences]
 * instances never fight over the same file.
 */
private val Context.readerDataStore by preferencesDataStore(name = READER_DATASTORE_NAME)

/** DataStore file name, exposed so tests/tools can point at the same store. */
internal const val READER_DATASTORE_NAME: String = "reader_settings"

/**
 * Remembers the reading settings shared by *all* books (M4/T5, spec S3/R14).
 *
 * Why global and not per book: R14 describes how the user reads, not what they are reading. Adjusting the
 * font size once must apply to the next book too, or the user redoes the same work on every file.
 * Per-book positions, the other half of the reading state, stay in Room (M4/T3) — the split repeats
 * M3/L4's reasoning: *where I am* is per book, *how I read* is per reader.
 *
 * Why DataStore and not Room or SharedPreferences: it mirrors [FolderPreferences] — asynchronous, emits
 * changes as a `Flow` (so a settings change re-styles the open book without reopening it), and it is the
 * modern replacement for SharedPreferences. A Room table with a single row would be overkill, and every
 * cosmetic setting would then need a migration.
 *
 * Every value that comes out is validated by [ReaderSettings.fromStored]; every value that goes in is
 * normalized by the same [ReaderSettingRange]/[ReaderBrightness] rules, so a setter can never write
 * something the reader would refuse to display.
 */
class ReaderPreferences(context: Context) {

    private val appContext: Context = context.applicationContext

    /**
     * The current settings, emitting again on every write.
     *
     * A corrupt or unreadable file emits `emptyPreferences()` instead of throwing: losing the settings is
     * recoverable (they fall back to the defaults), a reader that crashes on open is not.
     */
    val settings: Flow<ReaderSettings> = appContext.readerDataStore.data
        .catch { cause ->
            if (cause is IOException) emit(emptyPreferences()) else throw cause
        }
        .map { preferences ->
            ReaderSettings.fromStored(
                fontSizeSp = preferences[FONT_SIZE_KEY],
                fontFamily = preferences[FONT_FAMILY_KEY],
                lineHeight = preferences[LINE_HEIGHT_KEY],
                marginsDp = preferences[MARGINS_KEY],
                theme = preferences[THEME_KEY],
                brightness = preferences[BRIGHTNESS_KEY],
                isScroll = preferences[SCROLL_KEY],
            )
        }

    suspend fun setFontSize(fontSizeSp: Float) {
        appContext.readerDataStore.edit { preferences ->
            preferences[FONT_SIZE_KEY] = ReaderSettings.FONT_SIZE.snap(fontSizeSp)
        }
    }

    suspend fun setFontFamily(fontFamily: ReaderFontFamily) {
        appContext.readerDataStore.edit { preferences ->
            preferences[FONT_FAMILY_KEY] = fontFamily.name
        }
    }

    suspend fun setLineHeight(lineHeight: Float) {
        appContext.readerDataStore.edit { preferences ->
            preferences[LINE_HEIGHT_KEY] = ReaderSettings.LINE_HEIGHT.snap(lineHeight)
        }
    }

    suspend fun setMargins(marginsDp: Float) {
        appContext.readerDataStore.edit { preferences ->
            preferences[MARGINS_KEY] = ReaderSettings.MARGINS.snap(marginsDp)
        }
    }

    suspend fun setTheme(theme: ReaderTheme) {
        appContext.readerDataStore.edit { preferences ->
            preferences[THEME_KEY] = theme.name
        }
    }

    /** Stores the brightness, keeping the follow-system sentinel intact (see [ReaderBrightness]). */
    suspend fun setBrightness(brightness: Float) {
        appContext.readerDataStore.edit { preferences ->
            preferences[BRIGHTNESS_KEY] = ReaderBrightness.sanitize(brightness)
        }
    }

    /** S1: the paginated/scroll choice is a preference of the reader, so it survives a cold start. */
    suspend fun setScroll(isScroll: Boolean) {
        appContext.readerDataStore.edit { preferences ->
            preferences[SCROLL_KEY] = isScroll
        }
    }

    private companion object {
        // WHY there is no stored-value version bump for the font size or the margins:
        // the numbers in this file carry the same *user-facing* meaning they always did — an sp size the
        // sheet prints and a dp gutter. Only the conversion to Readium's units was wrong (T5 forwarded
        // 16 as a 16x zoom and a 480 dp margin), and that conversion now lives at the engine boundary
        // (see EpubReadiumPreferences). A key version would discard a genuine choice: someone who
        // dragged the slider to 20 sp to cope with the bug keeps 20 sp, which is now 1.25x instead of a
        // 20x zoom.
        val FONT_SIZE_KEY = floatPreferencesKey("font_size")
        val FONT_FAMILY_KEY = stringPreferencesKey("font_family")
        val LINE_HEIGHT_KEY = floatPreferencesKey("line_height")
        val MARGINS_KEY = floatPreferencesKey("margins")
        val THEME_KEY = stringPreferencesKey("theme")
        val BRIGHTNESS_KEY = floatPreferencesKey("brightness")
        val SCROLL_KEY = booleanPreferencesKey("scroll")
    }
}
