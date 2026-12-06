// Readium's Compose navigator is still marked experimental upstream (M4/L3-c), and a Locator comes
// from the same API surface.
@file:OptIn(ExperimentalReadiumApi::class)

package dev.carlos.ereader.ui.reader.epub

import org.json.JSONObject
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator

/**
 * The only place the app turns a Readium [Locator] into what the `books.locator` column stores, and
 * back (M4/T3, S2/R13).
 *
 * Why the database holds Readium's own JSON instead of a shape of our own: the Locator is the
 * library's definition of "a position in a reflowable publication" — href, progression, position
 * index, text before/after the anchor. Re-encoding that by hand would mean tracking Readium's
 * format forever, and losing any part of it costs resume exactness (R13). Storing the library's own
 * serialization means a restored position is byte-identical to the one the navigator reported.
 *
 * Why it is kept in a tiny object with no logic of its own: `toJSON()`/`fromJSON()` need Android's
 * `org.json`, which is a stub in JVM unit tests, so nothing else in the reader may depend on this
 * conversion — the pure rules live in [EpubReadingPosition] and are tested there.
 */
internal object EpubLocatorJson {

    /** The blob stored in `books.locator` for a reported position. */
    fun encode(locator: Locator): String = locator.toJSON().toString()

    /**
     * The position to resume at, or null when the book must start at the beginning.
     *
     * Null covers three cases that all mean the same thing to the reader — never opened, a cleared
     * column, and a blob that cannot be read (a truncated write, a manual edit, a locator written by
     * a different version) — and decoding must never throw for any of them: the column is free text,
     * and a book that cannot be resumed exactly must still open.
     */
    fun decode(json: String?): Locator? {
        if (json.isNullOrBlank()) return null

        return try {
            Locator.fromJSON(JSONObject(json))
        } catch (error: Exception) {
            null
        }
    }
}
