package dev.carlos.ereader.ui.library

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.carlos.ereader.EreaderApplication
import dev.carlos.ereader.R
import dev.carlos.ereader.data.DeleteBookResult
import dev.carlos.ereader.model.Book
import kotlinx.coroutines.launch

/**
 * Deleting a book from the library (M6/T15, S14 "data cleanup"): the question, the answer, and the sentence
 * that follows.
 *
 * WHY the decision logic lives here and not in `LibraryScreen.kt`: the screen composes pixels, and deleting a
 * file is the one irreversible action the library offers. `LibrarySortFilter.kt` and `LibrarySearch.kt` keep
 * their rules out of the screen for the same reason — a rule in its own file is a rule a JVM test can hold.
 * What is left in the screen is one menu entry, one dialog and two callbacks.
 *
 * WHY the label is "Delete book" and not "Remove from shelf" (S14): the action deletes the document from the
 * user's device, its row, its bookmarks, its annotations and its cover (`BookRepository.deleteBook`). A label
 * implying the book merely leaves the library would be a lie about a destructive act. The dialog therefore
 * says what happens and that it cannot be undone (`strings.xml`, pinned by `LibraryDeleteBookContractTest`).
 *
 * WHY a confirmation at all: a long-press menu is one mistyped tap away from the entry, and the data layer
 * cannot undo a deleted file. The question is the only place in the whole path where the user can stop.
 */

/**
 * The delete question the library is asking: the book waiting for an answer, or null when nothing is asked.
 *
 * The two transitions are pure values, and that is the point:
 *  - [forBook] cannot delete anything (it has no repository, no callback and no suspend point), which is
 *    what "choosing the entry never mutates anything by itself" means in code;
 *  - [closed] restores exactly the state the screen had before the question was asked, so cancelling leaves
 *    nothing behind that could still act.
 */
internal data class LibraryDeleteRequest(val book: Book? = null) {

    /** Whether the confirmation is up. The screen composes the dialog only while this is true. */
    val isOpen: Boolean get() = book != null

    /** Asks the question about [book]. Deletes nothing: the answer is the next transition. */
    fun forBook(book: Book): LibraryDeleteRequest = LibraryDeleteRequest(book = book)

    /** Closes the question without acting. Cancelling and confirming both end here. */
    fun closed(): LibraryDeleteRequest = LibraryDeleteRequest()
}

/**
 * What the library has to tell the user after a delete that did **not** happen.
 *
 * Only a failure is worth a message: a delete that worked makes the card disappear, which says everything.
 * The two failure results of [DeleteBookResult] (`FileNotDeleted`, `StorageFailed`) both become this one
 * value, because the sentence the user needs is the same in both cases — the book is still in the library —
 * and the difference between them (which half of the delete refused) is a diagnostic, not a user decision.
 *
 * [bookTitle] travels with the message instead of being read from the library state: the card may already be
 * gone from a rescan by the time the snackbar is shown, and a message about "the book" with no name would
 * leave the user guessing which one survived.
 *
 * WHY no `reason` field: the data layer's reason names a SAF URI or an exception message, which the user
 * cannot act on, and putting it in a snackbar would bury the one sentence that matters. It is DELIBERATELY
 * DISCARDED rather than logged: this UI has no logging path, and the repository's write-failure sink covers
 * positional writes, not deletions. If a reason is ever needed for diagnosis, it has to be logged where the
 * whole path is JVM-observable, not claimed here.
 */
internal data class LibraryDeleteFailure(val bookTitle: String)

/**
 * Turns the data layer's answer into what the library says about it, or null when there is nothing to say.
 *
 * The mapping is the rule S14's UI half rests on: `Deleted` is silent; every other result is a "the book was
 * NOT deleted" message. Treating `StorageFailed` as a success would be the worst of the three, because its
 * file is gone while its row is still on screen — a rescan would then look like a book reappearing.
 */
internal fun DeleteBookResult.failureFor(book: Book): LibraryDeleteFailure? = when (this) {
    DeleteBookResult.Deleted -> null
    is DeleteBookResult.FileNotDeleted -> LibraryDeleteFailure(bookTitle = book.title)
    is DeleteBookResult.StorageFailed -> LibraryDeleteFailure(bookTitle = book.title)
}

/**
 * What confirming the dialog does, exactly: delete the book the question named, then report a failure if the
 * book was **not** deleted.
 *
 * [delete] is a parameter (not the repository itself) so the rule is testable with a fake, and so this file
 * never sees a `BookRepository`. The caller closes the question before awaiting this, so the dialog is gone
 * while the file is being deleted — an answer that left a dialog on screen would look like it had not been
 * accepted.
 */
internal suspend fun confirmDelete(
    book: Book,
    delete: suspend (Book) -> DeleteBookResult,
    onFailure: (LibraryDeleteFailure) -> Unit,
) {
    delete(book).failureFor(book)?.let(onFailure)
}

/** The library's delete entry points, resolved once for the screen (see [rememberLibraryDeleteBook]). */
internal class LibraryDeleteActions(
    /** The book waiting for confirmation, or a closed request when nothing is asked. */
    val request: LibraryDeleteRequest,
    /** The menu entry: asks the question, deletes nothing. */
    val onDeleteRequested: (Book) -> Unit,
    /** The dialog's destructive button: deletes the book the question named. */
    val onConfirm: () -> Unit,
    /** The dialog's cancel (and its outside tap / back press): forgets the question. */
    val onCancel: () -> Unit,
)

/**
 * The delete glue (M6/T15, S14), resolved from the process graph the way the status writer and the backup
 * flow are: the library screen is built from a state snapshot, so it resolves the container itself instead of
 * taking a second repository through navigation. Exactly one `BookRepository` stays in the process.
 *
 * WHY the question is `remember` and not `rememberSaveable`: it holds a [Book], and a rotation that drops it
 * only forgets a question — it never deletes anything and it never leaves a delete half-answered. Remembering
 * it would need a saver for a model that is not a primitive, for no gain.
 *
 * [onFailure] receives a value, not a built string: the screen decides *how* to say it (a snackbar), this file
 * decides *what happened*. Same split as `LibraryBackupActions`.
 */
@Composable
internal fun rememberLibraryDeleteBook(onFailure: (LibraryDeleteFailure) -> Unit): LibraryDeleteActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The app's single repository (one write queue). A @Preview has no application graph, and the flow then
    // simply does nothing — a preview that shows the cards must not crash while rendering them.
    val repository = remember(context.applicationContext) {
        (context.applicationContext as? EreaderApplication)?.appContainer?.bookRepository
    }
    var request by remember { mutableStateOf(LibraryDeleteRequest()) }

    return LibraryDeleteActions(
        request = request,
        onDeleteRequested = { book -> request = request.forBook(book) },
        onConfirm = {
            val book = request.book
            // Close first: the dialog must not stay up while a file is being deleted, and confirming is the
            // user's answer whatever the outcome turns out to be.
            request = request.closed()
            if (book != null && repository != null) {
                scope.launch {
                    confirmDelete(book = book, delete = repository::deleteBook, onFailure = onFailure)
                }
            }
        },
        onCancel = { request = request.closed() },
    )
}

/** The one sentence a [LibraryDeleteFailure] becomes (the snackbar text). */
internal fun LibraryDeleteFailure.text(context: Context): String =
    context.resources.getString(R.string.library_delete_failed, bookTitle)
