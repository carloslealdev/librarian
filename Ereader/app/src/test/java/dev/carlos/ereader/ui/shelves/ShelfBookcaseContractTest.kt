package dev.carlos.ereader.ui.shelves

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wiring tripwires for the shelf view (M9/T5, S3/S4/S5/S6), in the house pattern of
 * `BookshelvesContractTest` and `LibraryDeleteBookContractTest`.
 *
 * WHAT is pinned: the arrangement and mode rules are JVM-tested (`ShelfBookcaseLayoutTest`,
 * `ShelfBooksRulesTest`, `SpinePaletteColorsTest`), so what no JVM test can see is the seam —
 *  - the shelf's books come from `ShelfRepository.observeShelfBooks`, never from a second query or the
 *    screen itself, and only for the active shelf;
 *  - flipping a book's mode, removing it and adding books go through the repository's own methods;
 *  - no shelf action deletes a book (S3): the shelves package never reaches a book delete, and the
 *    removal copy says the book stays in the library;
 *  - tapping a book on a shelf opens the reader through the ONE `Routes.reader(book.id)` expression
 *    Library already uses (S4) — no second reader route, no format branch in the shelves destination;
 *  - the bookcase scrolls lazily, arranges rows through the pure rule and reads its board colour from
 *    the active shelf's palette (S5).
 *
 * Compose UI needs a device, so the wiring is pinned from the source text as the other contract tests do.
 */
class ShelfBookcaseContractTest {

    private fun source(relativePath: String): String {
        val file = File("src/main/java/dev/carlos/ereader/$relativePath")
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText().replace("\r\n", "\n")
    }

