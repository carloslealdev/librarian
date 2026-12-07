package dev.carlos.ereader.ui.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.carlos.ereader.EreaderApplication
import dev.carlos.ereader.data.ReaderPreferences

/**
 * The app's single [ReaderPreferences], resolved from the process-wide graph (M6/T5 hoist).
 *
 * WHY this is one shared helper instead of the private copies each reader surface used to carry (the
 * EPUB reader and the anti-spoiler filter had one each, and the PDF reader needed a third): one
 * `preferencesDataStore` delegate means one file per process, so every surface *must* resolve the same
 * instance — a second [ReaderPreferences] around the same file would be a second reader of it. One
 * helper makes "the same store" a property of the code instead of a coincidence of copy-paste.
 *
 * The lookup itself is unchanged from those copies: [EreaderApplication]'s container, remembered on the
 * application context so a recomposition (or a theme change) never builds a new store.
 */
@Composable
internal fun rememberReaderPreferences(): ReaderPreferences {
    val context = LocalContext.current
    return remember(context.applicationContext) {
        (context.applicationContext as EreaderApplication).appContainer.readerPreferences
    }
}
