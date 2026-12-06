package dev.carlos.ereader.ui.reader

import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * JVM tests for the reader's book snapshot (M3/T4, follow-up from the T2 review).
 *
 * Why this exists: the reader used to resolve its book reactively from the library list, which is a
 * Room Flow. A rescan re-emits that list while the reader is open, so the reader could see a
 * different book (a rescan can change the file's URI) or no book at all (the file was removed from
 * the folder) and drop into the error state for a document it was already displaying.
 */
class BookSnapshotTest {

    private fun book(
        id: String = "book-1",
        title: String = "Dune",
        uri: String = "content://books/dune.pdf",
        lastPage: Int = 12,
    ) = Book(
        id = id,
        uri = uri,
        title = title,
        author = "Frank Herbert",
        language = "en",
        format = BookFormat.PDF,
        fileSizeLabel = "1.2 MB",
        lastPage = lastPage,
    )

    @Test
    fun `nothing is latched while the library has not emitted the book`() {
        val snapshot = BookSnapshot()

        assertNull(snapshot.value)
        assertNull(snapshot.offer(null))
        assertNull(snapshot.value)
    }

    @Test
    fun `the first book the reader sees becomes the snapshot`() {
        val snapshot = BookSnapshot()
        val launched = book()

        assertSame(launched, snapshot.offer(launched))
        assertSame(launched, snapshot.value)
    }

    @Test
    fun `the resume page of the snapshot is the one the reader launched with`() {
        val snapshot = BookSnapshot()
        snapshot.offer(book(lastPage = 12))

        // A later recomposition of the library (a rescan reporting fresh progress) must not move the
        // page under the reader: the snapshot is "the book as it was when the user tapped it".
        snapshot.offer(book(lastPage = 0))

        assertEquals(12, snapshot.value?.lastPage)
    }

    @Test
    fun `a rescan cannot swap the book under an open reader`() {
        val snapshot = BookSnapshot()
        val launched = book(uri = "content://books/dune-old.pdf")
        snapshot.offer(launched)

        // Same id (the id is the file's URI hash, but a moved/renamed file can keep the row while the
        // scanner rewrites the URI) — the reader keeps reading the file it opened.
        snapshot.offer(book(uri = "content://books/dune-new.pdf"))

        assertEquals("content://books/dune-old.pdf", snapshot.value?.uri)
    }

    @Test
    fun `a book that disappears from the library does not empty the snapshot`() {
        val snapshot = BookSnapshot()
        val launched = book()
        snapshot.offer(launched)

        // The file was deleted from the folder: the row is gone, yet the reader must keep showing
        // (and keep persisting the position of) the document it already has open.
        snapshot.offer(null)

        assertSame(launched, snapshot.value)
    }
}
