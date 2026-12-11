package dev.carlos.ereader.data.scan

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source tripwire for the dispatcher hop of the orphan-cover walk (M6/T16, FIX 3; verifier advisory A5).
 *
 * The T16 verification found the gap precisely: deleting `withContext(dispatcher)` from [pruneCoversOn] did fail the
 * BEHAVIOURAL test that runs the walk on a named dispatcher and asserts the thread — and that is the stronger test. But
 * the two source tripwires shipped alongside it never looked at `withContext` itself, so a reader of that file would
 * believe the hop was pinned when only its effect was.
 *
 * Why pin the line and not only the effect: the behavioural test calls `pruneCoversOn` directly. If someone later
 * copies the directory walk out of that helper and back into `pruneCovers` — leaving the helper intact and green — the
 * effect test still passes while production walks 1,204 entries on whatever thread the caller happens to be on.
 *
 * Comments are stripped first: this file's own KDoc names `withContext`, and a plain substring check would be satisfied
 * by its documentation (a trap this repository has hit before).
 */
class CoverPruneWiringContractTest {

    private val scannerFile = File("src/main/java/dev/carlos/ereader/data/scan/LibraryScanner.kt")

    private val code: String by lazy {
        assertTrue("not found: ${scannerFile.absolutePath}", scannerFile.isFile)
        scannerFile.readLines()
            .joinToString("\n") { it.substringBefore("//") }
            .replace(Regex("\\s+"), "")
    }

    @Test
    fun `the cover walk hops to the given dispatcher inside the helper`() {
        val start = code.indexOf("internalsuspendfunpruneCoversOn(")
        assertTrue("`pruneCoversOn` not found", start >= 0)
        val body = code.substring(start)
        assertTrue(
            "`pruneCoversOn` no longer wraps the walk in `withContext(dispatcher)`: the 1,204-entry directory " +
                "walk would run on the caller's thread, which for a tap-driven delete is the main thread (S15/T16).",
            body.contains("withContext(dispatcher){pruneCoverFiles(dir,keepBookIds)}"),
        )
    }

    @Test
    fun `the public prune delegates to the helper instead of walking the folder itself`() {
        val start = code.indexOf("suspendfunpruneCovers(keepBookIds:Set<String>):Int=")
        assertTrue("`pruneCovers(keepBookIds)` not found", start >= 0)
        val line = code.substring(start, minOf(code.length, start + 120))
        assertTrue(
            "`pruneCovers` no longer delegates to `pruneCoversOn(ioDispatcher, ...)`: a copy of the walk in the " +
                "public function would bypass the dispatcher hop while leaving the helper's test green (S15/T16).",
            line.contains("pruneCoversOn(ioDispatcher,coverDir,keepBookIds)"),
        )
    }
}
