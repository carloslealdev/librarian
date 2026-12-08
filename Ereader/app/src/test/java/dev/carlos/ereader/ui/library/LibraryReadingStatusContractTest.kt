package dev.carlos.ereader.ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for how the library cards bind the reading status (M6/T9, S9/R9).
 *
 * WHY source-text contracts: the rule itself is JVM-tested (`ReadingStatusTest`), the write is
 * JVM-tested (`BookRepositoryReadingStatusTest`) and the storage is pinned by `MigrationContractTest`
 * and `ReadingStatusRescanTest`. What none of them can see is the seam in between — a card that renders
 * a chip fed by a constant, a long-press that opens nothing, or a menu whose "Finished" entry never
 * reaches the repository would keep every other test green while the feature does nothing on a phone.
 * Compose UI tests need a device, so the wiring is pinned here the same way
 * `ReaderKeepScreenOnBindingContractTest` pins its switch.
 */
class LibraryReadingStatusContractTest {

    private fun screenSource(): String {
        val file = File("src/main/java/dev/carlos/ereader/ui/library/LibraryScreen.kt")
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private fun String.count(needle: String): Int = windowed(needle.length).count { it == needle }

    @Test
    fun `both card layouts offer the status menu on a long press`() {
        val source = screenSource()

        // Grid card and list row: BOTH layouts (S9 says the menu exists in grid and list), so the
        // trigger has to appear once per layout, not once in the file.
        assertEquals(
            "the grid card and the list row must each open the status menu on a long press",
            2,
            source.count("onLongClick = { menuExpanded = true }"),
        )
        assertEquals(
            "each card layout must render its own status menu",
            2,
            source.count("expanded = menuExpanded,"),
        )
        assertEquals(
            "each card layout must show the status chip",
            2,
            source.count("ReadingStatusBadge(status = status)"),
        )
    }

    @Test
    fun `the menu offers the three statuses plus auto and writes through the callback`() {
        val source = screenSource()

        // The entries come from the enum, so a fourth status cannot be shipped without reaching the menu
        // — and the enum order (TO_READ, READING, FINISHED) is the order S9 asks for.
        assertTrue(
            "the menu must iterate the statuses instead of hard-coding a list",
            source.contains("ReadingStatus.entries.forEach"),
        )
        assertTrue(
            "the menu must offer an entry that clears the override",
            source.contains("R.string.library_reading_status_auto"),
        )
        assertTrue(
            "a picked status must reach the caller's writer",
            source.contains("onStatusSelected(status)"),
        )
        assertTrue(
            "the auto entry must clear the override",
            source.contains("onStatusSelected(null)"),
        )
    }

    @Test
    fun `the card shows the status the state resolved, not a second copy of the rule`() {
        val source = screenSource()

        assertEquals(
            "both layouts must render the effective status resolved by the state",
            2,
            source.count("uiState.readingStatusOf(book)"),
        )
        // The derivation must stay in ReadingStatusRules: a threshold or a finish check in the UI would be
        // a second answer that the R7 filter (S7/T7) could disagree with.
        assertFalse(
            "the card must not re-implement the finish threshold",
            source.contains("progressPercent >= 95") || source.contains("FINISHED_AT_PROGRESS_PERCENT"),
        )
    }

    @Test
    fun `the menu writes through the repository setter`() {
        val source = screenSource()

        assertTrue(
            "the long-press menu must persist the choice through BookRepository.setReadingStatus",
            source.contains("repository?.setReadingStatus(book.id, status)"),
        )
        // The writer is resolved from the process-wide graph (the same lookup the navigation graph and the
        // EPUB reader use), so the app keeps exactly one repository and one write queue.
        assertTrue(
            "the writer must come from the app container, not from a second repository",
            source.contains("(context.applicationContext as? EreaderApplication)?.appContainer?.bookRepository"),
        )
    }
}
