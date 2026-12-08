package dev.carlos.ereader.ui.library

import dev.carlos.ereader.data.ReadingStatus
import dev.carlos.ereader.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The library's sort/filter selection is session-scoped on purpose (S7/T7): it survives a rotation,
 * because losing the order on every turn of the phone would be a bug, but it is deliberately NOT
 * persisted in DataStore — reopening the app starts from "Recent, nothing filtered". A persisted order
 * is a new preference with its own migration story, and that is future scope, not T7.
 *
 * Because a [LibraryFilters] holds two enum sets, which an Android [android.os.Bundle] cannot store, the
 * chips survive rotation through this encoding. These tests cover the encoding itself: a round trip must
 * be exact, and a stored value a future build no longer recognises must be ignored instead of throwing —
 * the same tolerance [dev.carlos.ereader.data.ReadingStatusRules.overrideFromStored] applies to a status
 * column.
 */
class LibraryFiltersStateTest {

    @Test
    fun `a selection round-trips through the encoded form`() {
        val filters = LibraryFilters(
            formats = setOf(BookFormat.PDF),
            statuses = setOf(ReadingStatus.READING, ReadingStatus.FINISHED),
        )

        assertEquals(filters, decodeLibraryFilters(filters.encode()))
    }

    @Test
    fun `an empty selection round-trips too`() {
        assertEquals(LibraryFilters(), decodeLibraryFilters(LibraryFilters().encode()))
    }

    @Test
    fun `a missing stored value restores to no filter`() {
        assertEquals(LibraryFilters(), decodeLibraryFilters(null))
        assertEquals(LibraryFilters(), decodeLibraryFilters(""))
    }

    @Test
    fun `an unknown stored name is ignored instead of throwing`() {
        // A chip from a newer build ("MOBI"), a status that no longer exists, and a stray fragment: all
        // three read as "not selected" and everything else still applies.
        val restored = decodeLibraryFilters("format:PDF,format:MOBI,status:READING,status:ARCHIVED,junk")

        assertEquals(
            LibraryFilters(formats = setOf(BookFormat.PDF), statuses = setOf(ReadingStatus.READING)),
            restored,
        )
    }
}
