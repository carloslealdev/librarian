package dev.carlos.ereader.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.carlos.ereader.data.BookRepository
import dev.carlos.ereader.data.FolderPreferences
import dev.carlos.ereader.data.ReadingStatus
import dev.carlos.ereader.data.ReadingStatusRules
import dev.carlos.ereader.model.Book
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The two library layouts required by PRD R2: grid and list. */
enum class LibraryLayout { GRID, LIST }

/** Pure toggle, kept outside the ViewModel so the JVM tests can cover it directly. */
fun LibraryLayout.toggled(): LibraryLayout = when (this) {
    LibraryLayout.GRID -> LibraryLayout.LIST
    LibraryLayout.LIST -> LibraryLayout.GRID
}

/** Everything the library screen needs to render, in one immutable snapshot. */
data class LibraryUiState(
    val books: List<Book> = emptyList(),
    val layout: LibraryLayout = LibraryLayout.GRID,
    val warnings: List<String> = emptyList(),
    /** False until the user grants a folder via SAF (S1); drives the empty state. */
    val hasFolder: Boolean = false,
    val isScanning: Boolean = false,
    /**
     * The stored reading-status overrides, keyed by book id (M6/T9, S9/R9).
     *
     * An absent id means "auto" — the card then shows the derived status. Raw column values never reach
     * this map: the repository parses them with the same rule the label uses, so an unknown value cannot
     * become a fourth status here.
     */
    val readingStatusOverrides: Map<String, ReadingStatus> = emptyMap(),
) {
    val hasBooks: Boolean get() = books.isNotEmpty()

    /**
     * The status the card shows for [book] (M6/T9, S9): the stored override, else the derivation.
     *
     * Lives on the state because it is a read of two fields together ([readingStatusOverrides] and the
     * book's own reading history) and because the card must never resolve the rule itself — one rule, one
     * answer, which is also what the R7 filter (S7/T7) will call.
     */
    fun readingStatusOf(book: Book): ReadingStatus = ReadingStatusRules.effective(
        override = readingStatusOverrides[book.id],
        progressPercent = book.progressPercent,
        lastOpenedEpochDay = book.lastOpenedEpochDay,
    )

    /**
     * Entry point for PRD R4 "Continue reading": the supported book whose **effective** status is
     * [ReadingStatus.READING], with the most recent reading session.
     *
     * WHY the effective status and no longer a progress range (M6/T7, follow-up from T9's verification):
     * the old rule (`progressPercent in 1..99`) offered a 95–99% book as "the book to continue" while that
     * same book's card read "Finished" (S9: ≥95% is finished). Two answers about one book, side by side, is
     * the bug — and the S9 answer is the one the user decided on, so the entry point reads it instead of
     * keeping a second range. A book marked "Finished" by hand drops out here too, and one marked
     * "Reading" by hand is offered even at 0% (the manual choice is the user's word on the subject).
     */
    val continueReading: Book? = books
        .filter { it.supported && readingStatusOf(it) == ReadingStatus.READING }
        .maxByOrNull { it.lastOpenedEpochDay ?: Long.MIN_VALUE }
}

/**
 * Bridges the data layer (Room + scanner) and the library screen (M2).
 *
 * The state flows from below: `repository.books` and `repository.scanWarnings` emit on
 * every DB/scan change and this ViewModel folds them into one [LibraryUiState]. The screen
 * only renders that snapshot — same unidirectional flow as M1, now fed by real data.
 */
class LibraryViewModel(
    private val repository: BookRepository,
    private val folderPreferences: FolderPreferences,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.books.collect { books ->
                _uiState.update { it.copy(books = books) }
            }
        }
        viewModelScope.launch {
            repository.scanWarnings.collect { warnings ->
                _uiState.update { it.copy(warnings = warnings) }
            }
        }
        viewModelScope.launch {
            // M6/T9, S9: the reading-status overrides arrive on their own stream, so a status change (or a
            // rescan preserving one) re-renders the cards without re-reading the whole library row.
            repository.readingStatusOverrides.collect { overrides ->
                _uiState.update { it.copy(readingStatusOverrides = overrides) }
            }
        }
        viewModelScope.launch {
            // S6: rescan on app open when a folder was already granted.
            val granted = folderPreferences.folderUri.firstOrNull()
            if (granted != null) {
                _uiState.update { it.copy(hasFolder = true) }
                rescan(granted)
            }
        }
    }

    fun toggleLayout() {
        _uiState.update { it.copy(layout = it.layout.toggled()) }
    }

    /** The user picked a folder in the SAF picker (the persistable grant happens at the edge). */
    fun onFolderGranted(uri: Uri) {
        viewModelScope.launch {
            folderPreferences.setFolderUri(uri)
            _uiState.update { it.copy(hasFolder = true) }
            rescan(uri)
        }
    }

    /** Manual rescan (S6): "new files appear automatically" also with a refresh action. */
    fun onRescan() {
        viewModelScope.launch {
            val uri = folderPreferences.folderUri.firstOrNull() ?: return@launch
            rescan(uri)
        }
    }

    private suspend fun rescan(uri: Uri) {
        _uiState.update { it.copy(isScanning = true) }
        try {
            repository.rescan(uri)
        } finally {
            _uiState.update { it.copy(isScanning = false) }
        }
    }
}
