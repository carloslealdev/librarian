package dev.carlos.ereader.data.backup

/**
 * A book of the current library, as the restore planner needs it (M6/T11, S11 rule 3).
 *
 * Only the matching key and the id: the planner decides *which* book a backup entry belongs to, and the
 * transaction writes the values. Keeping this narrow is what makes "a book is (title, author, format)"
 * visible in one place.
 */
data class CurrentLibraryBook(
    val id: String,
    val title: String,
    val author: String,
    val format: String,
)

/**
 * The library as the replace-all is about to find it.
 *
 * The counts are what the confirmation dialog promises to wipe. They are read in the same pass that plans
 * the restore, so the numbers the user approves are the numbers the transaction saw.
 */
data class LibraryReadingSnapshot(
    val books: List<CurrentLibraryBook>,
    val bookmarkCount: Int,
    val annotationCount: Int,
)

/** One backup entry that found its book. */
data class RestoreMatch(
    val bookId: String,
    val backup: BackupBookReading,
)

/**
 * What a restore is about to do (S11 rule 3), computed without touching the database.
 *
 * WHY it exists as a value at all: the user approves it. S11 decided a confirmation dialog that shows "how
 * many records get wiped and how many load", and a dialog built from the same plan the transaction executes
 * cannot promise one thing and do another.
 */
data class RestorePlan(
    val matches: List<RestoreMatch>,
    /** Backup entries with no matching book: skipped, and reported so the user knows what stayed behind. */
    val unmatched: List<BackupBookReading>,
    /** Every current book is reset, matched or not (S11: "the reading data of every current book"). */
    val resetBookCount: Int,
    val wipedBookmarkCount: Int,
    val wipedAnnotationCount: Int,
) {
    /**
     * The records the restore wipes: one reading-data row per current book, plus every bookmark and
     * annotation row.
     *
     * WHY a book counts as one record and not as five columns: the dialog counts what the user loses, and
     * one book's reading data (progress, resume page, locator, last-opened day, status) is one thing to
     * them — the reset writes it or it does not.
     */
    val wipedRecordCount: Int
        get() = resetBookCount + wipedBookmarkCount + wipedAnnotationCount

    /** The books the backup restores values onto. */
    val loadedBookCount: Int get() = matches.size

    val loadedBookmarkCount: Int get() = matches.sumOf { it.backup.bookmarks.size }

    val loadedAnnotationCount: Int get() = matches.sumOf { it.backup.annotations.size }

    /** The records the restore loads: matched books + their bookmarks + their annotations. */
    val loadedRecordCount: Int
        get() = loadedBookCount + loadedBookmarkCount + loadedAnnotationCount

    /** Backup entries left out because their book is not in this library. */
    val skippedCount: Int get() = unmatched.size
}

/**
 * The replace-all decision (S11 rule 3): which backup entry belongs to which current book.
 *
 * WHY a pure object and not part of the DAO: this is the rule the confirmation dialog is about, and S11 asks
 * for a pure-JVM core exactly so a device is not needed to know whether a restore would land on the right
 * books. The transaction in `BackupRestoreDao` calls this and then executes the plan.
 *
 * The matching rule, in full:
 *  - **(title, author, format), all three.** URI and id are device-specific (S11 rule 1); the format is part
 *    of the identity because the same book can exist as an EPUB and a PDF here.
 *  - **Titles and authors are trimmed, and nothing else is normalized.** Metadata is not normalized on the
 *    way in, so a trailing space must not cost a book its bookmarks — but case folding or punctuation
 *    stripping could merge two genuinely different books into one.
 *  - **One entry per book, in a deterministic order.** Each entry claims the first unclaimed current book
 *    with its key (current books ordered by id), and an entry with no unclaimed book left is skipped. Two
 *    rows with one metadata triple can exist (two scans of two copies of a file) and a backup can carry the
 *    same triple twice; without this rule the restored state would depend on iteration order.
 */
/**
 * The identity of a book in a backup (S11 rule 1): (title, author, format), trimmed.
 *
 * WHY it is a top-level type and not a private one inside [ReadingRestorePlanner]: the shelf restore
 * (M9/T2, S7) resolves its links against the library with the very same key. A shelf link that matched a
 * different book than the reading data would put the user's bookmark on one copy and their spine on
 * another.
 */
internal data class BookIdentityKey(val title: String, val author: String, val format: String) {
    companion object {
        fun of(title: String, author: String, format: String) =
            BookIdentityKey(title = title.trim(), author = author.trim(), format = format.trim())
    }
}

object ReadingRestorePlanner {

    fun plan(snapshot: LibraryReadingSnapshot, backup: ReadingBackup): RestorePlan {
        // Current books by id, so a shuffled library list plans identically.
        val availableIds = mutableMapOf<BookIdentityKey, ArrayDeque<String>>()
        snapshot.books.sortedBy { it.id }.forEach { book ->
            availableIds.getOrPut(BookIdentityKey.of(book.title, book.author, book.format)) { ArrayDeque() }
                .addLast(book.id)
        }

        val matches = mutableListOf<RestoreMatch>()
        val unmatched = mutableListOf<BackupBookReading>()
        backup.books.forEach { entry ->
            val bookId = availableIds[BookIdentityKey.of(entry.title, entry.author, entry.format)]?.removeFirstOrNull()
            if (bookId == null) {
                unmatched += entry
            } else {
                matches += RestoreMatch(bookId = bookId, backup = entry)
            }
        }

        return RestorePlan(
            matches = matches,
            unmatched = unmatched,
            // Every current book, matched or not: an unmatched book must not keep the reading data the
            // restore just promised to replace (S11 rule 3).
            resetBookCount = snapshot.books.size,
            wipedBookmarkCount = snapshot.bookmarkCount,
            wipedAnnotationCount = snapshot.annotationCount,
        )
    }

}
