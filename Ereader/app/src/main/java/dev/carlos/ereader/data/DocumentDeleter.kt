package dev.carlos.ereader.data

/**
 * Deletes the *file* of a book through its SAF document URI (M6/T15, S14).
 *
 * WHY an interface with one method instead of calling `DocumentsContract` from the repository: the repository
 * is JVM-tested, and the Android document provider is not available there. This seam keeps the decision
 * ("delete the document before touching the database") testable while the platform call stays in
 * [dev.carlos.ereader.data.scan.SafeDocumentDeleter].
 *
 * Contract: **true means the document no longer exists** — either it was deleted now, or it was already gone
 * (deleted from another app, folder removed). That "already gone counts as success" rule is what keeps a user
 * from being stuck with an undeletable library entry for a file that is not there any more. false means the
 * document is still there (no grant, read-only provider, provider failure).
 */
fun interface DocumentDeleter {

    /**
     * Deletes the document behind [uri].
     *
     * @return true when the document no longer exists after this call, false when it is still there.
     */
    suspend fun delete(uri: String): Boolean
}
