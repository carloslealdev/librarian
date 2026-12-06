package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the resume side of the locator blob (M4/T3, S2/R13).
 *
 * The interesting rule here is the *negative* one: a book with no stored position must open at the
 * beginning, and a stored position that cannot be read must not be worse than that. A reader that
 * throws (or, worse, that resumes at a garbage position) on a truncated blob would break the one
 * promise R13 makes.
 *
 * Only the guards are asserted here: turning a JSON document into a Readium `Locator` needs
 * `org.json`, which is a stubbed Android framework class in a JVM unit test (see
 * [EpubReadingPositionTest]). The guards run *before* that parser, which is why they are testable
 * at all — and the round trip itself is part of the T7 device verification.
 */
class EpubLocatorJsonTest {

    @Test
    fun `a book that was never read has no locator`() {
        assertEquals(null, EpubLocatorJson.decode(null))
    }

    @Test
    fun `a blank locator is not a position`() {
        // A cleared column (or a row written by a migration path that had nothing to copy) reads as
        // blank. It must mean "start at the beginning", not "resume at the empty document".
        assertEquals(null, EpubLocatorJson.decode(""))
        assertEquals(null, EpubLocatorJson.decode("   "))
    }

    @Test
    fun `an unreadable locator falls back to the beginning instead of failing`() {
        // The blob is a plain TEXT column: anything could be in it (a truncated write, a manual
        // edit, a locator from a future Readium version). Decoding must never throw.
        assertEquals(null, EpubLocatorJson.decode("{ this is not a locator"))
        assertEquals(null, EpubLocatorJson.decode("42"))
    }
}
