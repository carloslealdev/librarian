package dev.carlos.ereader.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.carlos.ereader.EreaderApplication
import dev.carlos.ereader.data.FolderPreferences
import dev.carlos.ereader.data.ThemeMode
import dev.carlos.ereader.ui.library.LibraryScreen
import dev.carlos.ereader.ui.library.LibraryViewModel
import dev.carlos.ereader.ui.navigation.EreaderBottomBar
import dev.carlos.ereader.ui.reader.PdfReaderScreen
import dev.carlos.ereader.ui.reader.ReaderScreen
import dev.carlos.ereader.ui.reader.epub.EpubReaderScreen
import dev.carlos.ereader.ui.reader.rememberBookSnapshot
import dev.carlos.ereader.ui.settings.SettingsScreen
import dev.carlos.ereader.ui.shelves.BookshelvesScreen
import dev.carlos.ereader.ui.shelves.ShelvesViewModel
import kotlinx.coroutines.launch

/** Route table. Keeping it in one object prevents stringly-typed drift between call sites. */
object Routes {
    const val LIBRARY = "library"

    /** M9/T3 (S1): the second top-level destination — the host of the user's shelves. */
    const val BOOKSHELVES = "bookshelves"
    const val READER = "reader/{bookId}"
    const val ARG_BOOK_ID = "bookId"

    /** The one settings surface (M6/T12, S19): app theme today, About/licenses (T17) later. */
    const val SETTINGS = "settings"

    fun reader(bookId: String) = "reader/$bookId"
}

/**
 * Single navigation graph for the app (Jetpack Navigation Compose).
 *
 * The LibraryViewModel is created here, above the NavHost, so both destinations share
 * one instance: the library and the reader stub read the same books. In M3/M4 the
 * readers get their own scoped ViewModels.
 */
