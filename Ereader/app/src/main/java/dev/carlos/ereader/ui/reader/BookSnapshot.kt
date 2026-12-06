package dev.carlos.ereader.ui.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.carlos.ereader.model.Book

/**
 * The book a reader session was launched with (M3/T4, follow-up from the T2 review).
 *
 * Why a latch instead of reading the library: the NavHost resolves the book from
 * [dev.carlos.ereader.ui.library.LibraryViewModel]'s state, which is a Room Flow. A rescan (S4/S6)
 * re-emits that list while the reader is open, so a reader that re-resolved its book could
 * - swap the file underneath the user (a rescan may rewrite the row's URI), or
 * - lose the book entirely (the file was deleted from the folder) and fall into the error state
 *   for a document it is successfully displaying.
 *
 * A reading session is a snapshot by nature: the user tapped *that* book with *that* resume page.
 * The first non-null version wins and nothing later can change it, which makes the reader immune to
 * rescan churn without caching anything on the data layer.
 *
 * Plain Kotlin on purpose (no Compose state, no Android): the latch rule is what breaks, so it is
 * tested directly on the JVM ([dev.carlos.ereader.ui.reader.BookSnapshotTest]).
 */
class BookSnapshot {

    private var latched: Book? = null

    /** The book as it looked when the session started; null until the library emitted it once. */
    val value: Book? get() = latched

    /**
     * Offers the current library version of the book and returns the snapshot.
     *
     * Once a book is latched, [candidate] is ignored: metadata changes (a renamed file, a rescan
     * that reports new progress) and a vanished row must not reach an open reading session.
     */
    fun offer(candidate: Book?): Book? {
        if (latched == null && candidate != null) latched = candidate
        return latched
    }
}

/**
 * Remembers the book for the surrounding navigation destination.
 *
 * Why [remember] and not a ViewModel: the snapshot must live exactly as long as the destination
 * does, which is what `remember` inside a `composable { }` block already expresses. A process
 * death loses it, and that is fine — the library Flow emits again and the latch re-fills from the
 * (now authoritative) list before the user can notice.
 *
 * The list is only scanned until a book is latched: after that, re-emissions of a 1,000+ book
 * library cost nothing here (R26).
 */
@Composable
fun rememberBookSnapshot(bookId: String?, books: List<Book>): Book? {
    val snapshot = remember(bookId) { BookSnapshot() }
    snapshot.value?.let { return it }
    return snapshot.offer(if (bookId == null) null else books.firstOrNull { it.id == bookId })
}
