package dev.carlos.ereader.ui.library

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.carlos.ereader.R
import dev.carlos.ereader.bookRepository
import dev.carlos.ereader.resetLibraryState
import dev.carlos.ereader.seedAnnotation
import dev.carlos.ereader.seedBookmark
import dev.carlos.ereader.seededBook
import dev.carlos.ereader.showLibrary
import dev.carlos.ereader.storedBooks
import dev.carlos.ereader.storedTitles
import dev.carlos.ereader.testContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The delete flow, end to end, on a real device runtime (M6/T18; proves T15's user-facing half, S14).
 *
 * WHAT no JVM test can see, and this one can: the *whole* path — a long press on a card the library drew from
 * a real Room row, the menu entry, the confirmation dialog, and the repository's answer for a document that the
 * platform refuses to delete. The JVM tests around T15 pin the rules (`LibraryDeleteBookTest`), the copy
 * (`LibraryDeleteBookContractTest`) and the repository's order with a fake deleter
 * (`BookRepositoryDeleteBookTest`); what they cannot pin is that the screen, the application graph and
 * Android's `ContentResolver` agree at runtime.
 *
 * The seeded book's `uri` points at a `.invalid` authority on purpose: `DocumentsContract.deleteDocument`
 * throws `IllegalArgumentException` for an authority no provider owns, `SafeDocumentDeleter` maps that to
 * "the file is still there" (`false`), and `BookRepository.deleteBook` must then answer `FileNotDeleted` and
 * touch NOTHING. That is the safety rule of S14 — delete the file first, or delete no row at all — proven
 * from the UI down, on a device, instead of asserted against a fake.
 *
 * Every assertion here can fail: the library could render the card with no menu, the dialog with no book name,
 * cancel could leave a delete pending, and the refused delete could remove the row (which is exactly the bug
 * the order in `BookRepository.deleteBook` exists to prevent).
 */
@RunWith(AndroidJUnit4::class)
class LibraryDeleteFlowDeviceTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context get() = testContext()

    @Before
    fun emptyTheLibrary() {
        resetLibraryState()
    }

    @After
    fun leaveTheLibraryEmpty() {
        resetLibraryState()
    }

    /** A long press is the entry point S9/T15 gave the card, so the tests press it like a finger would. */
    private fun longPressCard(title: String) {
        composeRule.onNodeWithText(title).performTouchInput { longClick() }
    }

    /**
     * Waits until the library has drawn [title].
     *
     * The screen starts from an empty state and the books arrive from Room's own executor, so the first
     * assertion after `setContent` has to synchronise on the emission instead of assuming it already happened
     * (a sleep would be a guess; this waits for the node).
     */
    private fun awaitCard(title: String) {
        composeRule.waitUntil(timeoutMillis = 20_000) {
            composeRule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Rows of a child table, read fresh from the database (not from anything the screen kept). */
    private fun bookmarkCount(bookId: String): Int = runBlocking {
        withTimeout(10_000) { bookRepository.observeBookmarks(bookId).first().size }
    }

    private fun annotationCount(bookId: String): Int = runBlocking {
        withTimeout(10_000) { bookRepository.observeAnnotations(bookId).first().size }
    }

    /**
     * THE test: only a confirmed answer can delete, and the answer "the file could not be deleted" leaves the
     * library untouched.
     */
    // WHAT the name has to spell out, because the assertions below read as steps: this is the one test that
    // walks the whole flow — ask, cancel, ask again, confirm, and be told the delete did not happen.
    //
    // WHY no backticked name with spaces (the project's JVM style): this file is DEXed into the test APK, and
    // DEX versions below 040 reject a method name containing a space. The app's `minSdk` is 26, so instrumented
    // test methods must be plain identifiers — unlike the JVM tests, which never reach D8.
    @Test
    fun deleteFlowAsksFirstCancellingKeepsEverythingAndARefusedDeleteDeletesNothing() {
        runBlocking {
            bookRepository.replaceAll(
                listOf(
                    seededBook(
                        id = BOOK_ID,
                        title = TITLE,
                        // 100% and an opened day = S9 "Finished", which keeps this book OUT of the
                        // "Continue reading" card, so its title appears on the screen exactly once.
                        progressPercent = 100,
                        lastOpenedEpochDay = 7L,
                    ),
                ),
            )
            seedBookmark(BOOK_ID)
            seedAnnotation(BOOK_ID)
        }
        composeRule.showLibrary()

        // The seeded row reached the screen through the real Room flow: nothing below can pass vacuously.
        awaitCard(TITLE)

        // 1. The card's own long-press menu offers the destructive entry (S14's one way in).
        longPressCard(TITLE)
        val deleteEntry = context.getString(R.string.library_delete_book)
        composeRule.onNodeWithText(deleteEntry).assertExists()
        composeRule.onNodeWithText(deleteEntry).performClick()

        // 2. The confirmation names the book, says the file leaves the device, and says it cannot be undone.
        val message = context.getString(R.string.library_delete_message, TITLE)
        composeRule.onNodeWithText(message).assertExists()
        composeRule.onNodeWithText("deleted from your device", substring = true).assertExists()
        composeRule.onNodeWithText("cannot be undone", substring = true).assertExists()

        // 3. CANCEL: the question closes and absolutely nothing changed — row, reading position, bookmarks,
        //    annotations and the card are all still there.
        composeRule.onNodeWithText(context.getString(R.string.library_delete_cancel)).performClick()
        composeRule.onNodeWithText(message).assertDoesNotExist()
        composeRule.onNodeWithText(TITLE).assertExists()
        assertEquals(listOf(TITLE), storedTitles())
        assertEquals(100, storedBooks().single().progressPercent)
        assertEquals(1, bookmarkCount(BOOK_ID))
        assertEquals(1, annotationCount(BOOK_ID))

        // 4. Re-open and CONFIRM. The seeded document cannot be deleted by any provider on this device, so the
        //    data layer answers FileNotDeleted and the screen must say so ...
        longPressCard(TITLE)
        composeRule.onNodeWithText(deleteEntry).performClick()
        val confirm = context.getString(R.string.library_delete_confirm)
        composeRule.onNodeWithText(confirm).assertExists()
        composeRule.onNodeWithText(confirm).performClick()

        val failure = context.getString(R.string.library_delete_failed, TITLE)
        composeRule.waitUntil(timeoutMillis = 20_000) {
            composeRule.onAllNodesWithText(failure).fetchSemanticsNodes().isNotEmpty()
        }

        // 5. ... while NOTHING is deleted: the promise the repository's order makes ("file first, or no row").
        //    The card, the row, the reading position, the bookmark and the annotation all survive.
        composeRule.onNodeWithText(TITLE).assertExists()
        assertEquals(listOf(TITLE), storedTitles())
        assertEquals(100, storedBooks().single().progressPercent)
        assertEquals(7L, storedBooks().single().lastOpenedEpochDay)
        assertEquals(1, bookmarkCount(BOOK_ID))
        assertEquals(1, annotationCount(BOOK_ID))
    }

    /**
     * Requirement 2 in its own words: the confirmation is the ONLY way in.
     *
     * Opening the dialog must not mutate a single column — the question is a value, and the answer is what
     * deletes — and cancel must leave the screen in a state where nothing is still pending to act.
     */
    @Test
    fun openingTheConfirmationChangesNothingAndCancellingLeavesNoPendingAction() {
        runBlocking {
            bookRepository.replaceAll(
                listOf(seededBook(id = BOOK_ID, title = TITLE, progressPercent = 100, lastOpenedEpochDay = 7L)),
            )
        }
        composeRule.showLibrary()
        awaitCard(TITLE)

        val before = storedBooks()

        longPressCard(TITLE)
        val deleteEntry = context.getString(R.string.library_delete_book)
        composeRule.onNodeWithText(deleteEntry).performClick()
        val message = context.getString(R.string.library_delete_message, TITLE)
        composeRule.onNodeWithText(message).assertExists()

        // The question is up, and the database is exactly what it was before the long press: no row deleted,
        // no reading data written, no cascade started.
        assertEquals(before, storedBooks())

        composeRule.onNodeWithText(context.getString(R.string.library_delete_cancel)).performClick()

        // Cancel closes the question (so nothing can still act on it) and the row is still exactly as it was.
        composeRule.onNodeWithText(message).assertDoesNotExist()
        composeRule.onNodeWithText(deleteEntry).assertDoesNotExist()
        assertEquals(before, storedBooks())
        composeRule.onNodeWithText(TITLE).assertExists()
    }

    private companion object {
        const val BOOK_ID = "instrumented-delete-book"
        const val TITLE = "Moby Dick"
    }
}
