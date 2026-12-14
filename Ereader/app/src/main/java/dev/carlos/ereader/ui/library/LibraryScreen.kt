package dev.carlos.ereader.ui.library

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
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
import kotlinx.coroutines.launch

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
 *
 * M6/T8 (S8/R8) adds the search: the bar's search action turns the title slot into an inline text field,
 * the field is composed only while the search is up, and the typed query joins the same
 * [LibraryUiState.visibleBooks] query as the R7 order and chips (search ∩ filters, then sorted).
 *
 * M6/T11 (S11/R29) added backup/restore: the bar's ⋮ menu held one entry that opened the "Backup /
 * restore" sheet, whose two actions are SAF export/import of the reading data. The restore is a
 * replace-all (the user's decision: "Reemplazo total"), so the picked file is decoded and planned first and
 * only the confirmation dialog can start the transaction; the outcome (restored/skipped, or the reason the
 * file was refused) arrives as a snackbar.
 *
 * M6/T12 (S19) moved that entry: the bar's ⋮ menu existed only to host it, so a Settings gear took the slot
 * and the backup section (sheet, dialog, SAF actions) lives in `ui/settings/SettingsScreen.kt` unchanged
 * (S11 rule 5 always planned that migration). The library keeps no backup wiring at all — a second entry
 * point would be a second place to keep the replace-all promise.
 *
 * M6/T15 (S14) adds the destructive entry: the long-press menu both card layouts already render gains
 * "Delete book" behind a confirmation dialog. The action deletes the file from the device, so the label says
 * deleted instead of "removed from the shelf", the dialog says it cannot be undone, and the rules — the
 * question, the answer, the failure sentence — live in `LibraryDeleteBook.kt`, where a JVM test holds them.
 * A failure reuses this screen's snackbar: a delete that silently failed would read as a success, and the
 * user would stop looking for a book that is still there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    uiState: LibraryUiState,
    onToggleLayout: () -> Unit,
    onBookClick: (Book) -> Unit,
    onFolderGranted: (Uri) -> Unit,
    onRescan: () -> Unit,
    // S19: the one way into the Settings screen. The library does not open it itself: navigation belongs to
    // the graph, exactly as it does for a book tap.
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The write side of the status menu, resolved once for the whole screen (see the helper below).
    val onSetReadingStatus = rememberReadingStatusWriter()
    // The delete flow (M6/T15, S14): the question, its two answers, and the sentence for when the book
    // survives. One snackbar host for the screen — a failure has to say "the book was NOT deleted", because
    // the card staying on screen is not by itself an answer.
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val delete = rememberLibraryDeleteBook(
        onFailure = { failure -> scope.launch { snackbarHostState.showSnackbar(failure.text(context)) } },
    )
    // The R7 view (M6/T7, S7): one order and one chip selection for the whole screen, so the radio group,
    // the chips and the list cannot disagree about what is being shown. Session state on purpose —
    // rememberSaveable keeps the chosen view across a rotation, and nothing persists it into DataStore
    // (a remembered order is a new preference with its own migration story: future scope, not T7).
    var sort by rememberSaveable { mutableStateOf(LibrarySort.RECENT) }
    var filters by rememberSaveable(stateSaver = LibraryFiltersSaver) { mutableStateOf(LibraryFilters()) }
    // The sheet is composed only while this is true, so nothing sits over the library when it is closed.
    var sortFilterOpen by rememberSaveable { mutableStateOf(false) }
    // The library search (M6/T8, S8/R8): one state for the whole screen — whether the field is up and what
    // is typed. Session state for the same reason as the chips, plus one rule of its own: closing the
    // search clears the query (see LibrarySearchState), so a hidden field cannot keep hiding books.
    var search by rememberSaveable(stateSaver = LibrarySearchStateSaver) { mutableStateOf(LibrarySearchState()) }
    val focusManager = LocalFocusManager.current
    // Read once, outside the non-composable callbacks below: these are composable reads.
    val keyboard = LocalSoftwareKeyboardController.current
    // Dismissing the search lowers the field, drops the keyboard and clears the query in one step.
    val closeSearch: () -> Unit = {
        keyboard?.hide()
        focusManager.clearFocus()
        search = search.close()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                // The title slot is where the field lives while searching: the library's own title has no
                // room to share with a text input, and an inline field on a 360dp phone only fits one of
                // the two (the lesson of the EPUB top bar, S6/S20).
                title = {
                    if (search.isActive) {
                        LibrarySearchField(
                            query = search.query,
                            onQueryChange = { search = search.onQueryChange(it) },
                            onClear = { search = search.onQueryChange("") },
                        )
                    } else {
                        Text(stringResource(R.string.library_title))
                    }
                },
                actions = {
                    if (search.isActive) {
                        // While the field is up the bar has exactly one job: close it (with the query).
                        IconButton(onClick = closeSearch) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.library_search_close),
                            )
                        }
                    } else {
                        // R8 (S8): the one way into the search field.
                        IconButton(onClick = { search = search.open() }) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = stringResource(R.string.library_search),
                            )
                        }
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
                        // S19 (entry point decided at T12 start): a Settings gear REPLACED the T11 ⋮
                        // overflow menu, because that menu existed only to host the backup entry, which
                        // now lives in the Settings screen (S11 rule 5). One slot, one destination.
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = stringResource(R.string.library_settings),
                            )
                        }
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
                query = search.query,
                onBookClick = onBookClick,
                onSetReadingStatus = onSetReadingStatus,
                onDeleteRequested = delete.onDeleteRequested,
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

    // M6/T15 (S14): the confirmation, composed only while a book is waiting for an answer — the same rule the
    // sheet above follows, so nothing sits over the library when nothing is being asked. The dialog names the
    // book, says the file leaves the device and that it cannot be undone, and its two buttons are the whole
    // answer: one deletes, one forgets the question.
    val pendingDelete = delete.request.book
    if (pendingDelete != null) {
        DeleteBookDialog(
            bookTitle = pendingDelete.title,
            onConfirm = delete.onConfirm,
            onDismiss = delete.onCancel,
        )
    }

    // The backup sheet, its confirmation dialog and its SAF flow moved to the Settings screen in M6/T12
    // (S19, S11 rule 5): the library composes none of them, so nothing here can restore anything.
}

