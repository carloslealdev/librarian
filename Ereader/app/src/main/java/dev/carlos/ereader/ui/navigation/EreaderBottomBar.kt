package dev.carlos.ereader.ui.navigation

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import dev.carlos.ereader.R
import dev.carlos.ereader.navigation.Routes

/**
 * M9/T3 (S1): the app's first bottom bar — the two top-level destinations, Library and Bookshelves.
 *
 * The bar is hosted by the top-level destinations themselves (Library, Bookshelves) instead of the
 * NavHost, so the reader and the Settings screen keep their full-bleed layouts untouched. Selection
 * is derived from the route the caller is showing: the bar cannot disagree with the screen behind it.
 */
@Composable
fun EreaderBottomBar(
    currentRoute: String,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationBar(modifier = modifier) {
        BottomDestination(
            route = Routes.LIBRARY,
            selected = currentRoute == Routes.LIBRARY,
            icon = Icons.Filled.LibraryBooks,
            label = stringResource(R.string.tab_library),
            onNavigate = onNavigate,
        )
        BottomDestination(
            route = Routes.BOOKSHELVES,
            selected = currentRoute == Routes.BOOKSHELVES,
            icon = Icons.Filled.CollectionsBookmark,
            label = stringResource(R.string.tab_bookshelves),
            onNavigate = onNavigate,
        )
    }
}

@Composable
private fun RowScope.BottomDestination(
    route: String,
    selected: Boolean,
    icon: ImageVector,
    label: String,
    onNavigate: (String) -> Unit,
) {
    NavigationBarItem(
        selected = selected,
        onClick = { onNavigate(route) },
        // The label already names the destination; a second spoken copy would just repeat it.
        icon = { Icon(imageVector = icon, contentDescription = null) },
        label = { Text(label) },
        alwaysShowLabel = true,
    )
}
