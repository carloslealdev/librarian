package dev.carlos.ereader.navigation

import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the reader route decision (M4/T2, verifier probe from the T1 verification).
 *
 * Why this exists: the branch that picks a reader used to live inline in `EreaderNavHost`, where a
 * unit test cannot reach it (it needs a NavHost, a Room ViewModel and a device). Pulling the rule
 * out as a pure function means the one thing that can silently break — a format mapping to the
 * wrong screen, or a missing book mapping to a real reader instead of the stub — is pinned here.
 *
 * The three cases are the three branches the NavHost had: no book, PDF, EPUB.
 */
class ReaderDestinationTest {

    private fun book(format: BookFormat) = Book(
        id = "book-1",
        uri = "content://books/file",
        title = "Dune",
        author = "Frank Herbert",
        language = "en",
        format = format,
        fileSizeLabel = "1.2 MB",
    )

    @Test
    fun `no book resolves to the informational stub`() {
        // The library Flow has not emitted the row yet, or a rescan removed it. Sending the user to
        // a real reader with no file would show a rendering error instead of an explanation.
        assertEquals(ReaderDestination.STUB, destinationFor(null))
    }

    @Test
    fun `a PDF book opens the PDF reader`() {
        assertEquals(ReaderDestination.PDF, destinationFor(book(BookFormat.PDF)))
    }

    @Test
    fun `an EPUB book opens the EPUB reader`() {
        assertEquals(ReaderDestination.EPUB, destinationFor(book(BookFormat.EPUB)))
    }

    @Test
    fun `a book without a file URI still routes by format`() {
        // Routing is a format decision only. The reader itself owns "there is no file to open"
        // (S7): it shows the missing-file message, which is more useful than the library stub.
        val noFile = Book(
            id = "book-2",
            uri = "",
            title = "Untitled",
            author = "",
            language = "en",
            format = BookFormat.EPUB,
            fileSizeLabel = "0 B",
        )

        assertEquals(ReaderDestination.EPUB, destinationFor(noFile))
    }
}
