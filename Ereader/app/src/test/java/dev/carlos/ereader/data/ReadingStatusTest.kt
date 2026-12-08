package dev.carlos.ereader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JVM tests for the reading-status rules (M6/T9, S9/R9 "Reading status: to-read / reading /
 * finished").
 *
 * WHY these rules are tested on the JVM and not through the card: S9 decided a *hybrid* status — a
 * stored override wins when present, otherwise the status is derived from the reading history — and
 * that resolution is three branches that a device can only confirm visually. Every branch is pure
 * Kotlin with no Compose and no Room in the way, so the rules that would otherwise be "works on the
 * phone, nobody knows why" are pinned here.
 *
 * The rules are also what the R7 status filter (S7/T7) will read, so they are exercised through the
 * same entry points that filter will use: [ReadingStatusRules.effectiveFromStored] for a stored row
 * and [ReadingStatusRules.effective] for an already-parsed override.
 */
class ReadingStatusTest {

    @Test
    fun `every status is stored under its own name`() {
        // The column is plain TEXT so the DB survives enum refactors; the names are therefore part of
        // the stored contract and may not drift silently.
        assertEquals(
            listOf("TO_READ", "READING", "FINISHED"),
            ReadingStatus.entries.map { it.name },
        )
        ReadingStatus.entries.forEach { status ->
            assertEquals(status, ReadingStatusRules.overrideFromStored(status.name))
        }
    }

    @Test
    fun `no stored value means auto`() {
        assertNull(ReadingStatusRules.overrideFromStored(null))
    }

    @Test
    fun `an unknown stored value is ignored instead of crashing`() {
        // Mirror of ReaderSettingsContract.fromStored/toEnumOr: a downgraded build, a renamed case or a
        // row written by a future version must never make a book unreadable. An unrecognised value
        // reads as "no override", so the derived status applies.
        listOf("", "ARCHIVED", "to_read", " READING", "FINISHED ", "READING\n").forEach { stored ->
            assertNull("'$stored' must not resolve to a status", ReadingStatusRules.overrideFromStored(stored))
        }
    }

    @Test
    fun `a never opened book is to read`() {
        // "Never opened" is the nullable last-opened day, the one signal both formats write on a
        // reading session (a PDF at page 0 may still have been opened; an EPUB has no pages at all).
        assertEquals(
            ReadingStatus.TO_READ,
            ReadingStatusRules.derived(progressPercent = 0, lastOpenedEpochDay = null),
        )
    }

    @Test
    fun `a book opened at its first page is reading`() {
        // The complement of the rule above: progress is still 0, but the user has been in the book.
        // Reading it as "to read" would tell the user they never opened a book they just read.
        assertEquals(
            ReadingStatus.READING,
            ReadingStatusRules.derived(progressPercent = 0, lastOpenedEpochDay = 20_612L),
        )
    }

    @Test
    fun `ninety five percent finishes a book and ninety four does not`() {
        assertEquals(ReadingStatus.READING, ReadingStatusRules.derived(94, 20_612L))
        assertEquals(ReadingStatus.FINISHED, ReadingStatusRules.derived(95, 20_612L))
        assertEquals(ReadingStatus.FINISHED, ReadingStatusRules.derived(100, 20_612L))
    }

    @Test
    fun `a stored override wins over the derived status`() {
        // The three directions that make "manual marking" real: a manual choice must beat whatever the
        // progress says, in both directions, or the menu would be a suggestion instead of a setting.
        assertEquals(
            ReadingStatus.TO_READ,
            ReadingStatusRules.effective(ReadingStatus.TO_READ, progressPercent = 100, lastOpenedEpochDay = 20_612L),
        )
        assertEquals(
            ReadingStatus.FINISHED,
            ReadingStatusRules.effective(ReadingStatus.FINISHED, progressPercent = 3, lastOpenedEpochDay = 20_612L),
        )
        assertEquals(
            ReadingStatus.READING,
            ReadingStatusRules.effective(ReadingStatus.READING, progressPercent = 100, lastOpenedEpochDay = 20_612L),
        )
    }

    @Test
    fun `no override means the derived status`() {
        assertEquals(ReadingStatus.TO_READ, ReadingStatusRules.effective(null, 0, null))
        assertEquals(ReadingStatus.READING, ReadingStatusRules.effective(null, 40, 20_612L))
        assertEquals(ReadingStatus.FINISHED, ReadingStatusRules.effective(null, 96, 20_612L))
    }

    @Test
    fun `an unknown stored override falls back to the derivation`() {
        // The stored-row entry point (the one S7/T7's filter will use): an unreadable value must end up
        // exactly where "no override" ends up, never in an exception and never in a fabricated status.
        assertEquals(ReadingStatus.READING, ReadingStatusRules.effectiveFromStored("ARCHIVED", 40, 20_612L))
        assertEquals(ReadingStatus.TO_READ, ReadingStatusRules.effectiveFromStored("", 0, null))
        assertEquals(ReadingStatus.FINISHED, ReadingStatusRules.effectiveFromStored(null, 100, 20_612L))
    }

    @Test
    fun `a readable stored override wins over the derivation`() {
        assertEquals(ReadingStatus.FINISHED, ReadingStatusRules.effectiveFromStored("FINISHED", 3, 20_612L))
        assertEquals(ReadingStatus.TO_READ, ReadingStatusRules.effectiveFromStored("TO_READ", 100, 20_612L))
    }
}
