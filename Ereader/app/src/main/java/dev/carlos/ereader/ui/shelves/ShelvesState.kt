package dev.carlos.ereader.ui.shelves

import dev.carlos.ereader.model.Shelf
import dev.carlos.ereader.model.ShelfNameRules
import dev.carlos.ereader.model.ShelfPalette

/**
 * Pure state rules for the Bookshelves section (M9/T4, S1/S2).
 *
 * WHY they are top-level functions and plain data classes instead of living in the ViewModel or the
 * Composables: the section's decisions — which shelf is active, which order the switcher lists them in,
 * what a submitted name means — are the parts a JVM test can hold down without a device, the same shape
 * `LibrarySortFilter.kt` gives the library's sort and filter.
 */

/**
 * The shelves in the order S1 asks for: creation order, tie-broken by id so two shelves made on the same
 * day keep the order they were created in.
 *
 * The DAO already orders this way; the rule exists so the UI never depends on an emission order the
 * section does not own, and so the order is pinned by a JVM test.
 */
fun shelvesInCreationOrder(shelves: List<Shelf>): List<Shelf> =
    shelves.sortedWith(compareBy({ it.createdAtEpochDay }, { it.id }))

/**
 * The shelf the section shows (M9/T4, S1): the shelf the user chose when it still exists, else the
 * first shelf in creation order, else null when there are no shelves at all.
 *
 * WHY the fallback: deleting the active shelf — or a restore replacing the whole list — leaves a
 * remembered id that no longer names a row. Falling back to a real shelf keeps a live selection instead
 * of a dead one the shelf view (T5) could not draw.
 */
fun resolveActiveShelf(shelves: List<Shelf>, selectedShelfId: Long?): Shelf? {
    val ordered = shelvesInCreationOrder(shelves)
    return ordered.firstOrNull { it.id == selectedShelfId } ?: ordered.firstOrNull()
}

/**
 * The shelf a create just added, so the section can switch to it (the reference selects a new shelf).
 *
 * WHY compare two lists instead of reading an id back: the repository's write is queued and Room
 * assigns the id, so the only signal the screen gets is the next emission — the fresh row is the one
 * whose id was not in the previous list. The highest new id wins when several arrived at once.
 */
fun newlyAddedShelf(previous: List<Shelf>, current: List<Shelf>): Shelf? =
    current.filter { shelf -> previous.none { it.id == shelf.id } }.maxByOrNull { it.id }

/** What a name submit produced: the trimmed name to store (null when rejected) and the updated field. */
data class ShelfNameSubmit(val name: String?, val field: ShelfNameField)

/**
 * The name field of the create and rename dialogs (M9/T4, S2).
 *
 * WHY validation goes through [ShelfNameRules] and not a local check here: the repository and the backup
 * restore apply the same rule, so the dialog cannot accept a name the write path would silently drop.
 * A blank (whitespace-only) name is rejected with [showError] set so the dialog shows its error copy;
 * duplicate names are allowed (S2).
 */
data class ShelfNameField(
    val text: String = "",
    val showError: Boolean = false,
) {
    /** Typing clears a shown error; the rule re-runs on the next submit. */
    fun onTextChange(value: String): ShelfNameField = copy(text = value, showError = false)

    /** Validates through [ShelfNameRules] and returns the trimmed name or the rejected field. */
    fun submit(): ShelfNameSubmit {
        val name = ShelfNameRules.validated(text)
        return ShelfNameSubmit(name = name, field = copy(showError = name == null))
    }
}

/** The create dialog while it is open (M9/T4, S2): the name field and the chosen preset palette. */
data class CreateShelfDialog(
    val name: ShelfNameField = ShelfNameField(),
    val palette: ShelfPalette = ShelfPalette.DEFAULT,
)

/** The rename dialog while it is open (M9/T4, S2): one shelf and the name being edited. */
data class RenameShelfDialog(
    val shelfId: Long,
    val name: ShelfNameField,
)
