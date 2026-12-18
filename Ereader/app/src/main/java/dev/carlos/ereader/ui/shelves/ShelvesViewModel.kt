package dev.carlos.ereader.ui.shelves

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.carlos.ereader.data.ShelfRepository
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.Shelf
import dev.carlos.ereader.model.ShelfBook
import dev.carlos.ereader.model.ShelfPalette
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Everything the Bookshelves section renders, in one immutable snapshot (M9/T4, S1/S2).
 *
 * The dialog states live here too (not in the screen) so the section has exactly one state holder, the
 * same unidirectional shape `LibraryUiState` gives the library: the screen renders a snapshot and
 * reports intents, the ViewModel decides.
 */
data class ShelvesUiState(
    val shelves: List<Shelf> = emptyList(),
    /** The shelf the user chose; [activeShelf] falls back when this id no longer exists (S1). */
    val selectedShelfId: Long? = null,
    /** The create dialog while it is open; null when closed. */
    val createDialog: CreateShelfDialog? = null,
    /** The rename dialog while it is open; null when closed. */
    val renameDialog: RenameShelfDialog? = null,
    /** The shelf whose delete confirmation is showing; null when no confirmation is up (S3). */
    val deleteTarget: Shelf? = null,
    /** The last load of the active shelf's books, tagged with the shelf it was read for (T5, S3). */
    val loadedShelfBooks: ShelfBooksLoad? = null,
    /** The library's books, the book picker's candidates (T5, S3). */
    val libraryBooks: List<Book> = emptyList(),
    /** The book whose detail sheet is open (T5, S6); null when closed. */
    val bookDetail: ShelfBookDetail? = null,
    /** The link whose removal confirmation is showing (T5, S3); null when closed. */
    val removeBookTarget: RemoveBookRequest? = null,
    /** The book picker while it is open (T5, S3); null when closed. */
    val bookPicker: BookPickerDialog? = null,
) {
    /** The shelves the switcher lists, in creation order (S1). */
    val orderedShelves: List<Shelf> get() = shelvesInCreationOrder(shelves)

    /** The shelf the section shows, never a dead selection (S1). */
    val activeShelf: Shelf? get() = resolveActiveShelf(shelves, selectedShelfId)

    /** The books the active shelf paints, empty until that same shelf's load arrives (T5, S3/S5). */
    val shelfBooks: List<ShelfBook> get() = shelfBooksFor(activeShelf?.id, loadedShelfBooks)

    /** The book whose detail sheet is open, read from the live links so a mode flip shows at once. */
    val detailBook: ShelfBook? get() = bookDetail?.let { detail -> shelfBookById(shelfBooks, detail.bookId) }

    /** The library books the open picker may still add (T5, S3). */
    val pickerCandidates: List<Book> get() = pickableBooks(libraryBooks, shelfBooks)
}

/** Which book's detail sheet is open on the active shelf (M9/T5, S6). */
data class ShelfBookDetail(val bookId: String)

/** The removal confirmation for one link (M9/T5, S3), carrying the names its copy shows. */
data class RemoveBookRequest(
    val shelfId: Long,
    val shelfName: String,
    val bookId: String,
    val title: String,
)

/** The book picker while it is open (M9/T5, S3) and the boxes ticked so far. */
data class BookPickerDialog(
    val shelfId: Long,
    val shelfName: String,
    val selectedBookIds: Set<String> = emptySet(),
)

/**
 * Bridges `ShelfRepository` and the Bookshelves section (M9/T4, S1/S2).
 *
 * Same shape as `LibraryViewModel`: created once in `EreaderNavHost` above the NavHost, collecting the
 * repository's Flow into one [ShelvesUiState]. Because the ViewModel survives a configuration change,
 * the chosen shelf survives rotation without persisting anything — the selection is session state, not
 * a preference (S1 only asks the section to switch between the user's shelves).
 *
 * The writes are the repository's non-suspending queued calls, so a shelf created just as the user
 * leaves the section still lands; this ViewModel only decides *what* to write, after the pure rules
 * validated it.
 */
