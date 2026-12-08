package dev.carlos.ereader.ui.library

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.EreaderApplication
import dev.carlos.ereader.R
import dev.carlos.ereader.data.BookRepository
import dev.carlos.ereader.data.MockBooks
import dev.carlos.ereader.data.ReadingStatus
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import dev.carlos.ereader.ui.theme.EreaderTheme

/**
 * Library screen (PRD R2/R3/R4/R6): covers in grid or list layout, book metadata,
 * a "Continue reading" entry point, and visible non-blocking warnings for skipped files.
 *
 * M6/T9 (S9/R9) adds the reading status: every card shows the effective status (a manual choice when
 * there is one, otherwise the status derived from the reading history) and a long-press menu with the
 * three statuses plus "Auto". The rest of the M1 card layouts is deliberately untouched.
 *
 * M6/T7 (S7/R7) adds the sort & filter sheet: one top-bar action opens it, the choices are session state
 * (`rememberSaveable`, never DataStore), and the list both layouts render comes from the single
 * [LibraryUiState.visibleBooks] query.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    uiState: LibraryUiState,
    onToggleLayout: () -> Unit,
    onBookClick: (Book) -> Unit,
    onFolderGranted: (Uri) -> Unit,
    onRescan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The write side of the status menu, resolved once for the whole screen (see the helper below).
    val onSetReadingStatus = rememberReadingStatusWriter()
    // The R7 view (M6/T7, S7): one order and one chip selection for the whole screen, so the radio group,
    // the chips and the list cannot disagree about what is being shown. Session state on purpose —
    // rememberSaveable keeps the chosen view across a rotation, and nothing persists it into DataStore
    // (a remembered order is a new preference with its own migration story: future scope, not T7).
    var sort by rememberSaveable { mutableStateOf(LibrarySort.RECENT) }
    var filters by rememberSaveable(stateSaver = LibraryFiltersSaver) { mutableStateOf(LibraryFilters()) }
    // The sheet is composed only while this is true, so nothing sits over the library when it is closed.
    var sortFilterOpen by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.library_title)) },
                actions = {
                    // R7 (S7): the one way into the sort & filter sheet.
                    IconButton(onClick = { sortFilterOpen = true }) {
                        Icon(
                            imageVector = Icons.Filled.FilterList,
                            contentDescription = stringResource(R.string.library_sort_filter),
                        )
                    }
                    IconButton(onClick = onRescan) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.rescan),
                        )
                    }
                    IconButton(onClick = onToggleLayout) {
                        val showingGrid = uiState.layout == LibraryLayout.GRID
                        Icon(
                            imageVector = if (showingGrid) Icons.Filled.ViewList else Icons.Filled.GridView,
                            contentDescription = stringResource(
                                if (showingGrid) R.string.switch_to_list else R.string.switch_to_grid,
                            ),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        if (uiState.hasFolder) {
            LibraryContent(
                uiState = uiState,
                sort = sort,
                filters = filters,
                onBookClick = onBookClick,
                onSetReadingStatus = onSetReadingStatus,
                modifier = Modifier.padding(innerPadding),
            )
        } else {
            ChooseFolder(
                onFolderGranted = onFolderGranted,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }

    if (sortFilterOpen) {
        LibrarySortFilterSheet(
            sort = sort,
            filters = filters,
            onSortSelected = { sort = it },
            onFormatToggled = { filters = filters.toggleFormat(it) },
            onStatusToggled = { filters = filters.toggleStatus(it) },
            // Clears the chips, not the order: "Recent" is a valid view, and resetting it would change
            // the list for a reason the user did not ask for.
            onClear = { filters = LibraryFilters() },
            onDismissRequest = { sortFilterOpen = false },
        )
    }
}

@Composable
private fun LibraryContent(
    uiState: LibraryUiState,
    sort: LibrarySort,
    filters: LibraryFilters,
    onBookClick: (Book) -> Unit,
    onSetReadingStatus: (Book, ReadingStatus?) -> Unit,
    modifier: Modifier = Modifier,
) {
    // THE one place the library is filtered and sorted (S7): both layouts render this list, so neither
    // can show a different library than the other. Keyed on its inputs so a recomposition that changes
    // none of them does not re-sort a 1,000-book library.
    val visibleBooks = remember(uiState.books, uiState.readingStatusOverrides, sort, filters) {
        uiState.visibleBooks(sort, filters)
    }
    Column(modifier = modifier.fillMaxSize()) {
        if (uiState.isScanning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        uiState.warnings.forEach { warning ->
            WarningBanner(message = warning)
        }
        if (!uiState.hasBooks) {
            EmptyLibrary(modifier = Modifier.fillMaxSize())
            return@Column
        }
        // The chips can exclude every book (a PDF-only library filtered to EPUB): say so instead of
        // showing an empty screen, which would read as a broken library.
        if (visibleBooks.isEmpty()) {
            NoMatchingBooks(modifier = Modifier.fillMaxSize())
            return@Column
        }
        // The entry point is NOT part of the grid/list R7 orders: it answers "where was I?", which is a
        // single most-recent answer by definition (S9's status rule decides it), so re-sorting it by title
        // or hiding it behind a format chip would remove the one thing it is for.
        uiState.continueReading?.let { book ->
            ContinueReadingCard(book = book, onClick = { onBookClick(book) })
            HorizontalDivider()
        }
        when (uiState.layout) {
            LibraryLayout.GRID -> BookGrid(
                uiState = uiState,
                books = visibleBooks,
                onBookClick = onBookClick,
                onSetReadingStatus = onSetReadingStatus,
            )

            LibraryLayout.LIST -> BookList(
                uiState = uiState,
                books = visibleBooks,
                onBookClick = onBookClick,
                onSetReadingStatus = onSetReadingStatus,
            )
        }
    }
}

@Composable
private fun BookGrid(
    uiState: LibraryUiState,
    books: List<Book>,
    onBookClick: (Book) -> Unit,
    onSetReadingStatus: (Book, ReadingStatus?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 140.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(books, key = { it.id }) { book ->
            BookCard(
                book = book,
                // The card renders the *effective* status (S9), resolved by the state so the card cannot
                // drift from what the R7 filter will compute.
                status = uiState.readingStatusOf(book),
                statusOverride = uiState.readingStatusOverrides[book.id],
                onClick = { onBookClick(book) },
                onSetReadingStatus = { status -> onSetReadingStatus(book, status) },
            )
        }
    }
}

@Composable
private fun BookList(
    uiState: LibraryUiState,
    books: List<Book>,
    onBookClick: (Book) -> Unit,
    onSetReadingStatus: (Book, ReadingStatus?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        items(books, key = { it.id }) { book ->
            BookRow(
                book = book,
                status = uiState.readingStatusOf(book),
                statusOverride = uiState.readingStatusOverrides[book.id],
                onClick = { onBookClick(book) },
                onSetReadingStatus = { status -> onSetReadingStatus(book, status) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookCard(
    book: Book,
    status: ReadingStatus,
    statusOverride: ReadingStatus?,
    onClick: () -> Unit,
    onSetReadingStatus: (ReadingStatus?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                // Long press opens the status menu (S9); a normal tap still opens the book, so the M1
                // interaction is unchanged.
                .combinedClickable(
                    onLongClickLabel = stringResource(R.string.library_reading_status_change),
                    onLongClick = { menuExpanded = true },
                    onClick = onClick,
                ),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                BookCover(book = book, modifier = Modifier.fillMaxWidth().height(140.dp))
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = book.author,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BookMetadata(book = book, modifier = Modifier.padding(top = 4.dp))
                Spacer(modifier = Modifier.height(6.dp))
                // Its own row instead of one more chip inside BookMetadata: the metadata row is width
                // constrained in a narrow grid cell, and a third chip there would ellipsize the file size.
                ReadingStatusBadge(status = status)
            }
        }
        BookStatusMenu(
            expanded = menuExpanded,
            currentOverride = statusOverride,
            onDismissRequest = { menuExpanded = false },
            onStatusSelected = onSetReadingStatus,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRow(
    book: Book,
    status: ReadingStatus,
    statusOverride: ReadingStatus?,
    onClick: () -> Unit,
    onSetReadingStatus: (ReadingStatus?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onLongClickLabel = stringResource(R.string.library_reading_status_change),
                    onLongClick = { menuExpanded = true },
                    onClick = onClick,
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(book = book, modifier = Modifier.size(width = 44.dp, height = 62.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = book.author,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BookMetadata(book = book)
            }
            // The badge joins the existing trailing percentage instead of becoming a row of its own: the
            // list is wide, and a 44dp cover cannot carry a chip the way the grid's 140dp one could.
            Column(
                modifier = Modifier.padding(start = 8.dp),
                horizontalAlignment = Alignment.End,
            ) {
                if (book.progressPercent in 1..99) {
                    Text(
                        text = "${book.progressPercent}%",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                ReadingStatusBadge(status = status)
            }
        }
        BookStatusMenu(
            expanded = menuExpanded,
            currentOverride = statusOverride,
            onDismissRequest = { menuExpanded = false },
            onStatusSelected = onSetReadingStatus,
        )
    }
}

/**
 * The status chip every card shows (S9): a small label, distinct from the format badge next to it.
 *
 * It renders the *effective* status, not the stored one: a book at 40% marked "finished" by hand has
 * to read "Finished", and a book with no override at all reads whatever the progress says.
 */
