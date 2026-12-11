package dev.carlos.ereader.ui.library

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.carlos.ereader.R
import dev.carlos.ereader.bookRepository
import dev.carlos.ereader.resetLibraryState
import dev.carlos.ereader.seededBook
import dev.carlos.ereader.showLibrary
import dev.carlos.ereader.testContext
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The cheapest structural smoke the device pass needs (M6/T18): the library renders more than one book and
 * sorts them, composed against a real database.
 *
 * WHY it is worth a device test at all: every sort rule is a pure JVM test (`LibrarySortTest`,
 * `LibraryUiStateTest`), but those feed the rule a list they built themselves. This test proves the *seam* —
 * that Room's rows arrive at the screen, that the screen's one `visibleBooks(...)` call orders them, and that
 * the sort control in the bar (the only way to change the order) re-sorts the very rows already on screen.
 *
 * The seeded session days make the default RECENT order different from the database's own order
 * (`books.title COLLATE NOCASE ASC` → Alpha, Mango, Zebra), so an assertion on position cannot pass by
 * accident: it can only pass if the screen actually sorted.
 *
 * Layout is LIST because a vertical assertion compares cards by `boundsInRoot.top`, and the grid's two columns
 * would make the comparison depend on the screen width instead of on the order.
 */
@RunWith(AndroidJUnit4::class)
class LibrarySortDeviceSmokeTest {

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

    /** The titles in the order they are drawn, top to bottom. Fails loudly if a title is not on screen. */
    private fun drawnOrder(): List<String> = TITLES.sortedBy { title ->
        composeRule.onNodeWithText(title).fetchSemanticsNode().boundsInRoot.top
    }

    /**
     * Waits until the library has drawn [title].
     *
     * The list starts empty and the rows arrive from Room's own executor, so the first assertion after
     * `setContent` synchronises on the emission rather than assuming it already happened (no sleeps).
     */
    private fun awaitCard(title: String) {
        composeRule.waitUntil(timeoutMillis = 20_000) {
            composeRule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // Name without spaces on purpose: this file is DEXed into the test APK and DEX versions below 040 reject
    // method names containing spaces (`minSdk` is 26 here), unlike the JVM suites the project writes.
    @Test
    fun libraryRendersEverySeededBookAndBothOrdersComeFromTheRealDatabase() {
        runBlocking {
            bookRepository.replaceAll(
                listOf(
                    // Opened most recently, finished: S9 "Finished" keeps it out of "Continue reading".
                    seededBook(id = "book-zebra", title = "Zebra", progressPercent = 100, lastOpenedEpochDay = 20L),
                    seededBook(id = "book-alpha", title = "Alpha", progressPercent = 100, lastOpenedEpochDay = 10L),
                    // Never opened: RECENT sorts it last.
                    seededBook(id = "book-mango", title = "Mango"),
                ),
            )
        }
        composeRule.showLibrary()

        // Renders: every seeded row reached the screen through Room.
        awaitCard("Zebra")
        TITLES.forEach { title -> composeRule.onNodeWithText(title).assertExists() }

        // Sorts (S7/R7 default RECENT): most recently opened first, the never-opened book last — the opposite
        // mapping from the database's title order, so this fails if the screen stops sorting.
        assertEquals(listOf("Zebra", "Alpha", "Mango"), drawnOrder())

        // The bar's sort & filter sheet is the only way to change the order ...
        composeRule.onNodeWithContentDescription(context.getString(R.string.library_sort_filter)).performClick()
        // ... and picking another order re-sorts the rows already on screen.
        composeRule.onNodeWithText(context.getString(R.string.library_sort_by_title)).performClick()

        assertEquals(listOf("Alpha", "Mango", "Zebra"), drawnOrder())
    }

    private companion object {
        val TITLES = listOf("Alpha", "Mango", "Zebra")
    }
}
