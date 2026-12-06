package dev.carlos.ereader.navigation

import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat

/**
 * The screen a reader route resolves to.
 *
 * [STUB] is the "we have no file to show" case, not a placeholder for an unimplemented format: both
 * real formats have a reader, so a book we cannot route is a book we do not have.
 */
enum class ReaderDestination { STUB, PDF, EPUB }

/**
 * Picks the reader for [book] (M4/T2, verifier probe from the T1 verification).
 *
 * WHY this is a pure function next to the NavHost instead of a `when` inside its composable: the
 * route decision is the only branch of the navigation graph that can be wrong in a way nobody
 * notices (a PDF opened by the EPUB engine reports "not a supported EPUB"; a missing book opened by
 * a real reader reports a rendering error), and inline in a composable it needs a device, a
 * NavController and a Room-backed ViewModel to test at all. As a function it is three assertions on
 * the JVM ([ReaderDestinationTest]).
 *
 * A null book means the library Flow has not emitted the row yet (or a rescan removed it): the stub
 * explains that in a sentence, which is still the best answer we have.
 */
internal fun destinationFor(book: Book?): ReaderDestination = when (book?.format) {
    BookFormat.PDF -> ReaderDestination.PDF
    BookFormat.EPUB -> ReaderDestination.EPUB
    // `null` is "no book", and the only other way to reach this branch would be a third format:
    // the enum is closed, so adding one (say MOBI) fails to compile here instead of silently
    // sending the file to a reader that cannot parse it.
    null -> ReaderDestination.STUB
}
