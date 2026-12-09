package dev.carlos.ereader.ui.reader.epub

import android.content.Context
import android.content.Intent

/**
 * The Android half of S10's "share-intent text export" (M6/T10c): the text produced by
 * [EpubAnnotationExport.shareText] goes out as a plain-text ACTION_SEND wrapped in the platform chooser,
 * so the user picks the destination (notes app, mail, messaging) and nothing else in the app learns
 * about sharing.
 *
 * Intent is an Android class a JVM unit test cannot exercise, so this file stays tiny on purpose and its
 * shape is pinned by [EpubAnnotationExportWiringContractTest].
 */
internal fun shareAnnotationExport(context: Context, title: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, title))
}
