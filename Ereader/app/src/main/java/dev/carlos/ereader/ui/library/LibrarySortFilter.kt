package dev.carlos.ereader.ui.library

import androidx.compose.runtime.saveable.Saver
import dev.carlos.ereader.data.ReadingStatus
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import java.text.Collator

/**
 * The four orders PRD R7 asks for ("Sort: recent, title, author, progress", M6/T7/S7).
 *
 * The names are session state, not storage: nothing here is persisted (no DataStore key, no Room column),
 * because a remembered order is a preference with its own migration story and that is future scope. The
 * enum is saved across a rotation as a [java.io.Serializable] name by `rememberSaveable`.
 */
enum class LibrarySort {
    /** Last reading session first (the order the library shipped with in M1). */
    RECENT,

    /** Title A–Z, locale-aware and case-insensitive. */
    TITLE,

    /** Author A–Z, locale-aware and case-insensitive; books with no author last. */
    AUTHOR,

    /** Progress from 0% to 100%: the reading journey, least read at the top. */
    PROGRESS,
}

/**
 * The chip selection of the sort & filter sheet (R7 "Filter: format, status", M6/T7/S7).
 *
 * Two independent multi-select groups. An empty group means "no filter for this dimension", so the empty
 * selection is the whole library — there is no "all formats" chip to pick first.
 */
data class LibraryFilters(
    val formats: Set<BookFormat> = emptySet(),
    val statuses: Set<ReadingStatus> = emptySet(),
) {
    val isEmpty: Boolean get() = formats.isEmpty() && statuses.isEmpty()

    /**
     * Whether [book] passes the chips.
     *
     * [status] is the book's **effective** status as the state resolved it (S9: a manual override wins,
     * else never opened → to-read, ≥95% → finished, else reading). It is handed in rather than computed
     * here so the filter cannot grow a second copy of the finish threshold, and so the chip can never
     * disagree with the badge on the same card.
     */
    fun matches(book: Book, status: ReadingStatus): Boolean {
        if (formats.isNotEmpty() && book.format !in formats) return false
        if (statuses.isNotEmpty() && status !in statuses) return false
        return true
    }

    fun toggleFormat(format: BookFormat): LibraryFilters =
        copy(formats = formats.toggled(format))

    fun toggleStatus(status: ReadingStatus): LibraryFilters =
        copy(statuses = statuses.toggled(status))
}

private fun <T> Set<T>.toggled(value: T): Set<T> = if (value in this) this - value else this + value

/**
 * The library the screen renders: searched, filtered, then sorted.
 *
 * WHY this is a single function on the state and not two steps at the call site: the grid and the list
 * layout both render this list, and "sorted here but not there", or a filter applied to one layout only,
 * produces two different libraries on one screen. `LibrarySortFilterContractTest` pins the single call
 * site, so the rule cannot be duplicated.
 *
 * [query] is the library search (M6/T8, S8/R8) and composes with the R7 chips by **AND**: a book has to
 * pass the search and the format/status chips, and the survivors are sorted by [sort]. It joins this one
 * pipeline instead of scanning on its own — a second pass would be a second answer about what the library
 * shows. The default is the empty query, which matches everything, so every caller that only cares about
 * the order and the chips keeps meaning exactly what it meant before search existed.
 *
 * WHY it reads [LibraryUiState.readingStatusOf]: that is the S9 resolution T9 shipped (the card's label
 * uses the same call), which keeps the threshold in exactly one place — `ReadingStatusRules`.
 */
fun LibraryUiState.visibleBooks(
    sort: LibrarySort,
    filters: LibraryFilters,
    query: String = "",
): List<Book> =
    books
        .filter { it.matchesSearchQuery(query) && filters.matches(it, readingStatusOf(it)) }
        .sortedWith(sort.comparator())

/**
 * The order for this choice.
 *
 * Every order ends with a deterministic tiebreak instead of leaving equal books in whatever order the
 * repository happened to emit: a Room Flow may re-emit rows in a different order after any write, and a
 * list that shuffles when the user marks a status reads like a bug.
 */
