package dev.carlos.ereader.ui.shelves

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.carlos.ereader.data.ShelfRepository
import dev.carlos.ereader.model.Shelf
import dev.carlos.ereader.model.ShelfPalette
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
) {
    /** The shelves the switcher lists, in creation order (S1). */
    val orderedShelves: List<Shelf> get() = shelvesInCreationOrder(shelves)

    /** The shelf the section shows, never a dead selection (S1). */
    val activeShelf: Shelf? get() = resolveActiveShelf(shelves, selectedShelfId)
}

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
    }

    /** Switches the section to one of the user's shelves (S1). */
    fun selectShelf(shelfId: Long) {
        _uiState.update { it.copy(selectedShelfId = shelfId) }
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
        _uiState.update { it.copy(deleteTarget = null) }
        repository.deleteShelf(target.id)
    }
}
