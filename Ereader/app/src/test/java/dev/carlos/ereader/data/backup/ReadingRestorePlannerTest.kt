package dev.carlos.ereader.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The replace-all planner (M6/T11, S11 rule 3 + the confirmation dialog's counts).
 *
 * WHAT it is: the pure decision half of the restore. It takes the library as it is now plus the decoded
 * backup and answers three questions with no database in sight — which current book each backup entry
 * belongs to, which entries belong to no book, and what the confirmation dialog has to say about it.
 *
 * WHY it is pure and separate from the transaction: these are the rules the user is asked to approve
 * ("N records wiped, M loaded"), and S11 puts them behind a confirmation for a reason — a wrong match
 * loads one book's bookmarks onto another. Testing the rules here means a device is not needed to know
 * whether the counts and the matching are right; the transaction that executes them is pinned separately
 * (the repository test and the real-SQLite probe).
 */
class ReadingRestorePlannerTest {

    private val currentDuneEpub = CurrentLibraryBook(
        id = "b1",
        title = "Dune",
        author = "Frank Herbert",
        format = "EPUB",
    )
    private val currentHobbitPdf = CurrentLibraryBook(
        id = "b2",
        title = "The Hobbit",
        author = "J. R. R. Tolkien",
        format = "PDF",
    )
    private val currentDunePdf = CurrentLibraryBook(
        id = "b3",
        title = "Dune",
        author = "Frank Herbert",
        format = "PDF",
    )

    private val snapshot = LibraryReadingSnapshot(
        books = listOf(currentDuneEpub, currentHobbitPdf, currentDunePdf),
        bookmarkCount = 2,
        annotationCount = 1,
    )

    private val duneEpubBackup = BackupBookReading(
        title = "Dune",
        author = "Frank Herbert",
        format = "EPUB",
        progressPercent = 42,
        lastPage = 7,
        locator = "LOCATOR-DUNE",
        lastOpenedEpochDay = 20_600L,
        readingStatus = "READING",
        bookmarks = listOf(
            BackupBookmark(locator = "B1", label = "Chapter 1", createdAtEpochDay = 20_500L),
            BackupBookmark(locator = "B2", label = "Chapter 9", createdAtEpochDay = 20_501L),
        ),
        annotations = listOf(
            BackupAnnotation(locator = "A1", selectedText = "the sea", note = null, createdAtEpochDay = 20_502L),
        ),
    )

    @Test
    fun `every current book is reset and every backup entry is matched to its book`() {
        val plan = ReadingRestorePlanner.plan(
            snapshot = snapshot,
            backup = ReadingBackup(exportedAtEpochDay = 20_612L, books = listOf(duneEpubBackup)),
        )

        // S11: "reset the reading data of every current book to its defaults" — every current book, not
        // only the matched ones: an unmatched book must not keep reading data the restore just promised
        // to replace.
        assertEquals(3, plan.resetBookCount)
        assertEquals(2, plan.wipedBookmarkCount)
        assertEquals(1, plan.wipedAnnotationCount)
        assertEquals(
            listOf(RestoreMatch(bookId = "b1", backup = duneEpubBackup)),
            plan.matches,
        )
        assertEquals("nothing to skip when every entry matched", emptyList<BackupBookReading>(), plan.unmatched)
    }

    @Test
    fun `a book is identified by title, author and format together`() {
        // The same title and author exist twice in this library with different formats (an EPUB and a
        // PDF of Dune): matching on (title, author) alone would load the EPUB's locator and bookmarks onto
        // the PDF.
        val plan = ReadingRestorePlanner.plan(
            snapshot = snapshot,
            backup = ReadingBackup(exportedAtEpochDay = 20_612L, books = listOf(duneEpubBackup)),
        )

        assertEquals(listOf("b1"), plan.matches.map { it.bookId })
        // …and the reverse direction: a backup entry for the same title/author in another format belongs
        // to no book in this library.
        val pdfEntry = duneEpubBackup.copy(format = "PDF", locator = null)
        val reversed = ReadingRestorePlanner.plan(
            snapshot = snapshot,
            backup = ReadingBackup(exportedAtEpochDay = 20_612L, books = listOf(pdfEntry)),
        )
        assertEquals(listOf("b3"), reversed.matches.map { it.bookId })
    }

    @Test
    fun `surrounding whitespace in a title does not break the match`() {
        // Titles and authors come from file metadata, which is not normalized on the way in; a backup made
        // on another device can carry a trailing space. Trimming is the only tolerance applied — the rest
        // of the comparison stays exact so two really different books cannot collapse into one.
        val spaced = duneEpubBackup.copy(title = "  Dune ", author = "Frank Herbert\n")

        val plan = ReadingRestorePlanner.plan(
            snapshot = snapshot,
            backup = ReadingBackup(exportedAtEpochDay = 20_612L, books = listOf(spaced)),
        )

        assertEquals(listOf("b1"), plan.matches.map { it.bookId })
    }

    @Test
    fun `backup entries with no matching book are skipped and reported`() {
        val missing = duneEpubBackup.copy(title = "A Book Deleted Since", author = "Nobody", format = "EPUB")
        val otherFormat = currentHobbitPdf.let { hobbit ->
            duneEpubBackup.copy(title = hobbit.title, author = hobbit.author, format = "EPUB")
        }

        val plan = ReadingRestorePlanner.plan(
            snapshot = snapshot,
            backup = ReadingBackup(exportedAtEpochDay = 20_612L, books = listOf(duneEpubBackup, missing, otherFormat)),
        )

        assertEquals(listOf("b1"), plan.matches.map { it.bookId })
        // S11: "backup entries with no matching book are skipped and reported" — reported means the plan
        // keeps them, so the UI can say how many were left out instead of quietly dropping rows.
        assertEquals(listOf(missing, otherFormat), plan.unmatched)
        assertEquals(2, plan.skippedCount)
        // Skipped entries contribute nothing to the load count: those records are simply not restored.
        assertEquals(1, plan.loadedBookCount)
        assertEquals(2, plan.loadedBookmarkCount)
        assertEquals(1, plan.loadedAnnotationCount)
    }

    @Test
    fun `the confirmation counts sum books, bookmarks and annotations as records`() {
        val missing = duneEpubBackup.copy(title = "A Book Deleted Since", author = "Nobody", format = "EPUB")

        val plan = ReadingRestorePlanner.plan(
            snapshot = snapshot,
            backup = ReadingBackup(exportedAtEpochDay = 20_612L, books = listOf(duneEpubBackup, missing)),
        )

        // S11 rule 3: "a confirmation dialog showing how many records get wiped and how many load". The
        // counts are what the user approves, so they must be the whole story: three books reset + two
        // bookmarks + one annotation wiped; one book + two bookmarks + one annotation loaded.
        assertEquals(6, plan.wipedRecordCount)
        assertEquals(4, plan.loadedRecordCount)
        assertEquals(1, plan.skippedCount)
        // A plan with nothing to load is still a legitimate wipe-everything (S11's replace-all), and its
        // counts must be zero rather than absent.
        val wipeOnly = ReadingRestorePlanner.plan(
            snapshot = snapshot,
            backup = ReadingBackup(exportedAtEpochDay = 20_612L, books = emptyList()),
        )
        assertEquals(6, wipeOnly.wipedRecordCount)
        assertEquals(0, wipeOnly.loadedRecordCount)
        assertEquals(0, wipeOnly.skippedCount)
    }

    @Test
    fun `duplicate current books and duplicate entries resolve deterministically`() {
        // Two scans of two copies of one file can legitimately put two rows with one metadata triple in
        // front of the planner, and a backup can carry the same triple twice. The rule is "each entry claims
        // the first unclaimed book, current books in id order", because the alternative — the plan depending
        // on list order — would restore different rows on different runs.
        val duplicateCurrent = LibraryReadingSnapshot(
            books = listOf(currentDuneEpub, currentDuneEpub.copy(id = "b9"), currentHobbitPdf),
            bookmarkCount = 0,
            annotationCount = 0,
        )

        val plan = ReadingRestorePlanner.plan(
            snapshot = duplicateCurrent,
            backup = ReadingBackup(exportedAtEpochDay = 20_612L, books = listOf(duneEpubBackup, duneEpubBackup)),
        )

        // Two books, two entries: both duplicates get the same reading data, which is what the user sees in
        // the library anyway (two rows of one book).
        assertEquals(listOf("b1", "b9"), plan.matches.map { it.bookId })
        assertEquals(emptyList<BackupBookReading>(), plan.unmatched)

        // The library list order is not the rule — the id order is, so a shuffled list plans the same.
        val shuffled = ReadingRestorePlanner.plan(
            snapshot = duplicateCurrent.copy(books = duplicateCurrent.books.reversed()),
            backup = ReadingBackup(exportedAtEpochDay = 20_612L, books = listOf(duneEpubBackup, duneEpubBackup)),
        )
        assertEquals(listOf("b1", "b9"), shuffled.matches.map { it.bookId })

        // …and an entry with no unclaimed book left is skipped and reported, never written twice onto one
        // row (the second write would silently decide the restored state).
        val single = ReadingRestorePlanner.plan(
            snapshot = LibraryReadingSnapshot(books = listOf(currentDuneEpub), bookmarkCount = 0, annotationCount = 0),
            backup = ReadingBackup(exportedAtEpochDay = 20_612L, books = listOf(duneEpubBackup, duneEpubBackup)),
        )
        assertEquals(listOf("b1"), single.matches.map { it.bookId })
        assertEquals(listOf(duneEpubBackup), single.unmatched)
    }

    @Test
    fun `an empty library has nothing to wipe and every entry is skipped`() {
        val plan = ReadingRestorePlanner.plan(
            snapshot = LibraryReadingSnapshot(books = emptyList(), bookmarkCount = 0, annotationCount = 0),
            backup = ReadingBackup(exportedAtEpochDay = 20_612L, books = listOf(duneEpubBackup)),
        )

        assertEquals(0, plan.resetBookCount)
        assertEquals(0, plan.wipedRecordCount)
        assertEquals(0, plan.loadedRecordCount)
        assertEquals(1, plan.skippedCount)
        assertTrue("no book can be matched in an empty library", plan.matches.isEmpty())
    }
}