internal fun LibrarySort.comparator(): Comparator<Book> {
    val collator = libraryCollator()
    val byTitle = Comparator<Book> { a, b -> collator.compare(a.title, b.title) }
        // Case and accents aside, two equal titles still need an order; the raw comparison is stable and
        // does not depend on the database.
        .thenComparator { a, b -> a.title.compareTo(b.title) }
    return when (this) {
        LibrarySort.RECENT -> Comparator<Book> { a, b ->
            // Descending by day, never-opened books last: a book with no session has nothing to be
            // recent about, and treating its null as "day 0" would sort it last only by accident
            // (epoch day is positive today, but that is a coincidence, not a rule).
            val left = a.lastOpenedEpochDay
            val right = b.lastOpenedEpochDay
            when {
                left == null && right == null -> 0
                left == null -> 1
                right == null -> -1
                else -> right.compareTo(left)
            }
        }.thenComparator { a, b -> byTitle.compare(a, b) }

        LibrarySort.TITLE -> byTitle

        LibrarySort.AUTHOR -> Comparator<Book> { a, b ->
            // "No author" is a missing value, not the letter A: an untitled author would otherwise sit
            // at the top of the list for every book the extractor could not fill in.
            val left = a.author.isBlank()
            val right = b.author.isBlank()
            when {
                left && right -> 0
                left -> 1
                right -> -1
                else -> collator.compare(a.author, b.author)
            }
        }.thenComparator { a, b -> byTitle.compare(a, b) }

        LibrarySort.PROGRESS -> Comparator<Book> { a, b ->
            a.progressPercent.compareTo(b.progressPercent)
        }.thenComparator { a, b -> byTitle.compare(a, b) }
    }
}

/**
 * The collator every order compares text with.
 *
 * `Collator` instead of [String.compareTo] because the latter compares code points: every capital letter
 * sorts before every lowercase one, so "Zebra" would come before "apple" and a Spanish library would put
 * "Ávila" at the end. Strength [Collator.SECONDARY] is the definition of "locale-aware, case-insensitive"
 * for these orders — base letters and accents decide, case does not.
 *
 * One instance for the process: the comparator is rebuilt on every query (once per state change), and
 * building a collator reads locale data.
 */
private fun libraryCollator(): Collator = LibraryCollator.instance

private object LibraryCollator {
    val instance: Collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
}

/**
 * How the chip selection survives a rotation.
 *
 * `rememberSaveable` can put primitives, strings, enums and their arrays in the saved bundle, but not a
 * `Set` — and the selection is two sets. The encoded form keeps the enum *names* (like the stored status
 * column, never an ordinal, which would silently change meaning when an enum is reordered) and is
 * tolerant on the way back: a name this build does not know reads as "not selected" rather than throwing,
 * the same rule [dev.carlos.ereader.data.ReadingStatusRules.overrideFromStored] applies to stored values.
 */
internal fun LibraryFilters.encode(): String =
    (formats.sortedBy { it.ordinal }.map { FORMAT_PREFIX + it.name } +
        statuses.sortedBy { it.ordinal }.map { STATUS_PREFIX + it.name })
        .joinToString(SEPARATOR)

internal fun decodeLibraryFilters(encoded: String?): LibraryFilters {
    if (encoded.isNullOrEmpty()) return LibraryFilters()
    val formats = mutableSetOf<BookFormat>()
    val statuses = mutableSetOf<ReadingStatus>()
    encoded.split(SEPARATOR).forEach { part ->
        when {
            part.startsWith(FORMAT_PREFIX) -> {
                val name = part.removePrefix(FORMAT_PREFIX)
                BookFormat.entries.firstOrNull { it.name == name }?.let(formats::add)
            }

            part.startsWith(STATUS_PREFIX) -> {
                val name = part.removePrefix(STATUS_PREFIX)
                ReadingStatus.entries.firstOrNull { it.name == name }?.let(statuses::add)
            }
        }
    }
    return LibraryFilters(formats = formats, statuses = statuses)
}

/** The saver the screen hands to `rememberSaveable` for the chip selection. */
val LibraryFiltersSaver: Saver<LibraryFilters, String> = Saver(
    save = { it.encode() },
    restore = { decodeLibraryFilters(it) },
)

private const val FORMAT_PREFIX = "format:"
private const val STATUS_PREFIX = "status:"
private const val SEPARATOR = ","
