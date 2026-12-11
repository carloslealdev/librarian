package dev.carlos.ereader.ui.library

import dev.carlos.ereader.data.ReadingStatus
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Past the S15/R26 threshold of 1,000 books: 20% of headroom so the number means something. */
private const val LIBRARY_SIZE = 1_200

/**
 * The 1,200-book scale probe for the main-thread library pipeline (M6/T16, S15/R26).
 *
 * WHY this exists: `LibraryUiState.visibleBooks(sort, filters, query)` is called inside `remember(...)` on the
 * **composition thread** — the sort/filter/search of the whole library runs on the UI thread on every state
 * change (a chip tap, a keystroke, a status change, a rescan re-emit). With 1,000+ books (R26) that is the one
 * place where "smooth" is decided by a Collator, so the numbers are worth having.
 *
 * The fixture is deliberately realistic, because the cost is in the strings: mixed case, accents, a long title,
 * blank authors and repeated (but not identical) titles. "Book 1"/"Author 1" fixtures would measure the wrong
 * thing — a `Collator` at SECONDARY strength does real work per comparison, and a fixture of pure ASCII ordered
 * like code points would flatter every order.
 *
 * ASSERTED (deterministic, no clock):
 *  - every order returns the whole library — 1,200 books, each exactly once;
 *  - TITLE and AUTHOR: the relative order of a small ASCII fixture whose alphabetical order can be reasoned
 *    about by hand (`Almanaque… < Bravo… < cartas… < Delta…`, i.e. case-insensitive), and AUTHOR puts every
 *    blank author in one trailing block;
 *  - RECENT: the newest session first, and the trailing block is exactly the never-opened books;
 *  - PROGRESS: `progressPercent` is non-decreasing down the list;
 *  - the status filter returns exactly the 48 books that derive to FINISHED (arithmetic spelled out below), and
 *    a two-character search returns exactly the three books whose author contains it, in either case.
 *
 * ONLY REPORTED (printed with a `T16-SCALE` prefix): the wall-clock milliseconds of each order/filter/search,
 * warm-up discarded, five runs plus the median.
 *
 * Deliberately NOT asserted: the accent ordering itself. `Collator.getInstance()` follows the JVM's default
 * locale, so "Ávila before Barco" is true in Spanish and useless as a CI assertion. The accented and upper-case
 * titles are there to make the measured comparison realistic; the asserted orders use letters whose order is
 * the same in every locale the app runs in.
 *
 * WHAT THESE NUMBERS ARE NOT: this is a desktop JVM after a warm-up, not an ART device. A first run on a phone
 * pays JIT, locale-data loading (`Collator.getInstance` reads locale data once per process) and a colder CPU.
 * The printed median is a lower bound for the device, and the only portable facts are the sizes and orders.
 */
class LibrarySortFilterScaleTest {

    private val fixture = Fixture()

    /** The list the screen would render for [sort], [filters] and [query], with its timing printed. */
    private fun visible(
        label: String,
        sort: LibrarySort,
        filters: LibraryFilters = LibraryFilters(),
        query: String = "",
    ): List<Book> {
        val state = LibraryUiState(books = fixture.books)
        val call = { state.visibleBooks(sort, filters, query) }
        // One warm-up pass: a `Collator` and the comparators are built once per call, and JIT needs a pass
        // before its numbers mean anything. The warm-up's result is the one asserted.
        val result = call()
        val runs = (1..5).map {
            val start = System.nanoTime()
            call()
            (System.nanoTime() - start) / 1_000_000.0
        }
        val median = runs.sorted()[runs.size / 2]
        println(
            "T16-SCALE $label n=${result.size}/${fixture.books.size} " +
                "runs_ms=${runs.joinToString(",") { millis(it) }} " +
                "median_ms=${millis(median)}",
        )
        return result
    }

    /** Two decimals with a dot, whatever the machine's locale (the printed numbers feed the report). */
    private fun millis(value: Double): String = String.format(java.util.Locale.ROOT, "%.2f", value)

