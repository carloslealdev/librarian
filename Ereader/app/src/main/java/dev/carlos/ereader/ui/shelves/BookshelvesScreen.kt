package dev.carlos.ereader.ui.shelves

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.carlos.ereader.R

/**
 * M9/T3 (S1): the Bookshelves destination exists so the bottom bar has its second top-level target
 * and the section has an address in the graph. T4 replaces this placeholder body with the real
 * section (shelf list, creation with name + preset palette, switching, rename, delete).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelvesScreen(modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.bookshelves_title)) }) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.bookshelves_empty))
        }
    }
}
