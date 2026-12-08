package dev.carlos.ereader.data.local

import dev.carlos.ereader.data.ReadingStatus
import dev.carlos.ereader.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * JVM tests for the rescan merge (S4, PRD R13 backing S2).
 *
 * Why these cases: a rescan must never cost the user their place in a book. The scanner
 * produces a brand-new row for every file it finds (fresh metadata, fresh "added" day), so
 * the merge is the only thing standing between a rescan and lost reading state. The tests
 * assert whole rows, not single fields, because a regression in *any* column is a user-visible
 * bug: wrong metadata or reset progress.
 */
class ReadingStateMergeTest {

    @Test
    fun `new book keeps the scanned row untouched`() {
        val scanned = scannedEntity(id = "new-book", addedAtEpochDay = 20_000L)

        val merged = mergeReadingState(scanned, existing = null)

        assertEquals(scanned, merged)
        assertEquals(0, merged.progressPercent)
        assertEquals(null, merged.lastOpenedEpochDay)
        assertEquals(0, merged.lastPage)
        assertEquals(null, merged.locator)
        // A first-seen book starts at "auto" (S9): its status is derived until the user marks it.
        assertEquals(null, merged.readingStatus)
    }

    @Test
    fun `existing book keeps its reading state`() {
        val scanned = scannedEntity(id = "known-book", addedAtEpochDay = 20_500L)
        val existing = scannedEntity(id = "known-book", addedAtEpochDay = 19_000L).copy(
            progressPercent = 42,
            lastOpenedEpochDay = 20_400L,
            lastPage = 17,
            locator = EPUB_LOCATOR,
        )

        val merged = mergeReadingState(scanned, existing)

        // Reading state is the user's, not the scan's: it survives verbatim.
        assertEquals(42, merged.progressPercent)
        assertEquals(20_400L, merged.lastOpenedEpochDay)
        assertEquals(17, merged.lastPage)
        // The EPUB position is reading state too (M4/T3): a rescan must not drop it, or every
        // scanned book would reopen at page one and "resume exactly" (R13) would hold only by luck.
        assertEquals(EPUB_LOCATOR, merged.locator)
        // "Added" means first seen, so a rescan must not pretend the book is new.
        assertEquals(19_000L, merged.addedAtEpochDay)
    }

    @Test
    fun `existing book keeps its anti-spoiler height`() {
        // M5/T3, S3: the mask height is per-book user state, exactly like the resume position. A
        // rescan must not reset it, or every rescan would snap the filter back to the default and
        // the "persisted per book" promise would hold only between rescans.
        val scanned = scannedEntity(id = "known-book", addedAtEpochDay = 20_500L)
        val existing = scannedEntity(id = "known-book", addedAtEpochDay = 19_000L).copy(
            spoilerHeightFraction = 0.4f,
        )

        val merged = mergeReadingState(scanned, existing)

        assertEquals(0.4f, merged.spoilerHeightFraction!!, 1e-4f)
    }

    @Test
    fun `existing book keeps its reading status override`() {
        // M6/T9, S9: the reading status is a manual choice about the user's own reading, so no scan can
        // know it. Dropping it here would reset every hand-marked book on the next rescan — the same
        // class of bug the rest of this file exists to forbid, on the newest column.
        val scanned = scannedEntity(id = "known-book", addedAtEpochDay = 20_500L)
        val existing = scannedEntity(id = "known-book", addedAtEpochDay = 19_000L).copy(
            readingStatus = ReadingStatus.FINISHED.name,
        )

        val merged = mergeReadingState(scanned, existing)

        assertEquals(ReadingStatus.FINISHED.name, merged.readingStatus)
    }

