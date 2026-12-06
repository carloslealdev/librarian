package dev.carlos.ereader.data

import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.model.BookFormat
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * JVM tests for the entity -> UI model mapping (M2, extended by M3/T4 for the resume page).
 *
 * Why it matters: the reader resumes from [dev.carlos.ereader.model.Book.lastPage], which only
 * exists if this mapping carries it. A forgotten field here compiles fine and simply reopens every
 * book on page 1 — the exact regression this test forbids.
 */
class BookEntityMappingTest {

    private lateinit var previousLocale: Locale

    /**
     * [formatFileSize] formats with the JVM's default locale ("1.2 MB" in English, "1,2 MB" in
     * Spanish), so the assertions below pin one locale instead of depending on the machine.
     */
    @Before
    fun pinLocale() {
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(previousLocale)
    }

    private fun entity(
        lastPage: Int = 0,
        progressPercent: Int = 0,
        lastOpenedEpochDay: Long? = null,
        locator: String? = null,
    ) = BookEntity(
        id = "book-1",
        uri = "content://books/dune.pdf",
        title = "Dune",
        author = "Frank Herbert",
        language = "en",
        format = "PDF",
        fileSizeBytes = 1_258_291L,
        coverPath = "/covers/book-1.jpg",
        progressPercent = progressPercent,
        lastOpenedEpochDay = lastOpenedEpochDay,
        lastPage = lastPage,
        locator = locator,
        supported = true,
        addedAtEpochDay = 20_612_05L,
    )

    @Test
    fun `the resume page reaches the reader`() {
        val book = entity(lastPage = 42).toUiModel()

        assertEquals(42, book.lastPage)
    }

    @Test
    fun `the anti-spoiler height reaches the reader`() {
        // M5/T3, S3: the reader restores the mask from this value, and null must survive as null so
        // "never adjusted" (use the default) stays distinguishable from "explicitly set to zero".
        val stored = entity().copy(spoilerHeightFraction = 0.4f).toUiModel()

        assertEquals(0.4f, stored.spoilerHeightFraction!!, 1e-4f)
        assertEquals(null, entity().toUiModel().spoilerHeightFraction)
    }

    @Test
    fun `the rest of the reading state is mapped alongside the resume page`() {
        val book = entity(lastPage = 42, progressPercent = 35, lastOpenedEpochDay = 20_612_05L).toUiModel()

        assertEquals(35, book.progressPercent)
        assertEquals(20_612_05L, book.lastOpenedEpochDay)
    }

    @Test
    fun `the stored epub locator reaches the reader`() {
        val book = entity(locator = EPUB_LOCATOR).toUiModel()

        // The EPUB reader resumes from this blob (S2/R13): if the mapping dropped it, every EPUB
        // would reopen at the beginning while the column still held the right value.
        assertEquals(EPUB_LOCATOR, book.locator)
    }

    @Test
    fun `a book without a stored locator maps to no locator`() {
        val book = entity().toUiModel()

        assertEquals(null, book.locator)
    }

    @Test
    fun `file facts still map as before`() {
        val book = entity().toUiModel()

        assertEquals("book-1", book.id)
        assertEquals("content://books/dune.pdf", book.uri)
        assertEquals("Dune", book.title)
        assertEquals(BookFormat.PDF, book.format)
        assertEquals("1.2 MB", book.fileSizeLabel)
        assertEquals("/covers/book-1.jpg", book.coverPath)
    }

    private companion object {
        /** A Readium locator blob, the shape the EPUB reader writes into the column (M4/T3). */
        const val EPUB_LOCATOR =
            """{"href":"/OEBPS/chapter3.xhtml","type":"application/xhtml+xml",""" +
                """"locations":{"progression":0.42,"totalProgression":0.42}}"""
    }
}
