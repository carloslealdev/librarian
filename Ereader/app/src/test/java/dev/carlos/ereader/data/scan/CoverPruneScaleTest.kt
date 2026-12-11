package dev.carlos.ereader.data.scan

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The 1,200-file scale probe for the orphan cover prune (M6/T16, S15/R26 "covers cached on disk"; the rule
 * itself is T15/S14).
 *
 * WHY this exists: `pruneCovers` runs on **every** rescan and every book delete, and at R26's library size it
 * walks a directory with 1,000+ entries. `CoverPruneTest` pins what the rule deletes; this one pins that the
 * rule still deletes exactly the right files when the folder is full size, and prints how long the walk takes.
 *
 * ASSERTED (deterministic): with 1,200 live covers and 50 orphans, exactly the 50 orphans are deleted and the
 * 1,200 live files plus every non-cover entry survive; a second pass deletes nothing (the prune is idempotent,
 * so a rescan that changes nothing does not churn the folder).
 *
 * ONLY REPORTED (printed with a `T16-SCALE` prefix): wall-clock milliseconds for the walk and the deletes.
 *
 * WHAT THESE NUMBERS ARE NOT: `java.io.File` on a JVM temp folder is not `filesDir` on flash. The syscall and
 * inode costs that dominate a device are absent here, so the printed time is a floor, not a device estimate.
 * The count is the only portable fact.
 */
class CoverPruneScaleTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `1200 live covers and 50 orphans prune to exactly the orphans in one pass`() {
        val dir = File(tempFolder.root, LibraryScanner.COVERS_DIR_NAME).apply { mkdirs() }
        val liveIds = (0 until LIBRARY_SIZE).map { "scale-" + it.toString().padStart(4, '0') }.toSet()
        liveIds.forEach { id -> File(dir, "$id${LibraryScanner.COVER_EXTENSION}").writeBytes(BYTES) }
        val orphans = (0 until ORPHAN_COUNT).map { gone -> File(dir, "gone-$gone.jpg").apply { writeBytes(BYTES) } }
        // Entries the rule must never touch, mixed into the same full-size folder.
        val foreign = listOf(
            File(dir, "index.txt").apply { writeText("not ours") },
            File(dir, "pending.jpg.tmp").apply { writeBytes(BYTES) },
            File(dir, "SHOUTING.JPG").apply { writeBytes(BYTES) },
            File(dir, "gone-directory.jpg").apply { mkdirs() },
        )

        val start = System.nanoTime()
        val deleted = pruneCoverFiles(dir, keepBookIds = liveIds)
        val elapsedMillis = (System.nanoTime() - start) / 1_000_000.0

        println(
            "T16-SCALE prune covers entries=${ledgerEntries(dir)} live=${liveIds.size} " +
                "orphans=$ORPHAN_COUNT deleted=$deleted ms=${millis(elapsedMillis)}",
        )
        assertEquals("exactly the orphans are deleted", ORPHAN_COUNT, deleted)
        assertEquals("every orphan file is gone", 0, orphans.count { it.exists() })
        assertEquals(
            "and every live cover is still there",
            LIBRARY_SIZE,
            liveIds.count { File(dir, it + LibraryScanner.COVER_EXTENSION).exists() },
        )
        foreign.forEach { entry ->
            assertTrue("never ours to delete: ${entry.name}", entry.exists())
        }

        // Idempotent: the next rescan finds nothing to do, which is the steady state of a healthy library.
        val secondStart = System.nanoTime()
        val secondPass = pruneCoverFiles(dir, keepBookIds = liveIds)
        val secondMillis = (System.nanoTime() - secondStart) / 1_000_000.0
        println("T16-SCALE prune covers (second pass) deleted=$secondPass ms=${millis(secondMillis)}")
        assertEquals("a second pass has nothing to delete", 0, secondPass)
        assertTrue("the folder still holds every live cover", File(dir, "scale-0000.jpg").exists())
    }

    /** How many entries the walk saw, printed so a reviewer can relate the time to the folder size. */
    private fun ledgerEntries(dir: File): Int = dir.listFiles()?.size ?: 0

    /** Two decimals with a dot, whatever the machine's locale (the printed numbers feed the report). */
    private fun millis(value: Double): String = String.format(java.util.Locale.ROOT, "%.2f", value)

    private companion object {
        /** Past the S15/R26 threshold of 1,000 books. */
        const val LIBRARY_SIZE = 1_200
        const val ORPHAN_COUNT = 50

        /** A cover file's bytes are irrelevant to the prune; only its name is. */
        val BYTES = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
    }
}
