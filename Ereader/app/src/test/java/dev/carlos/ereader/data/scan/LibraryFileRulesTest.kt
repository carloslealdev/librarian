package dev.carlos.ereader.data.scan

import dev.carlos.ereader.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * JVM tests for the scan classification rules (S2, S7).
 *
 * The scanner itself needs a device (DocumentFile + ContentResolver, verified in T6), but
 * everything it *decides* — which files count as books, which folders are walked and which
 * primary key a document gets — lives in plain functions, so it is tested here for real.
 */
class LibraryFileRulesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `detects epub and pdf case insensitively`() {
        assertEquals(BookFormat.EPUB, LibraryFileRules.formatOf("dune.epub"))
        assertEquals(BookFormat.PDF, LibraryFileRules.formatOf("dune.pdf"))
        assertEquals(BookFormat.EPUB, LibraryFileRules.formatOf("DUNE.EPUB"))
        assertEquals(BookFormat.PDF, LibraryFileRules.formatOf("Dune.PdF"))
    }

    @Test
    fun `ignores unsupported extensions, missing names and extensionless files`() {
        assertNull(LibraryFileRules.formatOf("notes.txt"))
        assertNull(LibraryFileRules.formatOf("archive.epub.zip"))
        assertNull(LibraryFileRules.formatOf("README"))
        assertNull(LibraryFileRules.formatOf("book."))
        assertNull(LibraryFileRules.formatOf(""))
        assertNull(LibraryFileRules.formatOf(null))
    }

    @Test
    fun `classifies the real file names found in a granted folder`() {
        val folder = tempFolder.newFolder("Books")
        listOf("Clean Code.EPUB", "design-patterns.pdf", "notes.md", ".trashed-book.pdf")
            .forEach { folder.resolve(it).writeText("x") }

        val scanned = folder.listFiles().orEmpty()
            .filter { LibraryFileRules.shouldScanFile(it.name) }
            .map { it.name }
            .sorted()

        assertEquals(listOf("Clean Code.EPUB", "design-patterns.pdf"), scanned)
    }

    @Test
    fun `hidden files are skipped even when the extension is supported`() {
        assertTrue(LibraryFileRules.isHidden(".dune.epub"))
        assertFalse(LibraryFileRules.isHidden("dune.epub"))
        assertFalse(LibraryFileRules.shouldScanFile(".dune.epub"))
        assertTrue(LibraryFileRules.shouldScanFile("dune.epub"))
        assertFalse(LibraryFileRules.shouldScanFile("dune.txt"))
        assertFalse(LibraryFileRules.shouldScanFile(null))
    }

    @Test
    fun `recurses into visible subfolders only`() {
        assertTrue(LibraryFileRules.shouldVisitDirectory("Sci-Fi"))
        assertFalse(LibraryFileRules.shouldVisitDirectory(".thumbnails"))
        assertFalse(LibraryFileRules.shouldVisitDirectory(null))
    }

    @Test
    fun `id is the sha1 hex of the uri and stable across calls`() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3ABooks/" +
            "document/primary%3ABooks%2Fclean-code.epub"

        // Pre-computed with `printf '%s' "<uri>" | sha1sum`: a rescan of the same document
        // must map to the same primary key, so the hash is part of the contract.
        assertEquals("1bb635a79d1192edc3420f3ccb98c236a23185c0", LibraryFileRules.stableId(uri))
        assertEquals(LibraryFileRules.stableId(uri), LibraryFileRules.stableId(uri))
        assertNotEquals(LibraryFileRules.stableId(uri), LibraryFileRules.stableId("$uri.bak"))

        val short = LibraryFileRules.stableId("content://x")
        assertEquals(40, short.length)
        assertTrue(short.all { it in '0'..'9' || it in 'a'..'f' })
    }
}