class ShelvesViewModel(
    private val repository: ShelfRepository,
    /**
     * The library's visible books (M9/T5, S3): the book picker's candidates come from the same stream the
     * Library renders, so a shelf can only ever offer books the library actually holds. Defaults to an
     * empty flow so a test that only exercises shelves need not supply it.
     */
    private val libraryBooks: Flow<List<Book>> = emptyFlow(),
    /** Today's epoch day, injected so a JVM test can pin the creation day of a new shelf. */
    private val today: () -> Long = { LocalDate.now().toEpochDay() },
) : ViewModel() {

    private val _uiState = MutableStateFlow(ShelvesUiState())
    val uiState: StateFlow<ShelvesUiState> = _uiState.asStateFlow()

    /**
     * Set when this screen created a shelf: the next emission carrying a fresh id becomes the
     * selection, because the queued write means the new row arrives after the dialog closes.
     */
    private var pendingCreatedSelection = false

    init {
        viewModelScope.launch {
            repository.shelves.collect { shelves ->
                val added = if (pendingCreatedSelection) {
                    newlyAddedShelf(_uiState.value.shelves, shelves)
                } else {
                    null
                }
                if (added != null) pendingCreatedSelection = false
                _uiState.update { state ->
                    state.copy(
                        shelves = shelves,
                        selectedShelfId = added?.id ?: state.selectedShelfId,
                    )
                }
            }
        }
        // M9/T5 (S3/S5): the active shelf's books come from the repository's own per-shelf stream, which
        // already inner-joins `books` (no phantom entries). collectLatest cancels the previous shelf's
        // stream the moment the user switches, and each load is tagged with its shelf id so a late
        // emission can never be painted under another shelf's name.
        viewModelScope.launch {
            _uiState
                .map { state -> state.activeShelf?.id }
                .distinctUntilChanged()
                .collectLatest { shelfId ->
                    _uiState.update { state -> state.copy(loadedShelfBooks = null) }
                    if (shelfId != null) {
                        repository.observeShelfBooks(shelfId).collect { books ->
                            _uiState.update { state ->
                                state.copy(loadedShelfBooks = ShelfBooksLoad(shelfId = shelfId, books = books))
                            }
                        }
                    }
                }
        }
        // M9/T5 (S3): the picker's candidates are the library's own books, so the shelf offers exactly
        // what the Library shows.
        viewModelScope.launch {
            libraryBooks.collect { books -> _uiState.update { state -> state.copy(libraryBooks = books) } }
        }
    }

    /** Switches the section to one of the user's shelves (S1), closing any surface tied to the old one. */
    fun selectShelf(shelfId: Long) {
        _uiState.update {
            it.copy(
                selectedShelfId = shelfId,
                bookDetail = null,
                removeBookTarget = null,
                bookPicker = null,
            )
        }
    }

    /** Re-paints one shelf with a preset palette (the reference's header swatch strip, S2). */
    fun changePalette(shelfId: Long, palette: ShelfPalette) {
        repository.changeShelfPalette(shelfId, palette.key)
    }

    // ---------------------------------------------------------------- create (S2)

    fun openCreateDialog() {
        _uiState.update { it.copy(createDialog = CreateShelfDialog()) }
    }

    fun dismissCreateDialog() {
        _uiState.update { it.copy(createDialog = null) }
    }

    fun onCreateNameChange(value: String) {
        _uiState.update { state ->
            state.copy(createDialog = state.createDialog?.let { it.copy(name = it.name.onTextChange(value)) })
        }
    }

    fun onCreatePaletteChange(palette: ShelfPalette) {
        _uiState.update { state -> state.copy(createDialog = state.createDialog?.copy(palette = palette)) }
    }

    /**
     * Submits the create dialog (S2): a blank name is rejected with the dialog's error copy and writes
     * nothing; a valid name creates the shelf with the chosen preset and closes the dialog.
     */
    fun confirmCreate() {
        val dialog = _uiState.value.createDialog ?: return
        val submit = dialog.name.submit()
        if (submit.name == null) {
            _uiState.update { it.copy(createDialog = dialog.copy(name = submit.field)) }
            return
        }
        pendingCreatedSelection = true
        _uiState.update { it.copy(createDialog = null) }
        repository.createShelf(
            name = submit.name,
            paletteKey = dialog.palette.key,
            createdAtEpochDay = today(),
        )
    }

    // ---------------------------------------------------------------- rename (S2)

    fun openRenameDialog(shelf: Shelf) {
        _uiState.update {
            it.copy(renameDialog = RenameShelfDialog(shelfId = shelf.id, name = ShelfNameField(text = shelf.name)))
        }
    }

    fun dismissRenameDialog() {
        _uiState.update { it.copy(renameDialog = null) }
    }

    fun onRenameNameChange(value: String) {
        _uiState.update { state ->
            state.copy(renameDialog = state.renameDialog?.let { it.copy(name = it.name.onTextChange(value)) })
        }
    }

    /** Submits the rename dialog (S2): blank is rejected in place, a valid name is written by id. */
    fun confirmRename() {
        val dialog = _uiState.value.renameDialog ?: return
        val submit = dialog.name.submit()
        if (submit.name == null) {
            _uiState.update { it.copy(renameDialog = dialog.copy(name = submit.field)) }
            return
        }
        _uiState.update { it.copy(renameDialog = null) }
        repository.renameShelf(shelfId = dialog.shelfId, name = submit.name)
    }

    // ---------------------------------------------------------------- delete (S3)

    /** Raises the confirmation only; nothing is deleted until [confirmDelete] (S3). */
    fun requestDelete(shelf: Shelf) {
        _uiState.update { it.copy(deleteTarget = shelf) }
    }

    fun dismissDelete() {
        _uiState.update { it.copy(deleteTarget = null) }
    }

    /**
     * Deletes the shelf row the confirmation named. S3: only the shelf (and its links) goes; the books
     * stay in the library untouched, and the selection falls back through [resolveActiveShelf].
     */
    fun confirmDelete() {
        val target = _uiState.value.deleteTarget ?: return
        _uiState.update {
            it.copy(deleteTarget = null, bookDetail = null, removeBookTarget = null, bookPicker = null)
        }
        repository.deleteShelf(target.id)
    }

    // ---------------------------------------------------------------- books on the shelf (T5, S3/S5/S6)

    /** Opens the book's detail sheet from the shelf (T5: the mockup's book-detail sheet). */
    fun openBookDetail(shelfBook: ShelfBook) {
        _uiState.update { state -> state.copy(bookDetail = ShelfBookDetail(bookId = shelfBook.book.id)) }
    }

    fun dismissBookDetail() {
        _uiState.update { state -> state.copy(bookDetail = null) }
    }

    /**
     * Flips one book between spine and cover on the active shelf (S6) and persists it on the link.
     *
     * Only the `(shelfId, bookId)` link row is written, so the same book on another shelf keeps its own
     * mode; the sheet reads the new mode back from the shelf-books stream instead of caching a copy.
     */
    fun toggleDisplayMode(shelfBook: ShelfBook) {
        val shelfId = _uiState.value.activeShelf?.id ?: return
        repository.setShelfBookDisplayMode(
            shelfId = shelfId,
            bookId = shelfBook.book.id,
            displayMode = flippedDisplayMode(shelfBook.displayMode),
        )
    }

    /** Raises the removal confirmation only; the link stays until [confirmRemoveBook] (S3). */
    fun requestRemoveBook(shelfBook: ShelfBook) {
        val shelf = _uiState.value.activeShelf ?: return
        _uiState.update { state ->
            state.copy(
                removeBookTarget = RemoveBookRequest(
                    shelfId = shelf.id,
                    shelfName = shelf.name,
                    bookId = shelfBook.book.id,
                    title = shelfBook.book.title,
                ),
            )
        }
    }

    fun dismissRemoveBook() {
        _uiState.update { state -> state.copy(removeBookTarget = null) }
    }

    /**
     * Takes one book off the active shelf (S3): only the link goes. The book, its file, its progress,
     * its bookmarks and its notes stay in the library untouched — the repository has no call that could
     * delete any of them from here.
     */
    fun confirmRemoveBook() {
        val target = _uiState.value.removeBookTarget ?: return
        _uiState.update { state -> state.copy(removeBookTarget = null, bookDetail = null) }
        repository.removeBookFromShelf(shelfId = target.shelfId, bookId = target.bookId)
    }

    /** Opens the picker for the active shelf (S3): the library books not already standing on it. */
    fun openBookPicker() {
        val shelf = _uiState.value.activeShelf ?: return
        _uiState.update { state ->
            state.copy(bookPicker = BookPickerDialog(shelfId = shelf.id, shelfName = shelf.name))
        }
    }

    fun dismissBookPicker() {
        _uiState.update { state -> state.copy(bookPicker = null) }
    }

    fun toggleBookPick(bookId: String) {
        _uiState.update { state ->
            state.copy(
                bookPicker = state.bookPicker?.let { picker ->
                    picker.copy(selectedBookIds = toggleBookPick(picker.selectedBookIds, bookId))
                },
            )
        }
    }

    /**
     * Adds every ticked book to the shelf the picker was opened for (S3). Each link starts in the stable
     * book-id-derived mode (`ShelfDisplayModeRules.defaultFor`, inside the repository), so an untouched
     * shelf already looks mixed; a book added to two shelves is two links with their own modes (S6).
     */
    fun confirmBookPicker() {
        val picker = _uiState.value.bookPicker ?: return
        val additions = pickedBooksForAdd(_uiState.value.pickerCandidates, picker.selectedBookIds)
        _uiState.update { state -> state.copy(bookPicker = null) }
        additions.forEach { book -> repository.addBookToShelf(shelfId = picker.shelfId, bookId = book.id) }
    }
}
