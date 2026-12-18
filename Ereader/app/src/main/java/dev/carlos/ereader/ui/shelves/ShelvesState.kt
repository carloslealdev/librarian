package dev.carlos.ereader.ui.shelves

import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.Shelf
import dev.carlos.ereader.model.ShelfBook
import dev.carlos.ereader.model.ShelfDisplayMode
import dev.carlos.ereader.model.ShelfNameRules
import dev.carlos.ereader.model.ShelfPalette
import dev.carlos.ereader.ui.library.matchesSearchQuery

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

/**
 * How many palette dots the shelf header strip may show (M9/T7, S2 addendum: "dejar solo 5 paletas
 * mostrandose y un signo de + a la derecha que despliegue un submenu con el total de todos los colores").
 */
const val SHELF_STRIP_PALETTE_LIMIT: Int = 5

/**
 * The palettes the active shelf's header strip draws as dots (M9/T7, S2 addendum): at most
 * [limit] presets, always including [active], in preset order.
 *
 * WHY this rule and not "the first five" or "five around the active one": the strip must never hide the
 * shelf's current palette (the check mark is the only feedback that a tap changed something), and its
 * dots must not reshuffle into a different layout every time the user picks a palette from the submenu.
 * So the strip keeps the preset list's own head — the first four presets are always the same four dots —
 * and gives the last slot to [active] when the active palette sits past that head: with the default
 * TERRACOTTA active the strip is exactly the first five, and picking OCEAN shows
 * TERRACOTTA, SAGE, AMBER, PLUM, OCEAN. The full list of every preset lives in the `+` submenu, which
 * lists [all] itself; this rule only decides the dots.
 *
 * A list shorter than [limit] is shown whole; an [active] palette that is not in [all] (a caller passing a
 * subset) is left out rather than duplicated, so the strip never paints the same dot twice.
 */
fun stripPalettes(
    active: ShelfPalette,
    all: List<ShelfPalette> = ShelfPalette.entries,
    limit: Int = SHELF_STRIP_PALETTE_LIMIT,
): List<ShelfPalette> {
    if (limit <= 0) return emptyList()
    val head = all.take(limit)
    if (active in head || active !in all || head.isEmpty()) return head
    return head.dropLast(1) + active
}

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

// ---------------------------------------------------------------- books on a shelf (M9/T5, S3/S5/S6)

/** One load of a shelf's books, tagged with the shelf id it was read for (M9/T5, S3). */
data class ShelfBooksLoad(val shelfId: Long, val books: List<ShelfBook>)

/**
 * The books the active shelf may paint (M9/T5, S3): only the load that belongs to that same shelf.
 *
 * WHY the id is checked and not trusted: `observeShelfBooks` is a Flow per shelf, so switching shelves
 * starts a second stream while the first one's last emission is still in state. Painting that emission
 * under the new shelf's name would show one shelf's books on another shelf's board for a frame.
 */
fun shelfBooksFor(activeShelfId: Long?, loaded: ShelfBooksLoad?): List<ShelfBook> =
    if (loaded != null && loaded.shelfId == activeShelfId) loaded.books else emptyList()

/** Resolves one link inside the active shelf's books, so a sheet always reads the link's live mode. */
fun shelfBookById(books: List<ShelfBook>, bookId: String): ShelfBook? =
    books.firstOrNull { it.book.id == bookId }

/**
 * The library books the picker may still add to this shelf (M9/T5, S3): the library's own order and
 * visibility, minus the books already linked to the shelf and any duplicate library row.
 *
 * WHY the library's visibility and not a `supported` filter: S3 says a shelf lists the same books Library
 * considers visible, and the Library lists an unsupported file with a warning instead of hiding it.
 */
fun pickableBooks(libraryBooks: List<Book>, shelfBooks: List<ShelfBook>): List<Book> {
    val onShelf = shelfBooks.map { it.book.id }.toSet()
    return libraryBooks.filter { it.id !in onShelf }.distinctBy { it.id }
}

/**
 * The rows the add-books picker lists for [query] (M9/T8, S9): the pickable [candidates] filtered by
 * title and author with the Library search's own rule.
 *
 * WHY the Library's [matchesSearchQuery] and not a second matcher here: S9 asks for "the same matching
 * semantics the Library search already uses (`LibrarySearch.kt`)" — trimmed query, case-insensitive
 * substring on title or author, no diacritic folding, blank query = no filter. Calling the one rule is
 * what makes the two searches impossible to drift apart; `ShelfPickerSearchContractTest` pins the reuse.
 *
 * WHY it filters the candidates and never the library: `pickableBooks` has already removed the books
 * standing on this shelf, so a query can only narrow what is addable — it can never surface a book that
 * is already on the shelf. A blank query returns [candidates] unchanged, which is exactly the T5 picker.
 */
fun filterPickerBooks(candidates: List<Book>, query: String): List<Book> =
    candidates.filter { book ->
        matchesSearchQuery(title = book.title, author = book.author, query = query)
    }

/**
 * The number the picker's Add action shows (M9/T8, S9): how many books the confirm will actually add —
 * the ticked set intersected with the still-pickable candidates, through the same [pickedBooksForAdd]
 * `confirmBookPicker` uses.
 *
 * WHY not the visible rows: the user may tick a book, then type a query that hides it, and still expect
 * it to be added. The count follows the picked set, so typing never changes how many books the button
 * promises; a stale id (already added or removed meanwhile) is not counted, matching what confirm does.
 */
fun pickerAddCount(candidates: List<Book>, selectedBookIds: Set<String>): Int =
    pickedBooksForAdd(candidates, selectedBookIds).size

/** One checkbox tap in the picker: selects a book or clears it again. */
fun toggleBookPick(selectedBookIds: Set<String>, bookId: String): Set<String> =
    if (bookId in selectedBookIds) selectedBookIds - bookId else selectedBookIds + bookId

/**
 * What the picker's confirm adds (M9/T5, S3): the selected books that are still candidates, in the
 * picker's own order. A selection left over from a book that was added or removed meanwhile is dropped
 * instead of re-added, so the confirm can never duplicate a link.
 */
fun pickedBooksForAdd(candidates: List<Book>, selectedBookIds: Set<String>): List<Book> =
    candidates.filter { it.id in selectedBookIds }

/**
 * The other half of the spine/cover choice (M9/T5, S6): the toggle flips the link's stored mode.
 *
 * WHY here and not `if (mode == SPINE) COVER else SPINE` in the sheet: the sheet only reports "the user
 * picked the other mode", and this one rule is what a JVM test pins — including that the same book on
 * another shelf is untouched, because only the link's own `(shelfId, bookId)` row is written.
 */
fun flippedDisplayMode(mode: ShelfDisplayMode): ShelfDisplayMode = when (mode) {
    ShelfDisplayMode.SPINE -> ShelfDisplayMode.COVER
    ShelfDisplayMode.COVER -> ShelfDisplayMode.SPINE
}
