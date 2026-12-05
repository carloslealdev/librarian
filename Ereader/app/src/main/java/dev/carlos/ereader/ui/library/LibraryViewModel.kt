package dev.carlos.ereader.ui.library

import androidx.lifecycle.ViewModel
import dev.carlos.ereader.data.MockBooks
import dev.carlos.ereader.model.Book
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The two library layouts required by PRD R2: grid and list. */
enum class LibraryLayout { GRID, LIST }

/** Everything the library screen needs to render, in one immutable snapshot. */
data class LibraryUiState(
    val books: List<Book> = emptyList(),
    val layout: LibraryLayout = LibraryLayout.GRID,
    val warnings: List<String> = emptyList(),
) {
    val hasBooks: Boolean get() = books.isNotEmpty()

    /**
     * Entry point for PRD R4 "Continue reading": the supported, unfinished book
     * with the most recent reading session.
     */
    val continueReading: Book? = books
        .filter { it.supported && it.progressPercent in 1..99 }
        .maxByOrNull { it.lastOpenedEpochDay ?: Long.MIN_VALUE }
}

/**
 * Holds library state across configuration changes (e.g. rotating the emulator).
 *
 * Why a ViewModel and not plain `remember`: `remember` dies on rotation and the user
 * would lose scroll/layout state. ViewModel outlives the Activity recreation.
 * In M2 the mock loader is replaced by the Room repository.
 */
class LibraryViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    init {
        loadMockLibrary()
    }

    fun toggleLayout() {
        _uiState.update { current ->
            current.copy(
                layout = if (current.layout == LibraryLayout.GRID) {
                    LibraryLayout.LIST
                } else {
                    LibraryLayout.GRID
                },
            )
        }
    }

    private fun loadMockLibrary() {
        _uiState.update {
            it.copy(books = MockBooks.books, warnings = MockBooks.warnings)
        }
    }
}
