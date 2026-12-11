package dev.carlos.ereader.data.scan

import java.io.File
import java.nio.file.Files
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the dispatcher the orphan-cover walk runs on (M6/T16, FIX 3; the prune rule itself is T15/S14).
 *
 * WHY this rule exists: `pruneCovers` walks the whole cover folder — 1,204 directory entries at R26's library
 * size — and it ran on the **caller's** thread. The callers are `BookRepository.replaceAll` and `deleteBook`,
 * whose transaction runs on whichever dispatcher the screen collected from: a delete triggered from a tap
 * walked the folder on the main thread, and a rescan paid the same walk on the rescan scope's thread. The walk
 * is I/O (one stat per entry plus one unlink per orphan), which is exactly what the scanner's own
 * [LibraryScanner] dispatcher exists for.
 *
 * WHY the walk is reached through [pruneCoversOn] and not through [LibraryScanner.pruneCovers]: `LibraryScanner`
 * needs a `Context` (that is where `coverDir` comes from) and JVM tests have none — the same reason
 * [pruneCoverFiles] exists as a free function. [pruneCoversOn] is the second half of that boundary: the
 * scanner's one-line delegation is pinned by the source tripwire below, and the dispatcher hop itself is
 * measured here on a real dispatcher, so "the walk runs on the IO dispatcher" is an observed fact rather than a
 * reading of the code.
 */
class CoverPruneDispatcherTest {

    @Test
    fun `the cover walk runs on the given dispatcher, not on the caller's thread`() = runBlocking {
        val dir = Files.createTempDirectory("cover-prune-dispatcher").toFile()
        try {
            File(dir, "live-book.jpg").writeBytes(BYTES)
            File(dir, "gone-book.jpg").writeBytes(BYTES)
            val threads = ThreadRecordingDir(dir, mutableListOf())
            val callerThread = Thread.currentThread().name
            val executor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, IO_THREAD_NAME) }
            try {
                val dispatcher: CoroutineDispatcher = executor.asCoroutineDispatcher()

                val deleted = pruneCoversOn(dispatcher, threads, keepBookIds = setOf("live-book"))

                assertEquals("the orphan go and the live cover stay", 1, deleted)
                // Observable: the folder was listed on the dispatcher's thread. Before the fix this was the
                // caller's thread, i.e. whichever dispatcher the delete or the rescan happened to be on. The name
                // carries coroutine-debug's `@coroutine#N` suffix, so it is matched by prefix.
                assertEquals("the folder must be listed exactly once", 1, threads.listedOn.size)
                assertTrue(
                    "the walk must run on the dispatcher's thread ($IO_THREAD_NAME), got ${threads.listedOn}",
                    threads.listedOn.single().startsWith(IO_THREAD_NAME),
                )
                assertTrue(
                    "the walk must not run on the caller's thread ($callerThread)",
                    threads.listedOn.none { it == callerThread },
                )
            } finally {
                (executor as ExecutorService).shutdown()
            }
        } finally {
            deleteRecursively(dir)
        }
    }

    @Test
    fun `the scanner delegates its walk to that seam with its own io dispatcher`() {
        val code = code(SCANNER_FILE)
        assertTrue(
            "LibraryScanner.pruneCovers no longer routes the walk through pruneCoversOn(ioDispatcher, ...): " +
                "the covering folder is I/O and must not be walked on the caller's thread (R26).",
            code.contains("pruneCoversOn(ioDispatcher,coverDir,keepBookIds)"),
        )
        assertTrue(
            "LibraryScanner.pruneCovers must stay suspend so its callers await the walk instead of " +
                "fire-and-forgetting it (T16 FIX 3).",
            Regex("suspendfunpruneCovers\\(").containsMatchIn(code),
        )
    }

    @Test
    fun `the repository's prune seam can suspend and is awaited inside the rescan`() {
        val code = code(REPOSITORY_FILE)
        assertTrue(
            "BookRepository's pruneCovers seam is no longer a suspend function type: a non-suspending seam " +
                "cannot hand the walk to the scanner's IO dispatcher (T16 FIX 3).",
            code.contains("privatevalpruneCovers:suspend(Set<String>)->Int"),
        )
        assertTrue(
            "the production wiring no longer passes the scanner's suspending prune.",
            code.contains("pruneCovers={keepIds->scanner.pruneCovers(keepIds)}"),
        )
    }

    /**
     * Comments carry prose that quotes the very code these tripwires pin, so they are removed first — both line
     * comments and block comments. The block-comment half matters here: the KDoc on `pruneCovers` names
     * `pruneCoversOn` and `ioDispatcher`, and a whitespace-insensitive substring check over prose would pass while
     * the code did something else (the trap L27's toothless adoption run fell into).
     */
    private fun code(file: File): String {
        assertTrue("not found: ${file.absolutePath}", file.isFile)
        val withoutBlockComments = file.readText().replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        return withoutBlockComments.lines()
            .joinToString("\n") { it.substringBefore("//") }
            .replace(Regex("\\s+"), "")
    }

    /** Deletes the scratch folder this test created; a `File` walk, since JVM tests have no `Context`. */
    private fun deleteRecursively(file: File) {
        file.listFiles()?.forEach(::deleteRecursively)
        file.delete()
    }

    private companion object {
        const val IO_THREAD_NAME = "cover-prune-io"
        val SCANNER_FILE = File("src/main/java/dev/carlos/ereader/data/scan/LibraryScanner.kt")
        val REPOSITORY_FILE = File("src/main/java/dev/carlos/ereader/data/BookRepository.kt")

        /** A cover file's bytes are irrelevant to the prune; only its name is. */
        val BYTES = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
    }
}

/**
 * A [File] that records which thread listed it.
 *
 * WHY: the observable effect of "the walk runs on the IO dispatcher" is the thread the folder is listed on, and
 * `pruneCoverFiles` reports nothing. Overriding [listFiles] is the one seam inside the walk, so the assertion
 * measures the production code instead of a re-implementation of it.
 */
private class ThreadRecordingDir(dir: File, val listedOn: MutableList<String>) : File(dir.path) {

    override fun listFiles(): Array<File>? {
        listedOn += Thread.currentThread().name
        return super.listFiles()
    }
}
