package dev.carlos.ereader.ui.library

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The few pure rules of the library backup UI (M6/T11, S11 rules 4/5).
 *
 * The flows themselves (SAF launchers, dialogs, snackbars) are device-only; what can be decided without a
 * device is the name the export offers — and it is worth deciding, because the suggestion is the only thing
 * the user sees of the file before it exists.
 */
class LibraryBackupTest {

    @Test
    fun `the exported backup is offered under a dated json name`() {
        // The name matters twice: CreateDocument pre-fills it (so the user does not have to invent one
        // while looking at a file picker) and the date is what tells two exports of the same library
        // apart. ISO order keeps them sorting correctly in any file manager.
        assertEquals("ereader-backup-2026-12-09.json", backupFileName(LocalDate.of(2026, 12, 9)))
        assertTrue(
            "the suggestion must carry the JSON extension",
            backupFileName(LocalDate.of(2026, 1, 2)).endsWith(".json"),
        )
    }
}