/**
 * The delete confirmation (M6/T15, S14): one book, one irreversible action, two answers.
 *
 * WHAT each half of the text is for: the title repeats the menu entry (the user just tapped it), the message
 * names the book — so a wrong long-press is visible before it is too late — says the file is deleted from the
 * device with its reading data, and says it cannot be undone. The destructive button reads "Delete" in the
 * error colour, the same word as the entry, so nothing is softened on the way to the file.
 *
 * WHY a cancel button on a dialog that a tap outside already dismisses: this is the last place where the user
 * can stop, and an answer reachable only by tapping outside the box is an answer that is easy to miss.
 */
@Composable
private fun DeleteBookDialog(
    bookTitle: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_delete_title)) },
        text = { Text(stringResource(R.string.library_delete_message, bookTitle)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.library_delete_confirm),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.library_delete_cancel))
            }
        },
    )
}

/**
 * The inline search field the library top bar becomes while searching (M6/T8, S8/R8).
 *
 * WHAT it does: filters as the user types — every keystroke reaches the state, and the one
 * [LibraryUiState.visibleBooks] query re-runs — so there is nothing to submit and the IME's search key
 * only dismisses the keyboard.
 *
 * WHY it takes the title slot and hides the other bar actions while it is up: a text field needs width to
 * be usable, and on a 360dp phone (the most common Android width) a field sharing the bar with four
 * actions leaves a slot too narrow to read what was typed. While the field is up the bar has one job —
 * close it — and closing it brings the actions back.
 *
 * The two affordances are different on purpose: the trailing clear empties the field and leaves the user
 * typing, while the bar's close (see the caller) lowers the field *and* clears the query. Both empty the
 * library's filter, so no hidden text can keep books out of sight.
 */