@Composable
fun EreaderNavHost() {
    val navController = rememberNavController()
    val context = LocalContext.current
    val app = context.applicationContext as EreaderApplication
    val scope = rememberCoroutineScope()

    val libraryViewModel: LibraryViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                LibraryViewModel(
                    repository = app.appContainer.bookRepository,
                    folderPreferences = app.appContainer.folderPreferences,
                )
            }
        },
    )

    // M9/T4 (S1/S2): the Bookshelves section's state holder, created here above the NavHost for the same
    // reason as the library's — one instance for the destination, so the chosen shelf survives a
    // rotation and every dialog reads the same snapshot. Its writes go through the app graph's shelf
    // repository.
    val shelvesViewModel: ShelvesViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                ShelvesViewModel(
                    repository = app.appContainer.shelfRepository,
                    // M9/T5 (S3): the book picker's candidates are the library's own books, read from the
                    // one library repository so a shelf can only offer what the Library shows.
                    libraryBooks = app.appContainer.bookRepository.books,
                )
            }
        },
    )

    NavHost(navController = navController, startDestination = Routes.LIBRARY) {
        composable(Routes.LIBRARY) {
            // M9/T3 (S1): the bottom bar is hosted by the top-level destinations themselves, not by the
            // NavHost, so the reader and Settings keep their full-bleed layouts untouched. The content
            // consumes the navigation-bar inset the bar below already carries; otherwise the library's
            // own Scaffold pads a second time and leaves a dead strip above the bar.
            Column(modifier = Modifier.fillMaxSize()) {
                LibraryScreen(
                    uiState = libraryViewModel.uiState.collectAsState().value,
                    onToggleLayout = libraryViewModel::toggleLayout,
                    onBookClick = { book -> navController.navigate(Routes.reader(book.id)) },
                    onFolderGranted = { uri ->
                        // The SAF grant is a system interaction, so it stays at the edge (here),
                        // not inside the ViewModel which must remain Android-free where possible.
                        scope.launch {
                            FolderPreferences.persistReadPermission(context, uri)
                            libraryViewModel.onFolderGranted(uri)
                        }
                    },
                    onRescan = libraryViewModel::onRescan,
                    // M6/T12 (S19): the gear in the library bar opens the Settings screen.
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    modifier = Modifier
                        .weight(1f)
                        .consumeWindowInsets(WindowInsets.navigationBars),
                )
                EreaderBottomBar(
                    currentRoute = Routes.LIBRARY,
                    onNavigate = navController::navigateTopLevel,
                )
            }
        }
        composable(Routes.BOOKSHELVES) {
            // M9/T3 (S1): second top-level destination. M9/T4 (S1/S2): the section renders one state
            // snapshot and reports intents; the bar lives here for the same reason as in the Library
            // destination. M9/T5 (S3/S4/S5/S6): the shelf view adds/removes books, flips spine/cover and
            // opens the reader through the SAME navigation expression Library uses — one reader route,
            // no format branch here, so routing and the return path stay identical (S4).
            Column(modifier = Modifier.fillMaxSize()) {
                BookshelvesScreen(
                    uiState = shelvesViewModel.uiState.collectAsState().value,
                    onSelectShelf = shelvesViewModel::selectShelf,
                    onChangePalette = shelvesViewModel::changePalette,
                    onOpenCreateDialog = shelvesViewModel::openCreateDialog,
                    onDismissCreateDialog = shelvesViewModel::dismissCreateDialog,
                    onCreateNameChange = shelvesViewModel::onCreateNameChange,
                    onCreatePaletteChange = shelvesViewModel::onCreatePaletteChange,
                    onConfirmCreate = shelvesViewModel::confirmCreate,
                    onOpenRenameDialog = shelvesViewModel::openRenameDialog,
                    onDismissRenameDialog = shelvesViewModel::dismissRenameDialog,
                    onRenameNameChange = shelvesViewModel::onRenameNameChange,
                    onConfirmRename = shelvesViewModel::confirmRename,
                    onRequestDelete = shelvesViewModel::requestDelete,
                    onDismissDelete = shelvesViewModel::dismissDelete,
                    onConfirmDelete = shelvesViewModel::confirmDelete,
                    onBookClick = { book -> navController.navigate(Routes.reader(book.id)) },
                    onOpenBookDetail = shelvesViewModel::openBookDetail,
                    onDismissBookDetail = shelvesViewModel::dismissBookDetail,
                    onToggleDisplayMode = shelvesViewModel::toggleDisplayMode,
                    onRequestRemoveBook = shelvesViewModel::requestRemoveBook,
                    onDismissRemoveBook = shelvesViewModel::dismissRemoveBook,
                    onConfirmRemoveBook = shelvesViewModel::confirmRemoveBook,
                    onOpenBookPicker = shelvesViewModel::openBookPicker,
                    onDismissBookPicker = shelvesViewModel::dismissBookPicker,
                    onToggleBookPick = shelvesViewModel::toggleBookPick,
                    onConfirmBookPicker = shelvesViewModel::confirmBookPicker,
                    modifier = Modifier
                        .weight(1f)
                        .consumeWindowInsets(WindowInsets.navigationBars),
                )
                EreaderBottomBar(
                    currentRoute = Routes.BOOKSHELVES,
                    onNavigate = navController::navigateTopLevel,
                )
            }
        }
        composable(Routes.SETTINGS) {
            // M6/T12 (S19): the Settings screen reads the SAME stored mode the root paints with and writes
            // it through the one setter in the graph, so the checked row and the painted theme cannot
            // disagree. The write is a DataStore edit, so it runs off the composition in this scope.
            val themeMode by app.appContainer.appThemePreferences.themeMode
                .collectAsState(initial = ThemeMode.DEFAULT)
            SettingsScreen(
                themeMode = themeMode,
                onThemeModeChange = { mode ->
                    scope.launch { app.appContainer.appThemePreferences.setThemeMode(mode) }
                },
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = Routes.READER,
            arguments = listOf(navArgument(Routes.ARG_BOOK_ID) { type = NavType.StringType }),
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments?.getString(Routes.ARG_BOOK_ID)
            val state by libraryViewModel.uiState.collectAsState()
            // M3/T4: the reader gets a *snapshot* of its book (follow-up from the T2 review). The
            // library state is a Room Flow, so resolving the book reactively here would let a rescan
            // rewrite the file's URI, or delete the row, while the reader is displaying it. The
            // latch keeps the version the user tapped; only a process death re-resolves it.
            val book = rememberBookSnapshot(bookId = bookId, books = state.books)
            // Which reader owns the book is decided by `destinationFor` (M4/T2): a pure rule that is
            // unit tested, instead of a branch that only a device could exercise. Both reader
            // screens accept a null book on purpose — routing says "PDF", the screen itself decides
            // that "no file" is an S7 error rather than a rendering failure.
            when (destinationFor(book)) {
                ReaderDestination.STUB -> ReaderScreen(
                    book = book,
                    onBack = { navController.popBackStack() },
                )

                ReaderDestination.PDF -> PdfReaderScreen(
                    book = book,
                    onBack = { navController.popBackStack() },
                    // The screen decides *when* a position is worth writing (debounce while reading,
                    // flush on exit); the repository decides *how* it is stored (S2, R13).
                    onSaveReadingPosition = { update ->
                        app.appContainer.bookRepository.saveReadingPosition(
                            bookId = update.bookId,
                            lastPage = update.lastPage,
                            progressPercent = update.progressPercent,
                            lastOpenedEpochDay = update.lastOpenedEpochDay,
                        )
                    },
                )

                // M4/T2: reflowable EPUB reader (S1 paginated/scroll, S7 DRM/unsupported messages).
                ReaderDestination.EPUB -> EpubReaderScreen(
                    book = book,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

/**
 * M9/T3 (S1): one bottom-bar tap = one top-level destination. Switching keeps each destination's own
 * saved state (a half-typed library search survives a visit to the shelves) and never stacks duplicates.
 */
private fun NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(Routes.LIBRARY) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
