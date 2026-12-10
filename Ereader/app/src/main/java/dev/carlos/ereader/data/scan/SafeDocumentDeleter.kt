package dev.carlos.ereader.data.scan

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import dev.carlos.ereader.data.DocumentDeleter
import java.io.FileNotFoundException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The production [DocumentDeleter] (M6/T15, S14): `DocumentsContract.deleteDocument` on a SAF URI.
 *
 * **Android-only, and deliberately not JVM-tested**: it needs a real `ContentResolver` and a real document
 * provider, so a JVM test could only assert what a mock was told. The decision it implements — delete the file
 * before deleting any row (see [dev.carlos.ereader.data.BookRepository.deleteBook]) — is pinned by a JVM test
 * with a fake [DocumentDeleter], and this class stays a thin mapping of three platform outcomes:
 *  - the document was deleted → true;
 *  - the document is already gone ([FileNotFoundException]) → **true**: the caller's question is "does it still
 *    exist", and a book whose file vanished from the folder must be deletable from the library;
 *  - anything else (a [SecurityException] on a revoked grant, a provider `RuntimeException`) → **false**: the
 *    file is still there, so the caller must not remove the row.
 *
 * WHY the provider call runs on [ioDispatcher]: `deleteDocument` crosses into another process (and possibly the
 * network, for a cloud provider), which must never happen on the main thread.
 */
class SafeDocumentDeleter(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DocumentDeleter {

    /**
     * Application context only: `ContentResolver` is process-wide, and a deleter that outlives an Activity must
     * not hold one.
     */
    private val contentResolver: ContentResolver = context.applicationContext.contentResolver

    override suspend fun delete(uri: String): Boolean = withContext(ioDispatcher) {
        try {
            DocumentsContract.deleteDocument(contentResolver, Uri.parse(uri))
        } catch (alreadyGone: FileNotFoundException) {
            true
        } catch (refused: SecurityException) {
            // The persisted grant was revoked (folder removed, permission reset) or the provider forbids it.
            false
        } catch (failure: RuntimeException) {
            // A provider that throws instead of returning an error (documented SAF behaviour).
            false
        }
    }
}
