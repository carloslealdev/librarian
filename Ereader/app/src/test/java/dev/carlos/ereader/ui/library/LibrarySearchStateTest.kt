package dev.carlos.ereader.ui.library

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The library search field's state (M6/T8, S8/R8).
 *
 * Session state on purpose, exactly like the R7 sort and chips: it survives a rotation (that is what the
 * saver is for) and it is never written to DataStore — reopening the app starts with the field closed and
 * the whole library visible.
 *
 * The rule these tests pin is the one a hidden field would otherwise break: closing the search **clears
 * the query**, so the library can never be left filtered by text the user cannot see anymore.
 */
class LibrarySearchStateTest {

    /** What `rememberSaveable` hands a `Saver`: everything a rotation could store. */
    private val saveable = object : SaverScope {
        override fun canBeSaved(value: Any): Boolean = true
    }

    @Test
    fun `the field starts closed and empty`() {
        val state = LibrarySearchState()

        assertFalse(state.isActive)
        assertEquals("", state.query)
    }

    @Test
    fun `opening activates the field without typing anything`() {
        val state = LibrarySearchState().open()

        assertTrue(state.isActive)
        assertEquals("", state.query)
    }

    @Test
    fun `typing replaces the query while the field is active`() {
        val state = LibrarySearchState().open().onQueryChange("dune")

        assertTrue(state.isActive)
        assertEquals("dune", state.query)
    }

    @Test
    fun `closing clears the query as well as the field`() {
        val state = LibrarySearchState().open().onQueryChange("dune").close()

        assertFalse(state.isActive)
        // Otherwise the library would stay filtered by text no longer on screen.
        assertEquals("", state.query)
    }

    @Test
    fun `the state round-trips through its saver`() {
        val active = LibrarySearchState(isActive = true, query = "dune, messiah & 100% “quoted”")

        val saved = with(LibrarySearchStateSaver) { saveable.save(active) }
        assertEquals(active, LibrarySearchStateSaver.restore(saved!!))
    }

    @Test
    fun `a closed state round-trips too`() {
        val closed = LibrarySearchState()

        val saved = with(LibrarySearchStateSaver) { saveable.save(closed) }
        assertEquals(closed, LibrarySearchStateSaver.restore(saved!!))
    }
}
