package dev.carlos.ereader.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.carlos.ereader.EreaderApplication
import dev.carlos.ereader.data.FolderPreferences
import dev.carlos.ereader.model.BookFormat
import dev.carlos.ereader.ui.library.LibraryScreen
import dev.carlos.ereader.ui.library.LibraryViewModel
import dev.carlos.ereader.ui.reader.PdfReaderScreen
import dev.carlos.ereader.ui.reader.ReaderScreen
import kotlinx.coroutines.launch

/** Route table. Keeping it in one object prevents stringly-typed drift between call sites. */
object Routes {
    const val LIBRARY = "library"
    const val READER = "reader/{bookId}"
    const val ARG_BOOK_ID = "bookId"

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

    NavHost(navController = navController, startDestination = Routes.LIBRARY) {
        composable(Routes.LIBRARY) {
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
            )
        }
        composable(
            route = Routes.READER,
            arguments = listOf(navArgument(Routes.ARG_BOOK_ID) { type = NavType.StringType }),
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments?.getString(Routes.ARG_BOOK_ID)
            val state by libraryViewModel.uiState.collectAsState()
            val book = state.books.find { it.id == bookId }
            // M3: PDF books get the real reader; EPUB keeps the stub until M4 ships its renderer.
            when (book?.format) {
                BookFormat.PDF -> PdfReaderScreen(
                    book = book,
                    onBack = { navController.popBackStack() },
                )

                else -> ReaderScreen(
                    book = book,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