    @Test
    fun `title and author orders keep every book and sort the reasoned fixture correctly`() {
        val byTitle = visible("sort=TITLE", LibrarySort.TITLE)
        val byAuthor = visible("sort=AUTHOR", LibrarySort.AUTHOR)

        assertEquals(LIBRARY_SIZE, byTitle.size)
        assertEquals(LIBRARY_SIZE, byAuthor.size)
        assertEquals("no book may be dropped or duplicated", LIBRARY_SIZE, byTitle.map { it.id }.toSet().size)
        assertEquals(LIBRARY_SIZE, byAuthor.map { it.id }.toSet().size)

        // Case-insensitive alphabetical order of four titles whose first letters are a, b, c, d. The fixture
        // spells one of them lower-case on purpose: a code-point sort would put it after "Delta".
        assertEquals(
            listOf("scale-0003", "scale-0011", "scale-0025", "scale-0037"),
            byTitle.map { it.id }.filter { it in fixture.reasonedTitleIds },
        )

        // Blank authors are a missing value, not the letter A: they sit in one trailing block.
        val blankTail = byAuthor.takeLast(fixture.blankAuthorIds.size)
        assertEquals(fixture.blankAuthorIds, blankTail.map { it.id }.toSet())
        assertTrue(
            "no blank author may appear before the block",
            byAuthor.dropLast(fixture.blankAuthorIds.size).none { it.author.isBlank() },
        )
        assertEquals(
            listOf("scale-0004", "scale-0012", "scale-0026"),
            byAuthor.map { it.id }.filter { it in fixture.reasonedAuthorIds },
        )
    }

    @Test
    fun `recent puts the newest session first and progress ascends`() {
        val byRecent = visible("sort=RECENT", LibrarySort.RECENT)
        val byProgress = visible("sort=PROGRESS", LibrarySort.PROGRESS)

        assertEquals(LIBRARY_SIZE, byRecent.size)
        assertEquals(LIBRARY_SIZE, byProgress.size)
        assertEquals("the most recent session leads", fixture.newestId, byRecent.first().id)
        // Never-opened books have no session to be recent about, so they close the list — and nothing else does.
        assertEquals(
            "the trailing block is exactly the never-opened books",
            fixture.neverOpenedIds,
            byRecent.takeLast(fixture.neverOpenedIds.size).map { it.id }.toSet(),
        )
        assertTrue(
            "nothing opened may sit among the never-opened tail",
            byRecent.dropLast(fixture.neverOpenedIds.size).all { it.lastOpenedEpochDay != null },
        )
        // The reading journey, least read first. Monotonicity is the rule, whatever the tiebreak does.
        assertEquals(
            "progress must not decrease down the list",
            byProgress.map { it.progressPercent }.sorted(),
            byProgress.map { it.progressPercent },
        )
    }

    @Test
    fun `the status filter and a two character search return exactly the matching books`() {
        val finishedOnly = visible(
            "filter=status:FINISHED",
            LibrarySort.RECENT,
            LibraryFilters(statuses = setOf(ReadingStatus.FINISHED)),
        )
        // Arithmetic from the fixture: progress = index % 100, so 5 progress values per 100 reach 95..99, and
        // one of those five (index ≡ 0 mod 5) is a never-opened book whose derived status is TO_READ. That
        // leaves 4 finished books per 100 indices, 12 times = 48.
        assertEquals("4 of every 100 books derive to FINISHED", 48, finishedOnly.size)
        assertTrue(
            "only the derived-finish range may pass the chip",
            finishedOnly.all { it.progressPercent in 95..99 && it.lastOpenedEpochDay != null },
        )

        val searched = visible("search=\"zw\"", LibrarySort.RECENT, query = "zw")
        assertEquals(
            "only the books whose author contains the query survive",
            fixture.searchIds,
            searched.map { it.id }.toSet(),
        )
        assertEquals(3, searched.size)
        // Two characters are the shortest query worth measuring, and case must not matter.
        val upperCase = visible("search=\"ZW\"", LibrarySort.RECENT, query = "ZW")
        assertEquals(fixture.searchIds, upperCase.map { it.id }.toSet())
    }

    /**
     * The 1,200-book library the three tests share, plus the ids each assertion reasons about.
     *
     * Every field is a function of the index, so the fixture is deterministic and reviewable: progress is
     * `index % 100`, every fifth book was never opened, every sixth is a PDF, every thirteenth has no author.
     * Only the reasoned fixtures (the four ASCII titles, three ASCII authors, three Zweig books and the single
     * newest session) are explicit, because those are the ones a test asserts an order about.
     */
    private class Fixture {
        val books: List<Book> = (0 until LIBRARY_SIZE).map { index -> book(index) }

