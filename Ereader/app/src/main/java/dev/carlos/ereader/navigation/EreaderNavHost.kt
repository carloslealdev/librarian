package dev.carlos.ereader.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.carlos.ereader.data.MockBooks
import dev.carlos.ereader.ui.library.LibraryScreen
import dev.carlos.ereader.ui.library.LibraryViewModel
import dev.carlos.ereader.ui.reader.ReaderScreen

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
 * Why navigation-compose instead of manual state switching: back stack, system back
 * button, process death restore and deep links come for free. R15 needs a real
 * back stack anyway (reader -> table of contents -> reader).
 */
@Composable
fun EreaderNavHost() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = Routes.LIBRARY) {
        composable(Routes.LIBRARY) {
            val viewModel: LibraryViewModel = viewModel()
            LibraryScreen(
                uiState = viewModel.uiState.collectAsState().value,
                onToggleLayout = viewModel::toggleLayout,
                onBookClick = { book -> navController.navigate(Routes.reader(book.id)) },
            )
        }
        composable(
            route = Routes.READER,
            arguments = listOf(navArgument(Routes.ARG_BOOK_ID) { type = NavType.StringType }),
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments?.getString(Routes.ARG_BOOK_ID)
            ReaderScreen(
                // M2: look up in the Room repository instead of mock data.
                book = MockBooks.findBook(bookId),
                onBack = { navController.popBackStack() },
            )
        }
    }
}
