package dev.carlos.ereader.ui.library

import dev.carlos.ereader.data.DeleteBookResult
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules of "Delete book" (M6/T15, S14), tested without Compose: the screen composes pixels, so every
 * decision that can be wrong lives in `LibraryDeleteBook.kt` and is pinned here.
 *
 * WHAT the four rules are, and why each one is worth its own test:
 *  - choosing the entry opens a **question** that names the book and deletes nothing — a menu entry that
 *    deleted on the first tap would destroy a file on a stray long-press;
 *  - confirming deletes **exactly** the book the question named, once;
 *  - cancelling deletes nothing and leaves the library exactly as it was;
 *  - only [DeleteBookResult.Deleted] is silent: the two failure results close the question and report that
 *    the book was NOT deleted, because a snackbar that says nothing while the book is still there reads as
 *    success, and the user would stop looking for their book.
 *
 * The repository's own contract (file first, then the three tables, then the cover prune) is pinned by
 * `dev.carlos.ereader.data.BookRepositoryDeleteBookTest`; the UI wiring is pinned by
 * `LibraryDeleteBookContractTest`.
 */
class LibraryDeleteBookTest {

    private val dune = Book(
        id = "book-1",
        uri = "content://books/dune.epub",
        title = "Dune",
        author = "Frank Herbert",
        language = "en",
        format = BookFormat.EPUB,
        fileSizeLabel = "1.2 MB",
    )

    @Test
    fun `choosing the entry opens a confirmation that names the book and deletes nothing`() {
        val request = LibraryDeleteRequest().forBook(dune)

        // The whole effect of the menu entry: a value that says "this book is waiting for an answer".
        // The transition takes a Book and returns a request — it has no repository, no callback and no
        // suspend point, so it cannot delete anything even by accident.
        assertTrue("the confirmation must be open", request.isOpen)
        assertEquals("the confirmation must name the book it asks about", "Dune", request.book?.title)
        assertEquals(
            "opening the confirmation must be a pure value, not a side effect",
            LibraryDeleteRequest(book = dune),
            request,
        )
    }

    @Test
    fun `confirming deletes exactly the book the confirmation named`() = runBlocking {
        val deleted = mutableListOf<Book>()
        val other = dune.copy(id = "book-2", title = "Messiah")

        confirmDelete(
            book = dune,
            delete = { book ->
                deleted += book
                DeleteBookResult.Deleted
            },
            onFailure = { fail("a deleted book must not report a failure") },
        )

        assertEquals("the confirmation must delete the book it named, exactly once", listOf(dune), deleted)
        assertFalse("no other book may be touched", other in deleted)
    }

    @Test
    fun `cancelling the confirmation deletes nothing and leaves no request behind`() {
        val request = LibraryDeleteRequest().forBook(dune)

        val cancelled = request.closed()

        // Cancelling is the same value transition as "no question was ever asked": there is nothing left in
        // the screen that could still delete this book, and the transition has no way to reach the
        // repository (see `LibraryDeleteBookContractTest`, which pins the callback that calls it).
        assertEquals("cancelling must restore the library's own state", LibraryDeleteRequest(), cancelled)
        assertFalse("the confirmation must be closed", cancelled.isOpen)
        assertNull("no book may stay pending", cancelled.book)
    }

    @Test
    fun `a deleted book reports no message`() {
        assertNull("a successful delete needs no snackbar", DeleteBookResult.Deleted.failureFor(dune))
    }

    @Test
    fun `a file that could not be deleted reports that the book was NOT deleted`() = runBlocking {
        var reported: LibraryDeleteFailure? = null

        confirmDelete(
            book = dune,
            delete = { DeleteBookResult.FileNotDeleted("the provider refused the delete") },
            onFailure = { reported = it },
        )

        assertEquals(
            "the message must name the book that is still in the library",
            LibraryDeleteFailure(bookTitle = "Dune"),
            reported,
        )
        // The library was left untouched by the repository, so the sentence is the truth: the book is here.
        assertTrue("the failure carries the title the snackbar shows", reported?.bookTitle == "Dune")
    }

    @Test
    fun `a storage failure also reports that the book was NOT deleted`() = runBlocking {
        var reported: LibraryDeleteFailure? = null

        confirmDelete(
            book = dune,
            delete = { DeleteBookResult.StorageFailed("the database rejected the delete") },
            onFailure = { reported = it },
        )

        assertEquals(
            "both failure results must close the question with the same honest sentence",
            LibraryDeleteFailure(bookTitle = "Dune"),
            reported,
        )
    }

    /** Local `fail` so the success path reads as an assertion instead of a silent no-op. */
    private fun fail(message: String): Nothing = throw AssertionError(message)
}