        val neverOpenedIds: Set<String> =
            (0 until LIBRARY_SIZE).filter { it % 5 == 0 }.map(::id).toSet()

        /** Every book with no author, which the AUTHOR order must push to the end as one block. */
        val blankAuthorIds: Set<String> = (0 until LIBRARY_SIZE)
            .filter { it % 13 == 0 }
            .map(::id)
            .toSet() - REASONED_AUTHORS.keys - SEARCH_AUTHORS.keys

        val reasonedTitleIds: Set<String> = REASONED_TITLES.keys
        val reasonedAuthorIds: Set<String> = REASONED_AUTHORS.keys
        val searchIds: Set<String> = SEARCH_AUTHORS.keys
        val newestId: String = id(NEWEST_INDEX)

        private fun book(index: Int): Book {
            val bookId = id(index)
            return Book(
                id = bookId,
                title = REASONED_TITLES[bookId] ?: TITLES[index % TITLES.size],
                author = when (val special = REASONED_AUTHORS[bookId] ?: SEARCH_AUTHORS[bookId]) {
                    null -> if (index % 13 == 0) "" else AUTHORS[index % AUTHORS.size]
                    else -> special
                },
                language = "Spanish",
                format = if (index % 6 == 0) BookFormat.PDF else BookFormat.EPUB,
                fileSizeLabel = "1.4 MB",
                progressPercent = index % 100,
                lastOpenedEpochDay = when {
                    index == NEWEST_INDEX -> NEWEST_EPOCH_DAY
                    index % 5 == 0 -> null
                    else -> 19_400L + (index % 400)
                },
            )
        }

        companion object {

            /** The one book with a session newer than every other: the RECENT head, unambiguously. */
            const val NEWEST_INDEX = 777
            const val NEWEST_EPOCH_DAY = 99_999L

            fun id(index: Int): String = "scale-" + index.toString().padStart(4, '0')

            /**
             * Realistic titles: mixed case, accents, a repeated long one. Their own order is deliberately NOT
             * asserted (it depends on the JVM's default locale); they are here so the comparisons cost what
             * they cost on a real library.
             */
            val TITLES = listOf(
                "cien años de soledad",
                "Rayuela",
                "El túnel",
                "Ávila en invierno",
                "Crónica de una muerte anunciada",
                "Pedro Páramo",
                "FICCIONES",
                "La casa de los espíritus",
                "Historia verdadera de la conquista de la Nueva España, tomo primero, edición conmemorativa",
                "Sobre héroes y tumbas",
                "Los ríos profundos",
                "Martín Fierro",
                "Cuentos de la selva",
                "Doña Bárbara",
                "El Señor Presidente",
                "La ciudad y los perros",
            )

            val AUTHORS = listOf(
                "García Márquez, Gabriel",
                "Cortázar, Julio",
                "Rulfo, Juan",
                "Borges, Jorge Luis",
                "Allende, Isabel",
                "Arguedas, José María",
                "Vargas Llosa, Mario",
                "Sábato, Ernesto",
                "Neruda, Pablo",
                "Gallegos, Rómulo",
                "Asturias, Miguel Ángel",
                "Quiroga, Horacio",
                "Onetti, Juan Carlos",
                "Benedetti, Mario",
            )

            /** Four titles whose alphabetical order is the same in every locale: a < b < c < d. */
            val REASONED_TITLES = mapOf(
                "scale-0003" to "Almanaque del sur",
                "scale-0011" to "Bravo, rio de piedra",
                "scale-0025" to "cartas de invierno",
                "scale-0037" to "Delta de arena",
            )

            /** Three authors whose alphabetical order is the same in every locale: a < b < c. */
            val REASONED_AUTHORS = mapOf(
                "scale-0004" to "Achebe, Chinua",
                "scale-0012" to "Bellow, Saul",
                "scale-0026" to "Camus, Albert",
            )

            /** The only books whose author contains "zw"; no other fixture string does. */
            val SEARCH_AUTHORS = mapOf(
                "scale-0007" to "Stefan Zweig",
                "scale-0419" to "Stefan Zweig",
                "scale-1058" to "Stefan Zweig",
            )
        }
    }
}
