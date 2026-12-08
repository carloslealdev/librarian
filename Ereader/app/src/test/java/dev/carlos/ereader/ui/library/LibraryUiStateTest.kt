package dev.carlos.ereader.ui.library

import dev.carlos.ereader.data.MockBooks
import dev.carlos.ereader.data.ReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the library state logic (kept from M1, adapted to M2).
 *
 * The ViewModel itself needs the repository + DataStore (Android), so its wiring is
 * verified on the emulator (T6). Everything pure — state derivation and the layout
 * toggle — is tested here.
 */
class LibraryUiStateTest {

    @Test
    fun `state exposes the loaded books`() {
        val state = LibraryUiState(books = MockBooks.books)

        assertTrue(state.hasBooks)
    }

    @Test
    fun `layout toggle switches grid to list and back to grid`() {
        assertEquals(LibraryLayout.LIST, LibraryLayout.GRID.toggled())
        assertEquals(LibraryLayout.GRID, LibraryLayout.LIST.toggled())
    }

    @Test
    fun `continue reading is the most recently opened unfinished book`() {
        val state = LibraryUiState(books = MockBooks.books)

        assertEquals("refactoring", state.continueReading?.id)
    }

    @Test
    fun `unsupported DRM books are visible but never offered for continue reading`() {
        val state = LibraryUiState(books = MockBooks.books)

        val unsupported = state.books.filter { !it.supported }
        assertTrue(unsupported.isNotEmpty())
        assertFalse(unsupported.contains(state.continueReading))
    }

    @Test
    fun `empty library has no continue reading entry`() {
        val state = LibraryUiState(books = emptyList())

        assertFalse(state.hasBooks)
        assertNull(state.continueReading)
    }

    @Test
    fun `state without folder is shown as first-run`() {
        val state = LibraryUiState()

        assertFalse(state.hasFolder)
    }

    @Test
    fun `the card status is the stored override when there is one`() {
        // M6/T9, S9: the card shows the *effective* status, so a manual choice has to reach the label
        // even when it contradicts the progress (this book is 42% read and therefore "reading").
        val book = MockBooks.books.first()
        val state = LibraryUiState(
            books = listOf(book),
            readingStatusOverrides = mapOf(book.id to ReadingStatus.FINISHED),
        )

        assertEquals(ReadingStatus.FINISHED, state.readingStatusOf(book))
    }

    @Test
    fun `the card status falls back to the derivation without an override`() {
        val state = LibraryUiState(books = MockBooks.books)
        val finished = MockBooks.books.first { it.progressPercent >= 95 }
        val neverOpened = MockBooks.books.first { it.lastOpenedEpochDay == null }

        // No override anywhere: the hybrid rule derives the label, which is what "auto" means.
        assertEquals(ReadingStatus.FINISHED, state.readingStatusOf(finished))
        assertEquals(ReadingStatus.TO_READ, state.readingStatusOf(neverOpened))
        assertEquals(ReadingStatus.READING, state.readingStatusOf(MockBooks.books.first()))
    }
}
