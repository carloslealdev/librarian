package dev.carlos.ereader

import dev.carlos.ereader.data.MockBooks
import dev.carlos.ereader.ui.library.LibraryLayout
import dev.carlos.ereader.ui.library.LibraryUiState
import dev.carlos.ereader.ui.library.LibraryViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the library state logic (S1-S4 of odd/tasks/m1-library-ui.md).
 * They run on the host machine, no emulator needed.
 */
class LibraryViewModelTest {

    @Test
    fun `initial state exposes the mock library`() {
        val viewModel = LibraryViewModel()

        assertEquals(MockBooks.books, viewModel.uiState.value.books)
        assertTrue(viewModel.uiState.value.hasBooks)
    }

    @Test
    fun `toggle layout switches grid to list and back to grid`() {
        val viewModel = LibraryViewModel()

        assertEquals(LibraryLayout.GRID, viewModel.uiState.value.layout)
        viewModel.toggleLayout()
        assertEquals(LibraryLayout.LIST, viewModel.uiState.value.layout)
        viewModel.toggleLayout()
        assertEquals(LibraryLayout.GRID, viewModel.uiState.value.layout)
    }

    @Test
    fun `continue reading is the most recently opened unfinished book`() {
        val viewModel = LibraryViewModel()

        assertEquals("refactoring", viewModel.uiState.value.continueReading?.id)
    }

    @Test
    fun `unsupported DRM books are visible but never offered for continue reading`() {
        val viewModel = LibraryViewModel()
        val state = viewModel.uiState.value

        val unsupported = state.books.filter { !it.supported }
        assertTrue(unsupported.isNotEmpty())
        assertFalse(unsupported.contains(state.continueReading))
    }

    @Test
    fun `warnings from skipped files are exposed to the UI`() {
        val viewModel = LibraryViewModel()

        assertEquals(MockBooks.warnings, viewModel.uiState.value.warnings)
    }

    @Test
    fun `empty library has no continue reading entry`() {
        val state = LibraryUiState(books = emptyList())

        assertFalse(state.hasBooks)
        assertNull(state.continueReading)
    }
}