@Composable
private fun ReadingStatusBadge(
    status: ReadingStatus,
    modifier: Modifier = Modifier,
) {
    Text(
        text = readingStatusLabel(status),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * The long-press menu: the three statuses plus "Auto", in that order (S9).
 *
 * "Auto" is a real choice, not a reset button hidden at the bottom: it is what every book starts with and
 * what the user returns to when they no longer want to override the progress. It is therefore listed last
 * and checked like the others. The check mark shows the *stored* choice, so a book that is derived as
 * "reading" shows Auto as current — which is the truth about what is stored.
 */
@Composable
private fun BookStatusMenu(
    expanded: Boolean,
    currentOverride: ReadingStatus?,
    onDismissRequest: () -> Unit,
    onStatusSelected: (ReadingStatus?) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest) {
        ReadingStatus.entries.forEach { status ->
            DropdownMenuItem(
                text = { Text(readingStatusLabel(status)) },
                onClick = {
                    onStatusSelected(status)
                    onDismissRequest()
                },
                trailingIcon = if (currentOverride == status) {
                    { Icon(imageVector = Icons.Filled.Check, contentDescription = null) }
                } else {
                    null
                },
            )
        }
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(stringResource(R.string.library_reading_status_auto)) },
            onClick = {
                // null = clear the column, so the derived status applies again.
                onStatusSelected(null)
                onDismissRequest()
            },
            trailingIcon = if (currentOverride == null) {
                { Icon(imageVector = Icons.Filled.Check, contentDescription = null) }
            } else {
                null
            },
        )
    }
}