@Composable
private fun LibrarySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // Focus (and so raise the keyboard) as soon as the field appears: opening the search and then having
    // to tap the field is one tap of pure ceremony, and the keyboard is what the user came for.
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focusRequester),
        singleLine = true,
        placeholder = { Text(text = stringResource(R.string.library_search_placeholder)) },
        trailingIcon = {
            // A real button instead of holding backspace until the field is empty: clearing is the way
            // back to the whole library.
            if (query.isNotEmpty()) {
                IconButton(onClick = onClear) {
                    Icon(
                        imageVector = Icons.Filled.Clear,
                        contentDescription = stringResource(R.string.library_search_clear),
                    )
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        // The list filters while typing, so the IME key has nothing left to trigger: it hides the keyboard
        // and lets the user look at the results.
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        // A field in an app bar, not a form: its own container would read as a floating box next to the
        // title it replaced.
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
        ),
    )
}

@Composable
private fun LibraryContent(
    uiState: LibraryUiState,
    sort: LibrarySort,
    filters: LibraryFilters,
    query: String,
    onBookClick: (Book) -> Unit,
    onSetReadingStatus: (Book, ReadingStatus?) -> Unit,
    onDeleteRequested: (Book) -> Unit,
    modifier: Modifier = Modifier,
) {
    // THE one place the library is searched, filtered and sorted (S7/S8): both layouts render this list,
    // so neither can show a different library than the other. Keyed on its inputs so a recomposition that
    // changes none of them does not re-sort a 1,000-book library — and the query is one of those inputs,
    // or typing would never repaint the list.
    val visibleBooks = remember(uiState.books, uiState.readingStatusOverrides, sort, filters, query) {
        uiState.visibleBooks(sort, filters, query)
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
        // The chips can exclude every book (a PDF-only library filtered to EPUB), and so can a search: say
        // so instead of showing an empty screen, which would read as a broken library.
        if (visibleBooks.isEmpty()) {
            NoMatchingBooks(
                // With a query typed, the search is the narrowing the user just made, so it owns the
                // sentence; blaming the chips when the search excluded everything would send them to the
                // wrong control.
                messageRes = if (query.isNotBlank()) R.string.library_search_empty else R.string.library_filter_empty,
                modifier = Modifier.fillMaxSize(),
            )
            return@Column
        }
        // The entry point is NOT part of the grid/list R7 orders: it answers "where was I?", which is a
        // single most-recent answer by definition (S9's status rule decides it), so re-sorting it by title
        // or hiding it behind a format chip would remove the one thing it is for. The library search (S8)
        // leaves it alone for the same reason: it is a fixed entry point, not a row of the result list.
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
                onDeleteRequested = onDeleteRequested,
            )

            LibraryLayout.LIST -> BookList(
                uiState = uiState,
                books = visibleBooks,
                onBookClick = onBookClick,
                onSetReadingStatus = onSetReadingStatus,
                onDeleteRequested = onDeleteRequested,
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
    onDeleteRequested: (Book) -> Unit,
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
                onDeleteRequested = { onDeleteRequested(book) },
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
    onDeleteRequested: (Book) -> Unit,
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
                onDeleteRequested = { onDeleteRequested(book) },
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
    onDeleteRequested: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                // Long press opens the book's menu — the reading status (S9) and, since M6/T15, deleting the
                // book (S14); a normal tap still opens the book, so the M1 interaction is unchanged. The label
                // names the menu and not one of its entries: it stopped describing a status change alone.
                .combinedClickable(
                    onLongClickLabel = stringResource(R.string.library_book_actions),
                    onLongClick = { menuExpanded = true },
                    onClick = onClick,
                ),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                // M8/T2 (S2): "los cards de los libros cuando se muestran en grid no muestran la portada
                // completa de los libros". The cover box takes the book's own 2:3 proportion and the cover
                // *fits* inside it, so nothing is cropped: the card grows taller instead of the cover
                // losing its top and bottom (the old fixed 140.dp box cropped both, because a grid column
                // is wider than 2:3). The list row keeps its own fixed box and Crop.
                BookCover(
                    book = book,
                    modifier = Modifier.fillMaxWidth().aspectRatio(COVER_ASPECT_RATIO),
                    contentScale = ContentScale.Fit,
                )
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
            onDeleteSelected = onDeleteRequested,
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
    onDeleteRequested: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onLongClickLabel = stringResource(R.string.library_book_actions),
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
            onDeleteSelected = onDeleteRequested,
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
 * The book's long-press menu: the three statuses plus "Auto", in that order (S9), and the destructive
 * "Delete book" entry below a divider (M6/T15, S14).
 *
 * "Auto" is a real choice, not a reset button hidden at the bottom: it is what every book starts with and
 * what the user returns to when they no longer want to override the progress. It is therefore listed last
 * among the statuses and checked like the others. The check mark shows the *stored* choice, so a book that
 * is derived as "reading" shows Auto as current — which is the truth about what is stored.
 *
 * WHY deleting sits under its own divider instead of reading as one more choice: every entry above it is
 * reversible and this one is not, so the menu must not present them as the same kind of thing. The label is
 * "Delete book" (never "Remove from shelf") because the file leaves the device, and it is painted with the
 * error tone so the difference is visible before the tap rather than only after it.
 */
@Composable
private fun BookStatusMenu(
    expanded: Boolean,
    currentOverride: ReadingStatus?,
    onDismissRequest: () -> Unit,
    onStatusSelected: (ReadingStatus?) -> Unit,
    onDeleteSelected: () -> Unit,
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
        HorizontalDivider()
        DropdownMenuItem(
            text = {
                Text(
                    text = stringResource(R.string.library_delete_book),
                    color = MaterialTheme.colorScheme.error,
                )
            },
            // The same shape as every entry above: the choice reaches the caller and the popup closes before
            // anything happens. What the caller does with it — ask, never delete — is the point of the
            // confirmation (S14): the dialog is what keeps a stray long-press from removing a file.
            onClick = { onDeleteSelected(); onDismissRequest() },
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
 * Width:height of a grid cover box (M8/T2, S2) — a book cover's own proportion, the one the list row
 * already approximated with its 44x62 dp box. WHY a constant here and not a magic pair per call site:
 * the ratio is the *reason* the whole cover is visible, so it is named once and the card below derives
 * its height from it (`aspectRatio` on a `fillMaxWidth` box) instead of a fixed dp height that every
 * column width crops differently.
 */
private const val COVER_ASPECT_RATIO = 2f / 3f

/**
 * Cover placeholder: real covers arrive in M2 (R2 says covers visible for all books).
 * The color distinguishes format so the layout is testable today.
 */
@Composable
private fun BookCover(
    book: Book,
    modifier: Modifier = Modifier,
    // Crop is the historical default (the list row): the caller that wants the whole cover — the grid,
    // since M8/T2 — says so. Keeping the default is what makes the list byte-identical to before.
    contentScale: ContentScale = ContentScale.Crop,
) {
    // Real cover cached on disk (S4); decode failures fall back to the placeholder.
    val cover = book.coverPath?.let { path ->
        remember(path) { runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
    }
    if (cover != null) {
        Image(
            bitmap = cover.asImageBitmap(),
            contentDescription = book.title,
            contentScale = contentScale,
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
 * Nothing survives the chips or the search (S7/S8): the library has books, but not one matches.
 *
 * WHY its own state instead of reusing [EmptyLibrary]: "no books yet" and "no books match" call for
 * different actions from the user — one is a folder to grant, the other a chip to clear or a query to
 * shorten — and a single message would send them looking for a missing folder that is right there.
 * Which of the two sentences is shown is the caller's choice: with text in the search field, the search
 * is what has to give.
 */
@Composable
private fun NoMatchingBooks(@StringRes messageRes: Int, modifier: Modifier = Modifier) {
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
            text = stringResource(messageRes),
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
            onOpenSettings = {},
        )
    }
}
