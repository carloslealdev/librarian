package dev.carlos.ereader.ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for how "Delete book" is wired into the library (M6/T15, S14), plus the exact copy the action
 * ships with.
 *
 * WHAT is pinned: the rules are JVM-tested (`LibraryDeleteBookTest`) and the repository's delete contract is
 * tested against in-memory fakes (`dev.carlos.ereader.data.BookRepositoryDeleteBookTest`). What no JVM test
 * can see is the *seam*: a menu entry offered in only one of the two card layouts, an entry that deletes
 * instead of asking, a confirmation that stays composed (or invisible) after its answer, a confirm button
 * wired to something other than the repository's `deleteBook`, or a cancel button that carries a delete
 * path. Compose UI tests need a device, so the wiring is pinned from the source text — the pattern
 * `LibraryReadingStatusContractTest` and `LibrarySortFilterContractTest` already use.
 *
 * The copy is pinned here too, on purpose: the label is "Delete book" and NOT "Remove from shelf", because
 * the action deletes the file from the user's device and a label implying the book merely leaves the shelf
 * would be a lie. A rename to softer words is exactly the kind of drift a suite should catch.
 */
class LibraryDeleteBookContractTest {

    private fun source(relativePath: String): String {
        val file = File("src/main/java/dev/carlos/ereader/ui/library/$relativePath")
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private fun strings(): String {
        val file = File("src/main/res/values/strings.xml")
        assertTrue("strings not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    /** The value of one `<string name="...">` entry, so the assertions read as copy, not as XML. */
    private fun stringValue(name: String): String {
        val match = Regex("<string name=\"$name\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            .find(strings())
        assertTrue("missing string resource: $name", match != null)
        return match!!.groupValues[1]
    }

    private fun String.count(needle: String): Int = windowed(needle.length).count { it == needle }

    @Test
    fun `both card layouts offer the delete entry from the shared long-press menu`() {
        val screen = source("LibraryScreen.kt")

        // One entry, defined once inside the ONE menu both layouts render: a second copy in the grid and the
        // list could drift into deleting different things.
        assertEquals(
            "the delete entry must be labelled exactly once",
            1,
            screen.count("R.string.library_delete_book)"),
        )
        assertTrue(
            "the menu must be defined once",
            screen.count("private fun BookStatusMenu(") == 1,
        )
        assertEquals(
            "both card layouts must render the shared menu",
            3,
            screen.count("BookStatusMenu("),
        )
        assertTrue(
            "the delete entry must live inside the shared long-press menu",
            screen.indexOf("R.string.library_delete_book") > screen.indexOf("private fun BookStatusMenu("),
        )
        assertEquals(
            "both layouts must hand the menu its delete callback",
            2,
            screen.count("onDeleteSelected = onDeleteRequested"),
        )
    }

    @Test
    fun `choosing the entry only opens the confirmation`() {
        val screen = source("LibraryScreen.kt")
        val glue = source("LibraryDeleteBook.kt")

        // The entry closes its popup and asks for a confirmation — nothing else. The only place the
        // repository is reached is the confirm path pinned by the next test.
        assertEquals(
            "the entry must close the menu and then ask",
            1,
            screen.count("onClick = { onDeleteSelected(); onDismissRequest() },"),
        )
        assertTrue(
            "asking for a confirmation is a pure state transition",
            glue.contains("onDeleteRequested = { book -> request = request.forBook(book) }"),
        )
        assertEquals(
            "the repository may only be reached from the confirm path",
            1,
            glue.count("repository::deleteBook"),
        )
        assertTrue(
            "the delete call must sit inside the confirm callback",
            glue.indexOf("repository::deleteBook") > glue.indexOf("onConfirm = {"),
        )
    }

    @Test
    fun `the dialog is composed only while it is open`() {
        val screen = source("LibraryScreen.kt")

        assertEquals(
            "the dialog must be defined and composed, nothing more",
            2,
            screen.count("DeleteBookDialog("),
        )
        val gate = screen.indexOf("if (pendingDelete != null) {")
        assertTrue("the dialog must be gated on a pending delete", gate >= 0)
        assertTrue(
            "no dialog may exist while nothing is pending",
            gate < screen.indexOf("DeleteBookDialog("),
        )
    }

    @Test
    fun `confirm goes to the repository and cancel only closes`() {
        val screen = source("LibraryScreen.kt")
        val glue = source("LibraryDeleteBook.kt")

        assertEquals(
            "the dialog's confirm must be the confirm path",
            1,
            screen.count("onConfirm = delete.onConfirm,"),
        )
        assertEquals(
            "the dialog's cancel must be the cancel path",
            1,
            screen.count("onDismiss = delete.onCancel,"),
        )
        assertTrue(
            "the confirm path must call the data layer's deleteBook through BookRepository",
            glue.contains("confirmDelete(") && glue.count("confirmDelete(") == 2,
        )
        assertTrue(
            "cancelling must only close the request",
            glue.contains("onCancel = { request = request.closed() },"),
        )
        // The failure sentence reuses the screen's snackbar host rather than inventing a second surface.
        assertTrue(
            "the screen must have a snackbar host for the failure message",
            screen.contains("snackbarHost = { SnackbarHost(snackbarHostState) },"),
        )
        assertTrue(
            "the failure must be reported through that host",
            screen.contains("snackbarHostState.showSnackbar(failure.text(context))"),
        )
    }

    @Test
    fun `the label says the book is deleted, never that it leaves the shelf`() {
        assertEquals("the menu entry must read exactly \"Delete book\"", "Delete book", stringValue("library_delete_book"))
        assertEquals("the dialog title must name the action too", "Delete book", stringValue("library_delete_title"))
        // Every string VALUE, not the file text: the comments around these keys deliberately quote the
        // rejected wording ("Remove from shelf") to record why it was rejected, and that quote must stay.
        //
        // M9/T4 honest update: the rule used to flag the bare word "shelf" in any string value, which was
        // exact while no feature was called a shelf. The Bookshelves section legitimately names shelves in
        // its own copy ("New shelf", "Rename shelf", "Delete shelf", "No books on this shelf yet."), so
        // the tripwire now looks for the claim it was written against — a book being *removed from* or
        // *leaving* a shelf — which is what would soften this app's book deletion into a lie.
        val soft = Regex("<string name=\"([^\"]+)\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            .findAll(strings())
            .filter { FORBIDS_A_BOOK_LEAVING_A_SHELF.containsMatchIn(it.groupValues[2]) }
            .map { it.groupValues[1] }
            .toList()
        assertEquals("no string may claim the book merely leaves the shelf", emptyList<String>(), soft)
    }

    /** The wording that would describe deleting a book as a shelf removal (M6/T15's rejected copy). */
    private val FORBIDS_A_BOOK_LEAVING_A_SHELF = Regex(
        "(?i)remove[d]? from (the )?shelf|leaves? (the |a )?shelf|left (the )?shelf|off the shelf",
    )

    @Test
    fun `the dialog says what happens and that it cannot be undone`() {
        val message = stringValue("library_delete_message")

        assertTrue("the dialog must name the book it deletes", message.contains("%1\$s"))
        assertTrue("the dialog must say the file goes from the device: $message", message.contains("device"))
        assertTrue("the dialog must warn that it cannot be undone: $message", message.contains("cannot be undone"))
        assertEquals("the destructive button reads \"Delete\"", "Delete", stringValue("library_delete_confirm"))
        assertEquals("the cancel button reads \"Cancel\"", "Cancel", stringValue("library_delete_cancel"))
    }

    @Test
    fun `the long-press label describes the whole menu, not one of its entries`() {
        val screen = source("LibraryScreen.kt")

        // M6/T15 REPLACED the old label on purpose: `library_reading_status_change` ("Change reading
        // status") was the truth while the menu held statuses only. It now also deletes the file, so a
        // TalkBack label naming one entry would mis-describe the other. Nothing else pinned that key.
        assertEquals(
            "both card layouts must describe the menu with the same label",
            2,
            screen.count("onLongClickLabel = stringResource(R.string.library_book_actions)"),
        )
        assertFalse(
            "the long-press label must not claim the menu only changes the status",
            screen.contains("R.string.library_reading_status_change"),
        )
        assertEquals("Book actions", stringValue("library_book_actions"))
    }
}
