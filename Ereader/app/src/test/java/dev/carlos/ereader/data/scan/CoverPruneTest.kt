package dev.carlos.ereader.data.scan

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * JVM tests for the orphan cover prune (M6/T15, S14 "prune orphan cover JPEGs in filesDir/covers").
 *
 * WHY these exist: the cover cache is written by every scan and read by every card, and until this rule nothing
 * ever deleted from it — one file per book the user ever had, forever. The fix is a `delete` loop over a directory
 * the app *owns*, which is exactly the kind of code that can be written one character too broadly: a
 * `deleteRecursively()` on the folder, or a "delete everything that is not in this scan's result", takes the
 * covers of live books with it and the library turns into placeholders.
 *
 * So both directions are pinned here, on a real temporary directory: the orphan JPEG goes, and a live book's cover
 * — and every non-cover entry — survives.
 *
 * The rule is tested through [pruneCoverFiles], the function [LibraryScanner.pruneCovers] delegates to:
 * `LibraryScanner` needs a `Context` for `coverDir`, which a JVM test does not have.
 */
class CoverPruneTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `an orphan cover jpeg is deleted`() {
        val dir = coversDir()
        val orphan = file("gone-book.jpg")

        val deleted = pruneCoverFiles(dir, keepBookIds = setOf("live-book"))

        assertFalse("an orphan cover must be deleted", orphan.exists())
        assertEquals(1, deleted)
    }

    @Test
    fun `a live book's cover survives`() {
        val dir = coversDir()
        val live = file("live-book.jpg")
        file("gone-book.jpg")

        val deleted = pruneCoverFiles(dir, keepBookIds = setOf("live-book"))

        // The direction a `deleteRecursively` would break: the live cover is the whole point of the cache.
        assertTrue("a live book's cover must survive the prune", live.exists())
        assertEquals("only the orphan counts as deleted", 1, deleted)
    }

    @Test
    fun `nothing is deleted when every cover belongs to a live book`() {
        val dir = coversDir()
        val first = file("book-1.jpg")
        val second = file("book-2.jpg")

        val deleted = pruneCoverFiles(dir, keepBookIds = setOf("book-1", "book-2"))

        assertTrue(first.exists())
        assertTrue(second.exists())
        assertEquals(0, deleted)
    }

    @Test
    fun `entries that are not cover jpegs are left alone`() {
        val dir = coversDir()
        val notes = file("notes.txt")
        val upperCase = file("live-book.JPG")
        val noExtension = file("live-book")
        val directoryNamedLikeACover = File(dir, "live-book-dir.jpg").apply { mkdirs() }
        file("gone-book.jpg")

        pruneCoverFiles(dir, keepBookIds = setOf("live-book"))

        // Only the app's own naming convention (`<id>.jpg`) is ours to delete. A future index file, an
        // upper-case JPEG and a directory that happens to end in `.jpg` are somebody else's entries.
        assertTrue(notes.exists())
        assertTrue(upperCase.exists())
        assertTrue(noExtension.exists())
        assertTrue(directoryNamedLikeACover.exists())
    }

    @Test
    fun `a library with no books prunes every cover`() {
        val dir = coversDir()
        val first = file("book-1.jpg")
        val second = file("book-2.jpg")

        val deleted = pruneCoverFiles(dir, keepBookIds = emptySet())

        assertFalse(first.exists())
        assertFalse(second.exists())
        assertEquals(2, deleted)
    }

    @Test
    fun `a missing cover folder prunes nothing and does not throw`() {
        // The folder is created by the first scan; before that (or after a user clears app storage) it is absent.
        val missing = File(tempFolder.root, "not-created-yet")

        assertEquals(0, pruneCoverFiles(missing, keepBookIds = setOf("book-1")))
    }

    private fun coversDir(): File = tempFolder.newFolder("covers")

    private fun file(name: String): File = File(coversDirPath(), name).apply { writeBytes(byteArrayOf(1, 2, 3)) }

    /** The single `covers` folder each test creates; [TemporaryFolder] gives a fresh root per test. */
    private fun coversDirPath(): File = File(tempFolder.root, "covers")
}
