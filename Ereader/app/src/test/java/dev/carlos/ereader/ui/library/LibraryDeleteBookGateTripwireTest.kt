package dev.carlos.ereader.ui.library

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the two guards inside `onConfirm` (M6/T15, S14; verifier advisories A2).
 *
 * The T15 verification mutation-proved both of them silent: removing the `book != null && repository != null`
 * gate, and moving the close AFTER the suspend call, each left the suite GREEN. Both are small lines and both
 * are load-bearing:
 *
 * - THE GATE. `onConfirm` is reachable with no pending request (a stale click, a second tap after the request
 *   closed, a preview with no application graph). Without the gate, `scope.launch` would run a delete for a
 *   book that is no longer the pending one — the one way this screen could delete the wrong book.
 * - CLOSE BEFORE AWAIT. The request must be closed BEFORE the suspend call: a dialog that stays up while a file
 *   is being deleted invites a second confirm, and the user's answer is final whatever the outcome turns out
 *   to be.
 *
 * Source-level because the property is textual ordering inside a Composable lambda: the behaviour tests drive
 * `confirmDelete` directly, which is exactly why they cannot see these two lines.
 */
class LibraryDeleteBookGateTripwireTest {

    private val file = File("src/main/java/dev/carlos/ereader/ui/library/LibraryDeleteBook.kt")

    private val code: String by lazy {
        assertTrue("not found: ${file.absolutePath}", file.isFile)
        file.readLines()
            .joinToString("\n") { it.substringBefore("//") }
            .replace(Regex("\\s+"), "")
    }

    /** The body of `onConfirm = { ... }`, sliced to `onCancel` so the predecessor's order is decidable. */
    private val onConfirmBody: String by lazy {
        val start = code.indexOf("onConfirm={")
        assertTrue("`onConfirm = {` not found in LibraryDeleteBook.kt", start >= 0)
        val end = code.indexOf("onCancel={", start)
        assertTrue("`onCancel = {` not found after `onConfirm`", end > start)
        code.substring(start, end)
    }

    @Test
    fun `confirm refuses to delete when no request is pending`() {
        assertTrue(
            "`onConfirm` no longer guards on a pending book and a resolved repository. Without it a stale " +
                "confirm reaches the repository and can delete the wrong book (S14/T15).",
            onConfirmBody.contains("if(book!=null&&repository!=null)"),
        )
    }

    @Test
    fun `the request is closed before the delete is awaited`() {
        val close = onConfirmBody.indexOf("request=request.closed()")
        val launch = onConfirmBody.indexOf("scope.launch")
        assertTrue("`request = request.closed()` not found in `onConfirm`", close >= 0)
        assertTrue("`scope.launch` not found in `onConfirm`", launch >= 0)
        assertTrue(
            "`onConfirm` launches the delete BEFORE closing the request: the dialog could stay on screen " +
                "while the file is deleted, inviting a second confirm on the same book (S14/T15).",
            close < launch,
        )
    }
}