    @Test
    fun `existing book takes its metadata from the scan`() {
        val scanned = BookEntity(
            id = "known-book",
            uri = "content://tree/books/re-edited.pdf",
            title = "Fixed Title",
            author = "Real Author",
            language = "en",
            format = BookFormat.PDF.name,
            fileSizeBytes = 2_048L,
            coverPath = "/covers/known-book-v2.jpg",
            addedAtEpochDay = 20_500L,
        )
        val existing = BookEntity(
            id = "known-book",
            uri = "content://tree/books/old-name.pdf",
            title = "old-file-name",
            author = "",
            language = "",
            format = BookFormat.PDF.name,
            fileSizeBytes = 1_024L,
            coverPath = "/covers/known-book.jpg",
            progressPercent = 42,
            lastOpenedEpochDay = 20_400L,
            lastPage = 17,
            supported = true,
            addedAtEpochDay = 19_000L,
        )

        val merged = mergeReadingState(scanned, existing)

        // Everything the file itself says comes from the fresh scan (rename, resize, new cover).
        assertEquals("content://tree/books/re-edited.pdf", merged.uri)
        assertEquals("Fixed Title", merged.title)
        assertEquals("Real Author", merged.author)
        assertEquals("en", merged.language)
        assertEquals("/covers/known-book-v2.jpg", merged.coverPath)
        assertEquals(2_048L, merged.fileSizeBytes)
        // Reading state still comes from the existing row.
        assertEquals(42, merged.progressPercent)
        assertEquals(20_400L, merged.lastOpenedEpochDay)
        assertEquals(17, merged.lastPage)
        assertEquals(19_000L, merged.addedAtEpochDay)
    }

    @Test
    fun `unsupported flag comes from the scan`() {
        val scanned = scannedEntity(id = "broken-book").copy(supported = false)
        val existing = scannedEntity(id = "broken-book").copy(
            progressPercent = 10,
            lastPage = 3,
            supported = true,
        )

        val merged = mergeReadingState(scanned, existing)

        // Supportability is a property of the current file, not of the user's history:
        // a file that broke is presented as unsupported even if it used to open fine.
        assertFalse(merged.supported)
        // ...while the rest of the reading state is still preserved.
        assertEquals(10, merged.progressPercent)
        assertEquals(3, merged.lastPage)
    }

    @Test
    fun `an epub book without a stored locator stays without one`() {
        val scanned = scannedEntity(id = "known-book").copy(format = BookFormat.EPUB.name)
        val existing = scannedEntity(id = "known-book").copy(
            format = BookFormat.EPUB.name,
            progressPercent = 0,
        )

        val merged = mergeReadingState(scanned, existing)

        // Never opened in the EPUB reader: the column keeps its default and the reader starts at
        // the beginning, which it reads as "no stored position" (null), not as "position 0".
        assertEquals(null, merged.locator)
    }

    @Test
    fun `the scanned locator never overrides the stored one`() {
        // The scanner cannot know a reading position, but the merge must not depend on that: if a
        // future scan ever produced a locator, the user's own position still wins.
        val scanned = scannedEntity(id = "known-book").copy(locator = "/OEBPS/chapter1.xhtml")
        val existing = scannedEntity(id = "known-book").copy(locator = EPUB_LOCATOR)

        val merged = mergeReadingState(scanned, existing)

        assertEquals(EPUB_LOCATOR, merged.locator)
    }

    @Test
    fun `merge does not mutate its inputs`() {
        val scanned = scannedEntity(id = "known-book")
        val existing = scannedEntity(id = "known-book").copy(progressPercent = 42, lastPage = 17)

        mergeReadingState(scanned, existing)

        // The DAO reuses the map it built from the query, so the merge must stay pure.
        assertEquals(0, scanned.progressPercent)
        assertEquals(0, scanned.lastPage)
        assertEquals(42, existing.progressPercent)
        assertEquals(17, existing.lastPage)
    }

    private companion object {
        /** A realistic Readium locator blob, as the EPUB reader stores it (M4/T3, S2). */
        const val EPUB_LOCATOR =
            """{"href":"/OEBPS/chapter3.xhtml","type":"application/xhtml+xml",""" +
                """"locations":{"progression":0.42,"totalProgression":0.42}}"""
    }

    /** A row as the scanner produces it: fresh metadata, no reading state yet. */
    private fun scannedEntity(
        id: String,
        addedAtEpochDay: Long = 20_000L,
    ): BookEntity = BookEntity(
        id = id,
        uri = "content://tree/books/$id.pdf",
        title = "scanned-$id",
        author = "",
        language = "",
        format = BookFormat.PDF.name,
        fileSizeBytes = 1_024L,
        coverPath = "/covers/$id.jpg",
        addedAtEpochDay = addedAtEpochDay,
    )
}