/** The user-visible name of [status]: the enum names are the stored format, not the UI copy. */
@Composable
internal fun readingStatusLabel(status: ReadingStatus): String = stringResource(
    when (status) {
        ReadingStatus.TO_READ -> R.string.library_reading_status_to_read
        ReadingStatus.READING -> R.string.library_reading_status_reading
        ReadingStatus.FINISHED -> R.string.library_reading_status_finished
    },
)

/**
 * The write path for the status menu (S9), resolved from the process-wide graph.
 *
 * WHY here and not through the navigation call site like the folder picker: the library screen is built
 * from a state snapshot, and the only caller that could hand it a callback is the navigation graph —
 * which M6/T9 deliberately leaves untouched. Resolving the container is the same lookup
 * `EreaderNavHost` performs one level up and the same one the EPUB reader does for its own writes, so
 * there is still exactly one [BookRepository] (one write queue) in the process.
 *
 * The cast is safe-by-construction in the app and a no-op elsewhere (a `@Preview` has no application
 * graph): a preview that shows the cards must not crash while rendering them.
 */
@Composable
private fun rememberReadingStatusWriter(): (Book, ReadingStatus?) -> Unit {
    val context = LocalContext.current
    return remember(context.applicationContext) {
        val repository =
            (context.applicationContext as? EreaderApplication)?.appContainer?.bookRepository
        { book: Book, status: ReadingStatus? -> repository?.setReadingStatus(book.id, status) }
    }
}

/**
 * Cover placeholder: real covers arrive in M2 (R2 says covers visible for all books).
 * The color distinguishes format so the layout is testable today.
 */
@Composable
private fun BookCover(
    book: Book,
    modifier: Modifier = Modifier,
) {
    // Real cover cached on disk (S4); decode failures fall back to the placeholder.
    val cover = book.coverPath?.let { path ->
        remember(path) { runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
    }
    if (cover != null) {
        Image(
            bitmap = cover.asImageBitmap(),
            contentDescription = book.title,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(RoundedCornerShape(8.dp)),
        )
        return
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                when (book.format) {
                    BookFormat.EPUB -> MaterialTheme.colorScheme.primaryContainer
                    BookFormat.PDF -> MaterialTheme.colorScheme.tertiaryContainer
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!book.supported) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        } else {
            Text(
                text = book.title.take(1),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun BookMetadata(
    book: Book,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        FormatBadge(format = book.format)
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "${book.language} · ${book.fileSizeLabel}",
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FormatBadge(
    format: BookFormat,
    modifier: Modifier = Modifier,
) {
    Text(
        text = format.name,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun ContinueReadingCard(
    book: Book,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(12.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.MenuBook,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.continue_reading),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { book.progressPercent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** First-run state (S1): no folder granted yet — the library is one SAF grant away. */
@Composable
private fun ChooseFolder(
    onFolderGranted: (Uri) -> Unit,
    modifier: Modifier = Modifier,
) {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> uri?.let(onFolderGranted) }

    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.FolderOpen,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.choose_folder_explanation),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = { launcher.launch(null) }) {
            Text(stringResource(R.string.choose_folder))
        }
    }
}

/** PRD R6: a broken/unsupported file is skipped with a visible, non-blocking warning. */
@Composable
private fun WarningBanner(
    message: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

/**
 * Nothing survives the chips (S7): the library has books, but not one matches the selection.
 *
 * WHY its own state instead of reusing [EmptyLibrary]: "no books yet" and "no books match these filters"
 * call for different actions from the user — one is a folder to grant, the other a chip to clear — and a
 * single message would send them looking for a missing folder that is right there.
 */
@Composable
private fun NoMatchingBooks(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.FilterList,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.library_filter_empty),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun EmptyLibrary(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.MenuBook,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.empty_library),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun LibraryScreenGridPreview() {
    EreaderTheme {
        LibraryScreen(
            uiState = LibraryUiState(
                books = MockBooks.books,
                warnings = MockBooks.warnings,
                hasFolder = true,
            ),
            onToggleLayout = {},
            onBookClick = {},
            onFolderGranted = {},
            onRescan = {},
        )
    }
}