    private fun strings(): String {
        val file = File("src/main/res/values/strings.xml")
        assertTrue("strings not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private fun stringValue(name: String): String {
        val match = Regex("<string name=\"$name\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL).find(strings())
        assertTrue("missing string resource: $name", match != null)
        return match!!.groupValues[1]
    }

    private fun String.count(needle: String): Int = windowed(needle.length).count { it == needle }

    private fun shelvesSources(): Map<String, String> {
        val root = File("src/main/java/dev/carlos/ereader/ui/shelves")
        assertTrue("the shelves package must exist", root.isDirectory)
        return root.listFiles().orEmpty()
            .filter { it.isFile && it.extension == "kt" }
            .associate { it.name to it.readText().replace("\r\n", "\n") }
    }

    @Test
    fun `the shelf view paints the books loaded for the active shelf`() {
        val viewModel = source("ui/shelves/ShelvesViewModel.kt")
        val screen = source("ui/shelves/BookshelvesScreen.kt")

        assertEquals(
            "one shelf-books read, through the repository's own stream (S3: no phantom entries)",
            1,
            viewModel.count("repository.observeShelfBooks("),
        )
        assertTrue(
            "the read is scoped to the active shelf's id",
            viewModel.contains("repository.observeShelfBooks(shelfId)"),
        )
        assertTrue("the screen paints the resolved shelf books", screen.contains("uiState.shelfBooks"))
        assertFalse("the screen must not read the repository itself", screen.contains("observeShelfBooks"))
        assertFalse("the screen must not touch the repository at all", screen.contains("ShelfRepository"))
    }

    @Test
    fun `spine and cover are the user's choice per link and persist through the repository`() {
        val viewModel = source("ui/shelves/ShelvesViewModel.kt")
        val screen = source("ui/shelves/BookshelvesScreen.kt")

        assertEquals(
            "one mode write, on the link's own repository method (S6)",
            1,
            viewModel.count("repository.setShelfBookDisplayMode("),
        )
        assertTrue(
            "the flip goes through the pure rule, never an inline when",
            viewModel.contains("displayMode = flippedDisplayMode("),
        )
        assertTrue("the shelf id written is the active shelf's", viewModel.contains("val shelfId = _uiState.value.activeShelf?.id ?: return"))
        assertTrue("the sheet offers the spine choice", screen.contains("R.string.shelves_mode_spine"))
        assertTrue("the sheet offers the cover choice", screen.contains("R.string.shelves_mode_cover"))
        assertFalse(
            "the sheet reads the link's stored mode, not a screen-local copy",
            screen.contains("remember { mutableStateOf(ShelfDisplayMode"),
        )
    }

    @Test
    fun `adding books offers the library's unshelved books and writes each pick`() {
        val viewModel = source("ui/shelves/ShelvesViewModel.kt")
        val screen = source("ui/shelves/BookshelvesScreen.kt")
        val navHost = source("navigation/EreaderNavHost.kt")

        assertEquals("one add write", 1, viewModel.count("repository.addBookToShelf("))
        assertTrue("the candidates come from the pure rule", viewModel.contains("pickedBooksForAdd("))
        assertTrue(
            "the library's books reach the ViewModel from the library repository",
            navHost.contains("libraryBooks = app.appContainer.bookRepository.books,"),
        )
        assertTrue("the empty shelf offers adding books", screen.contains("R.string.shelves_add_books"))
        assertTrue("the picker is composed from the state", screen.contains("uiState.bookPicker?.let"))
    }

    @Test
    fun `removing a book only drops the link and the copy says the book stays in the library`() {
        val viewModel = source("ui/shelves/ShelvesViewModel.kt")
        val screen = source("ui/shelves/BookshelvesScreen.kt")

        assertEquals(
            "one remove write, on the repository's own link delete (S3)",
            1,
            viewModel.count("repository.removeBookFromShelf("),
        )
        val confirm = viewModel.substringAfter("fun confirmRemoveBook(").substringBefore("// ---")
        assertFalse("removing a book from a shelf must never delete the shelf", confirm.contains("deleteShelf"))
        shelvesSources().forEach { (name, source) ->
            assertFalse(
                "$name: no shelf action may delete a book or its reading data (S3)",
                source.contains("deleteBook") || source.contains("BookRepository"),
            )
            assertFalse("$name: the shelves package never deletes a book row", source.contains("deleteBookById"))
        }
        assertTrue("the confirmation copy is composed", screen.contains("uiState.removeBookTarget?.let"))
        val message = stringValue("shelves_book_remove_message")
        assertTrue("the message names the book: $message", message.contains("%1\$s"))
        assertTrue("the message names the shelf: $message", message.contains("%2\$s"))
        assertTrue("the message says the book stays in the library: $message", message.contains("stays in your library"))
    }

    @Test
    fun `tapping a book on a shelf opens the same reader entry point Library uses`() {
        val navHost = source("navigation/EreaderNavHost.kt")
        val screen = source("ui/shelves/BookshelvesScreen.kt")
        val bookcase = source("ui/shelves/ShelfBookcase.kt")

        val bookshelves = navHost
            .substringAfter("composable(Routes.BOOKSHELVES)")
            .substringBefore("composable(Routes.SETTINGS)")
        assertTrue(
            "the Bookshelves destination navigates to the reader exactly as Library does",
            bookshelves.contains("onBookClick = { book -> navController.navigate(Routes.reader(book.id)) },"),
        )
        assertEquals(
            "both top-level destinations use the one navigation expression",
            2,
            navHost.count("navController.navigate(Routes.reader(book.id))"),
        )
        assertEquals("one reader route builder", 1, navHost.count("fun reader(bookId: String)"))
        assertEquals("one reader destination in the graph", 1, navHost.count("route = Routes.READER"))
        assertFalse("the shelves destination adds no format branch", bookshelves.contains("destinationFor"))
        assertFalse("the shelves destination adds no reader screen", bookshelves.contains("EpubReaderScreen"))
        assertFalse("the shelves destination adds no PDF reader screen", bookshelves.contains("PdfReaderScreen"))
        assertFalse("the shelves destination adds no reader snapshot", bookshelves.contains("rememberBookSnapshot"))
        assertTrue("the screen takes the book tap callback", screen.contains("onBookClick: (Book) -> Unit"))
        assertFalse("the screen never navigates itself", screen.contains("navController"))
        assertFalse("the screen never names a route", screen.contains("Routes."))
        assertTrue("a book tap opens the reader from the bookcase", bookcase.contains("onBookClick("))
    }

    @Test
    fun `the bookcase scrolls lazily and lays its rows out through the pure rules`() {
        val bookcase = source("ui/shelves/ShelfBookcase.kt")

        assertTrue("long shelves scroll lazily (S5)", bookcase.contains("LazyColumn("))
        assertFalse("the shelf must not eagerly lay out every book", bookcase.contains("verticalScroll"))
        assertTrue("rows are packed by the pure rule", bookcase.contains("packShelfRows("))
        assertTrue("the packed rows are remembered per shelf and width", bookcase.contains("remember(shelfBooks, maxWidth)"))
        assertTrue("rows are keyed so one changed book does not rebuild the shelf", bookcase.contains("key = { row ->"))
        assertTrue("spines stand at the height the rule gives them", bookcase.contains("spineHeightDp("))
        assertTrue("spine leathers come from the pure tone rule", bookcase.contains("spineToneFor("))
        assertTrue("covers keep the library's 2:3 box", bookcase.contains("aspectRatio("))
        assertTrue("covers show the whole cover", bookcase.contains("ContentScale.Fit"))
        assertTrue("covers load from the cached cover file like the library grid", bookcase.contains("BitmapFactory.decodeFile("))
    }

    @Test
    fun `the shelf board is painted from the active shelf palette in both app themes`() {
        val screen = source("ui/shelves/BookshelvesScreen.kt")
        val bookcase = source("ui/shelves/ShelfBookcase.kt")

        assertTrue("the section paints the bookcase for the active shelf", screen.contains("ShelfBookcase("))
        assertTrue(
            "the panel resolves the active palette from the resolved dark flag (M8 layering)",
            screen.contains("ShelfPaletteColors.of(shelf.palette, darkTheme)"),
        )
        assertTrue("the board takes the palette's board colour", bookcase.contains("color = colors.board"))
        assertTrue("the board lip takes the palette's edge colour", bookcase.contains("lipColor = colors.boardLip"))
        assertFalse("the shelves UI never imports the theme mode", bookcase.contains("ThemeMode"))
    }
}
