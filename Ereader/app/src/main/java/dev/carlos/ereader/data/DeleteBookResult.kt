package dev.carlos.ereader.data

/**
 * What happened when the user deleted a book (M6/T15, S14).
 *
 * WHY a result type and not a boolean or a thrown exception: deleting a book is irreversible and has exactly
 * three outcomes the UI must tell apart (the second unit renders them):
 *  - [Deleted] — the document, the row, the bookmarks, the annotations and the cover are gone;
 *  - [FileNotDeleted] — the document is still in the folder, so **nothing** stored was touched. This is not an
 *    error in the app: a revoked SAF grant or a read-only provider can refuse the delete, and the honest answer
 *    is "the book is still there", not "deleted" with a library that emptied itself while the file stayed;
 *  - [StorageFailed] — the document is gone but the library could not be updated.
 *
 * WHY [reason] is a plain diagnostic string and not a resource id: this layer has no `Context` and no strings
 * (the UI slice owns the user-facing text, and the project keeps English strings in `strings.xml`). The reason
 * is what a log line or a snackbar detail can quote without a second mapping table.
 */
sealed interface DeleteBookResult {

    /** The book is gone from the folder and from the library: row, bookmarks, annotations and cover. */
    data object Deleted : DeleteBookResult

    /**
     * The document could not be deleted, so the library was left exactly as it was.
     *
     * The book keeps its row, its bookmarks, its annotations, its reading position and its cover, because
     * deleting any of them would make the next rescan resurrect the book with its history erased.
     */
    data class FileNotDeleted(val reason: String) : DeleteBookResult

    /**
     * The document was deleted but the stored rows could not be (a database failure).
     *
     * The row is still in the library while its file is gone, which a later rescan reconciles — this is the
     * price of the load-bearing order (file first) and the safer half of the two: the alternative is a row that
     * is gone while the file stays, which the rescan would undo while the reading state was already lost.
     */
    data class StorageFailed(val reason: String) : DeleteBookResult
}
