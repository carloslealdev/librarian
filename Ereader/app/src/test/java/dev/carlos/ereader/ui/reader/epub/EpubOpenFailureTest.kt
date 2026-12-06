package dev.carlos.ereader.ui.reader.epub

import dev.carlos.ereader.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the EPUB failure classification (M4/T2, spec S7).
 *
 * S7 (PRD OQ5 default) says a DRM-protected file must be "detected and shown as unsupported with a
 * clear message". The trap is that two very different situations — a book we are not allowed to read
 * and a file we cannot parse — are both "unsupported", and a shared message would tell the user
 * nothing about what to do. So the rule pinned here is: every failure mode owns a distinct string,
 * and DRM never falls back to the generic unsupported wording.
 */
class EpubOpenFailureTest {

    @Test
    fun `every failure mode has its own user message`() {
        val messageIds = EpubOpenFailure.entries.map { it.messageId }

        assertEquals("two failure modes share a message", messageIds.size, messageIds.toSet().size)
        assertTrue("a failure mode has no message", messageIds.none { it == 0 })
    }

    @Test
    fun `DRM is reported with its own message, not as an unsupported file`() {
        assertNotEquals(
            EpubOpenFailure.UNSUPPORTED.messageId,
            EpubOpenFailure.DRM_RESTRICTED.messageId,
        )
        assertEquals(R.string.epub_reader_error_drm, EpubOpenFailure.DRM_RESTRICTED.messageId)
    }

    @Test
    fun `each S7 failure mode maps to its shipped string`() {
        // The literal ids are asserted on purpose: moving a message into strings.xml is exactly the
        // kind of edit that can wire the wrong pair without any compiler complaint.
        assertEquals(
            R.string.epub_reader_error_missing_file,
            EpubOpenFailure.MISSING_URI.messageId,
        )
        assertEquals(R.string.epub_reader_error_unreadable, EpubOpenFailure.UNREADABLE.messageId)
        assertEquals(R.string.epub_reader_error_unsupported, EpubOpenFailure.UNSUPPORTED.messageId)
        assertEquals(
            R.string.epub_reader_error_cancelled,
            EpubOpenFailure.CANCELLED.messageId,
        )
        assertEquals(
            R.string.epub_reader_error_rendition,
            EpubOpenFailure.RENDITION_UNAVAILABLE.messageId,
        )
    }
}
