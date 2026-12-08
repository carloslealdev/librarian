package dev.carlos.ereader.ui.library

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import dev.carlos.ereader.model.Book

/**
 * The matching rule of the library search (M6/T8, PRD R8 / S8 "Search by title/author in library").
 *
 * WHAT the rule is, exactly: a book matches when its **title** or its **author** contains the query,
 * case-insensitively ([String.contains] with `ignoreCase = true`), and every book matches an empty or
 * blank query. It is substring search and nothing more — no fuzzy matching, no token scoring, no typo
 * tolerance and **no diacritic folding** ("cafe" does not find "Café"), because a search that silently
 * reinterprets what the user typed is a search whose results nobody can predict. The documented
 * limitation is pinned by `LibrarySearchTest`.
 *
 * WHY it lives in its own file and not in the screen: the screen composes pixels, it does not decide what
 * a match is, and one rule in one place is what `LibrarySearchContractTest` pins so the grid and the list
 * layout can never disagree about which books matched.
 *
 * [author] is nullable because the rule has to survive a book the extractor could not fill in: a book with
 * no author simply cannot match on the author side (and never throws there), while its title keeps
 * matching normally. The model's author is a non-null `String` today (blank when unknown), so this
 * defensiveness costs nothing and a future nullable column cannot crash the search.
 *
 * Trimming is the only normalization applied to the query: a user one keystroke away from "Dune M" holds
 * "Dune " in the field, and matching nothing there would read as the search being broken mid-word. A query
 * that is only whitespace is therefore the empty query, which matches everything.
 */
internal fun matchesSearchQuery(title: String, author: String?, query: String): Boolean {
    val needle = query.trim()
    if (needle.isEmpty()) return true
    return title.contains(needle, ignoreCase = true) ||
        author?.contains(needle, ignoreCase = true) == true
}

/** Whether this book matches the library search [query]; see [matchesSearchQuery] for the exact rule. */
internal fun Book.matchesSearchQuery(query: String): Boolean =
    matchesSearchQuery(title = title, author = author, query = query)

/**
 * The state of the library search field: whether it is up, and what is typed in it.
 *
 * Session state on purpose, like the R7 order and chips: it survives a rotation through
 * [LibrarySearchStateSaver] and it is never written to DataStore, so reopening the app starts with the
 * whole library visible and the field closed.
 *
 * The transitions are the rule, and only three of them exist:
 * - [open] raises the field with an empty query — nothing is filtered by a field the user just opened,
 * - [onQueryChange] types; the list filters as the user types, there is nothing to submit,
 * - [close] lowers the field **and clears the query**, so the library can never stay filtered by text
 *   that is no longer on screen.
 */
internal data class LibrarySearchState(
    val isActive: Boolean = false,
    val query: String = "",
) {
    fun open(): LibrarySearchState = copy(isActive = true, query = "")

    fun onQueryChange(value: String): LibrarySearchState = copy(query = value)

    fun close(): LibrarySearchState = copy(isActive = false, query = "")
}

/**
 * How the search state survives a rotation.
 *
 * A `listSaver` because the saved value is exactly two primitives — a flag and the raw text — and the text
 * is whatever the user typed: encoding it into one string with a separator would need an escape rule for
 * that separator, which is a parser nobody needs. `rememberSaveable` can store lists of primitives.
 */
internal val LibrarySearchStateSaver: Saver<LibrarySearchState, Any> = listSaver(
    save = { listOf(it.isActive, it.query) },
    restore = { LibrarySearchState(isActive = it[0] as Boolean, query = it[1] as String) },
)
