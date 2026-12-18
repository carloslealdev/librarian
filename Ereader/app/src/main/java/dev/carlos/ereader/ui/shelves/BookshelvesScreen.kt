package dev.carlos.ereader.ui.shelves

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.Shelf
import dev.carlos.ereader.model.ShelfBook
import dev.carlos.ereader.model.ShelfDisplayMode
import dev.carlos.ereader.model.ShelfPalette
import dev.carlos.ereader.ui.theme.LocalAppDarkTheme

/**
 * The Bookshelves section (M9/T4, S1/S2): the user's shelves in creation order, switching between them,
 * creating one with a name and a preset palette, renaming it, repainting it and deleting it behind a
 * confirmation.
 *
 * WHAT this is *not*: the bookcase itself — S5's boards, spines and covers live in `ShelfBookcase.kt` and
 * the picking/removing/flipping surfaces below; this screen hosts them, keeps one state snapshot and
 * opens the reader through the `onBookClick` the graph hands it (S4: the same entry point Library uses).
 *
 * WHY a stateless renderer: the shelves and every dialog live in one [ShelvesUiState] held by
 * `ShelvesViewModel` (created by the graph in `EreaderNavHost`). This file keeps no copy of the list —
 * only the switcher menu's own open/closed flag — so the switcher, the palette strip and the panel can
 * never disagree about which shelf is active. Every shelf is drawn in the palette resolved from
 * [LocalAppDarkTheme] (M8's resolved flag, never `ThemeMode`), which is what makes the same stored row
 * legible in both app themes.
 *
 * The layout follows the user's Stitch reference (`design/bookshelves/code.html`): the top bar with the
 * "new shelf" action, the pill that switches shelves through a menu, the palette swatch strip for the
 * active shelf (five dots plus a `+` submenu listing every preset since M9/T7), and the rounded shelf
 * plate painted in the palette's soft colour. The reference's book rows, book-detail sheet and
 * "favorite books" picker are T5's.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelvesScreen(
    uiState: ShelvesUiState,
    onSelectShelf: (Long) -> Unit,
    onChangePalette: (Long, ShelfPalette) -> Unit,
    onOpenCreateDialog: () -> Unit,
    onDismissCreateDialog: () -> Unit,
    onCreateNameChange: (String) -> Unit,
    onCreatePaletteChange: (ShelfPalette) -> Unit,
    onConfirmCreate: () -> Unit,
    onOpenRenameDialog: (Shelf) -> Unit,
    onDismissRenameDialog: () -> Unit,
    onRenameNameChange: (String) -> Unit,
    onConfirmRename: () -> Unit,
    onRequestDelete: (Shelf) -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onBookClick: (Book) -> Unit,
    onOpenBookDetail: (ShelfBook) -> Unit,
    onDismissBookDetail: () -> Unit,
    onToggleDisplayMode: (ShelfBook) -> Unit,
    onRequestRemoveBook: (ShelfBook) -> Unit,
    onDismissRemoveBook: () -> Unit,
    onConfirmRemoveBook: () -> Unit,
    onOpenBookPicker: () -> Unit,
    onDismissBookPicker: () -> Unit,
    onToggleBookPick: (String) -> Unit,
    onConfirmBookPicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val darkTheme = LocalAppDarkTheme.current

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.bookshelves_title)) },
                actions = {
                    IconButton(onClick = onOpenCreateDialog) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.bookshelves_new),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val active = uiState.activeShelf
            if (active == null) {
                NoShelvesState(modifier = Modifier.weight(1f))
            } else {
                ShelfSwitcher(
                    shelves = uiState.orderedShelves,
                    active = active,
                    darkTheme = darkTheme,
                    onSelectShelf = onSelectShelf,
                    onCreate = onOpenCreateDialog,
                )
                ShelfPaletteStrip(
                    active = active,
                    darkTheme = darkTheme,
                    onPaletteSelected = { palette -> onChangePalette(active.id, palette) },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PaletteBadge(palette = active.palette, darkTheme = darkTheme)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { onOpenRenameDialog(active) }) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.shelves_rename),
                        )
                    }
                    IconButton(onClick = { onRequestDelete(active) }) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.shelves_delete),
                        )
                    }
                }
                ShelfPanel(
                    shelf = active,
                    books = uiState.shelfBooks,
                    darkTheme = darkTheme,
                    onAddBooks = onOpenBookPicker,
                    onBookClick = onBookClick,
                    onBookLongClick = onOpenBookDetail,
                    modifier = Modifier.weight(1f),
                )
                // The reference's footer action: a shelf with books can take another one without
                // hunting for a menu. An empty shelf offers the same action inside its empty state.
                if (uiState.shelfBooks.isNotEmpty()) {
                    AddBooksFooter(onAddBooks = onOpenBookPicker)
                }
            }
        }
    }

    // The three surfaces are composed only while their state is up, so nothing sits over the section
    // (or intercepts taps) when they are closed — the same shape the library sheet follows.
    uiState.createDialog?.let { dialog ->
        CreateShelfDialogContent(
            dialog = dialog,
            onNameChange = onCreateNameChange,
            onPaletteChange = onCreatePaletteChange,
            onConfirm = onConfirmCreate,
            onDismiss = onDismissCreateDialog,
        )
    }
    uiState.renameDialog?.let { dialog ->
        RenameShelfDialogContent(
            dialog = dialog,
            onNameChange = onRenameNameChange,
            onConfirm = onConfirmRename,
            onDismiss = onDismissRenameDialog,
        )
    }
    uiState.deleteTarget?.let { target ->
        DeleteShelfDialogContent(
            shelf = target,
            onConfirm = onConfirmDelete,
            onDismiss = onDismissDelete,
        )
    }
    // M9/T5 (S3): the picker, the book-detail sheet and the removal confirmation are composed only while
    // their state is up, so nothing sits over the shelf (or intercepts a tap) once they close.
    uiState.bookPicker?.let { picker ->
        BookPickerDialogContent(
            picker = picker,
            candidates = uiState.pickerCandidates,
            onToggle = onToggleBookPick,
            onConfirm = onConfirmBookPicker,
            onDismiss = onDismissBookPicker,
        )
    }
    uiState.detailBook?.let { shelfBook ->
        ShelfBookDetailSheet(
            shelfBook = shelfBook,
            shelfName = uiState.activeShelf?.name.orEmpty(),
            onToggleDisplayMode = { onToggleDisplayMode(shelfBook) },
            onRemove = { onRequestRemoveBook(shelfBook) },
            onRead = { onBookClick(shelfBook.book) },
            onDismiss = onDismissBookDetail,
        )
    }
    uiState.removeBookTarget?.let { target ->
        RemoveBookDialogContent(
            target = target,
            onConfirm = onConfirmRemoveBook,
            onDismiss = onDismissRemoveBook,
        )
    }
}

/**
 * The "no shelves at all" state (S1/S2): the section's title bar already carries the create action, so
 * this only explains the empty section instead of offering a second create button.
 */
@Composable
private fun NoShelvesState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.AutoStories,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.bookshelves_empty),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.shelves_empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * The shelf switcher (S1: "el usuario debe poder cambiar entre todas sus bookshelfs creadas"), the
 * reference's pill-and-menu: the active shelf's dot and name on the closed pill, the creation-ordered
 * list plus the "new shelf" entry in the menu.
 *
 * WHY the menu is a local `rememberSaveable` flag while everything else lives in the ViewModel: an open
 * menu is not shelf data, and neither a rotation nor the repository can change it. The shelf list itself
 * is never copied here — the switcher is handed `uiState.orderedShelves`.
 */
@Composable
private fun ShelfSwitcher(
    shelves: List<Shelf>,
    active: Shelf,
    darkTheme: Boolean,
    onSelectShelf: (Long) -> Unit,
    onCreate: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val activeColors = ShelfPaletteColors.of(active.palette, darkTheme)

    Row(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.weight(1f, fill = false)) {
            OutlinedButton(
                onClick = { expanded = true },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                ShelfDot(activeColors.accent)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = active.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // Decorative: the pill's own text names the active shelf.
                Icon(imageVector = Icons.Filled.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                shelves.forEach { shelf ->
                    val colors = ShelfPaletteColors.of(shelf.palette, darkTheme)
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ShelfDot(colors.accent)
                                Spacer(Modifier.width(8.dp))
                                Text(shelf.name)
                            }
                        },
                        // Decorative: the menu item's text names the shelf; the check marks the active one.
                        trailingIcon = if (shelf.id == active.id) {
                            { Icon(imageVector = Icons.Filled.Check, contentDescription = null) }
                        } else {
                            null
                        },
                        onClick = {
                            expanded = false
                            onSelectShelf(shelf.id)
                        },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.bookshelves_new)) },
                    // Decorative: the menu item's text names the action.
                    leadingIcon = { Icon(imageVector = Icons.Filled.Add, contentDescription = null) },
                    onClick = {
                        expanded = false
                        onCreate()
                    },
                )
            }
        }
    }
}

/**
 * The header palette strip for the active shelf (S2, and the S2 addendum from M9/T7): at most five
 * labelled swatches — the pure [stripPalettes] rule's choice, always including the active palette — plus
 * a `+` control on the right that opens a submenu listing every preset. Each dot is a labelled
 * radio-like control: its content description is the palette's own name, and the check glyph plus the
 * semantics `selected` state tell TalkBack which preset is in force. Choosing in the submenu reports the
 * same [onPaletteSelected] as a dot tap, so both paths repaint the active shelf through one callback.
 */
@Composable
private fun ShelfPaletteStrip(
    active: Shelf,
    darkTheme: Boolean,
    onPaletteSelected: (ShelfPalette) -> Unit,
) {
    // WHY local and not in the ViewModel: an open menu is not shelf data, the same reason the shelf
    // switcher keeps its own expanded flag.
    var paletteMenuExpanded by rememberSaveable { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        stripPalettes(active = active.palette).forEach { palette ->
            val isSelected = palette == active.palette
            val colors = ShelfPaletteColors.of(palette, darkTheme)
            IconButton(
                onClick = { onPaletteSelected(palette) },
                modifier = Modifier.semantics { selected = isSelected },
            ) {
                Icon(
                    imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.Circle,
                    contentDescription = stringResource(palette.labelRes()),
                    tint = colors.accent,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        // The "+" (S2 addendum): its label names the action, and the menu below it lists every preset.
        Box {
            IconButton(onClick = { paletteMenuExpanded = true }) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.shelves_all_palettes),
                )
            }
            DropdownMenu(
                expanded = paletteMenuExpanded,
                onDismissRequest = { paletteMenuExpanded = false },
            ) {
                ShelfPalette.entries.forEach { palette ->
                    val colors = ShelfPaletteColors.of(palette, darkTheme)
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ShelfDot(colors.accent)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(palette.labelRes()))
                            }
                        },
                        // Decorative: the row's own text names the palette; the check marks the active one.
                        trailingIcon = if (palette == active.palette) {
                            { Icon(imageVector = Icons.Filled.Check, contentDescription = null) }
                        } else {
                            null
                        },
                        modifier = Modifier.semantics { selected = palette == active.palette },
                        onClick = {
                            paletteMenuExpanded = false
                            onPaletteSelected(palette)
                        },
                    )
                }
            }
        }
    }
}

/**
 * The active shelf's palette badge (the reference's genre badge): the palette's soft plate with its ink
 * and its own name, so the current preset is readable as a word and not only as a colour.
 */
@Composable
private fun PaletteBadge(palette: ShelfPalette, darkTheme: Boolean) {
    val colors = ShelfPaletteColors.of(palette, darkTheme)
    Surface(
        shape = CircleShape,
        color = colors.container,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Decorative: the badge's own text names the palette.
            Icon(
                imageVector = Icons.Filled.AutoStories,
                contentDescription = null,
                tint = colors.onContainer,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(palette.labelRes()),
                style = MaterialTheme.typography.labelLarge,
                color = colors.onContainer,
            )
        }
    }
}

/**
 * The alcove plate under the switcher (S5): the active shelf in its own palette, holding either the
 * bookcase (books standing on boards) or, when the shelf is empty, the message plus the action to add
 * books (S3/S5). The plate and the empty copy are painted in the palette's `container`/`onContainer`
 * pair, which is what `ShelfPaletteColorsTest` measures in both app themes.
 */
@Composable
private fun ShelfPanel(
    shelf: Shelf,
    books: List<ShelfBook>,
    darkTheme: Boolean,
    onAddBooks: () -> Unit,
    onBookClick: (Book) -> Unit,
    onBookLongClick: (ShelfBook) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ShelfPaletteColors.of(shelf.palette, darkTheme)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.container,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        if (books.isEmpty()) {
            ShelfEmptyState(shelf = shelf, colors = colors, onAddBooks = onAddBooks)
        } else {
            ShelfBookcase(
                shelfBooks = books,
                colors = colors,
                onBookClick = onBookClick,
                onBookLongClick = onBookLongClick,
            )
        }
    }
}

/**
 * The empty shelf (S5): the message plus the action the spec names — adding books to it. The heading and
 * the sentence keep the palette's `onContainer` ink, so the plate reads in both themes.
 */
@Composable
private fun ShelfEmptyState(
    shelf: Shelf,
    colors: ShelfColors,
    onAddBooks: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // Decorative: the shelf's name and the empty sentence below say everything it illustrates.
        Icon(
            imageVector = Icons.Filled.AutoStories,
            contentDescription = null,
            tint = colors.onContainer,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = shelf.name,
            style = MaterialTheme.typography.headlineSmall,
            color = colors.onContainer,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.shelves_shelf_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onContainer,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAddBooks) {
            // Decorative: the button's own label names the action.
            Icon(imageVector = Icons.Filled.BookmarkAdd, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.shelves_add_books))
        }
    }
}

/**
 * The reference's footer card under the alcove: an always-visible way to add another book to the active
 * shelf without reopening a menu ("¿Otro favorito en este género?" + Añadir, in English and without the
 * random-book suggestion the reference made up).
 */
@Composable
private fun AddBooksFooter(onAddBooks: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.shelves_add_books_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.shelves_add_books_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onAddBooks) {
                // Decorative: the button's own label names the action.
                Icon(imageVector = Icons.Filled.BookmarkAdd, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.shelves_add_books))
            }
        }
    }
}

/** One small filled dot in a palette's accent colour (purely decorative, always beside a name). */
@Composable
private fun ShelfDot(color: Color, size: Dp = 10.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .background(color, CircleShape),
    )
}

/**
 * The create dialog (S2): a name field plus the fixed preset picker — never a free colour picker.
 *
 * The name is validated by `ShelfNameRules` through the field's submit (see [ShelfNameField]), so a
 * blank name closes nothing and shows the error copy under the field; the dialog reads its state from
 * the ViewModel, so a rotation keeps a half-typed name.
 */
@Composable
private fun CreateShelfDialogContent(
    dialog: CreateShelfDialog,
    onNameChange: (String) -> Unit,
    onPaletteChange: (ShelfPalette) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shelves_create_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = dialog.name.text,
                    onValueChange = onNameChange,
                    label = { Text(stringResource(R.string.shelves_name_label)) },
                    isError = dialog.name.showError,
                    supportingText = if (dialog.name.showError) {
                        { Text(stringResource(R.string.shelves_name_required)) }
                    } else {
                        null
                    },
                    singleLine = true,
                )
                Text(
                    text = stringResource(R.string.shelves_palette_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ShelfPalette.entries.forEach { palette ->
                        PaletteOption(
                            palette = palette,
                            selected = palette == dialog.palette,
                            onClick = { onPaletteChange(palette) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.shelves_create_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.shelves_cancel))
            }
        },
    )
}

/** The rename dialog (S2): the same name rule as create, over one existing shelf. */
@Composable
private fun RenameShelfDialogContent(
    dialog: RenameShelfDialog,
    onNameChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shelves_rename_title)) },
        text = {
            OutlinedTextField(
                value = dialog.name.text,
                onValueChange = onNameChange,
                label = { Text(stringResource(R.string.shelves_name_label)) },
                isError = dialog.name.showError,
                supportingText = if (dialog.name.showError) {
                    { Text(stringResource(R.string.shelves_name_required)) }
                } else {
                    null
                },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.shelves_rename_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.shelves_cancel))
            }
        },
    )
}

/**
 * The delete confirmation (S3): names the shelf and says the books stay in the library — deleting a shelf
 * removes only the shelf and its links, never a book, its progress, bookmarks or notes. The destructive
 * answer is painted in the error colour so the last step reads as a removal.
 */
@Composable
private fun DeleteShelfDialogContent(
    shelf: Shelf,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shelves_delete_title)) },
        text = { Text(stringResource(R.string.shelves_delete_message, shelf.name)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.shelves_delete_confirm),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.shelves_cancel))
            }
        },
    )
}

/**
 * One preset in the create dialog's picker: the palette's dot, its name and a selected plate. The whole
 * option is one selectable surface, so the name is its label and `selected` carries the choice.
 */
@Composable
private fun PaletteOption(
    palette: ShelfPalette,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = ShelfPaletteColors.of(palette, darkTheme = LocalAppDarkTheme.current)
    Surface(
        selected = selected,
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.container else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) colors.accent else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ShelfDot(colors.accent, size = 20.dp)
            Text(
                text = stringResource(palette.labelRes()),
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) colors.onContainer else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * The book picker (M9/T5, S3, grown by M9/T8 with a search bar for S9): the library's books that are not
 * already on the shelf, filtered by title and author, with a checkbox each and one confirm that adds the
 * ticked ones. The sheet only reports taps; the candidate list comes from
 * `ShelvesUiState.pickerCandidates`, so a book already on the shelf can never be offered (and therefore
 * never linked twice — the repository's unique index would refuse it anyway).
 *
 * WHY the query is dialog-local session state and the ticks are not: this composable is composed only
 * while `uiState.bookPicker` is up, so closing the dialog discards the query with the composition and the
 * next open starts from the whole pickable list; the ticked set lives in `BookPickerDialog` (the
 * ViewModel), so typing a query that hides a ticked book can never clear the selection. The visible rows
 * and the Add count come from the pure rules ([filterPickerBooks], [pickerAddCount]) — never from the
 * library list, and the count never from the visible rows.
 *
 * WHY the row is `toggleable` with a `Checkbox(onCheckedChange = null)`: TalkBack then reads one
 * checkbox row with the book's title and author, instead of two controls that do the same thing.
 */
@Composable
private fun BookPickerDialogContent(
    picker: BookPickerDialog,
    candidates: List<Book>,
    onToggle: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val rows = filterPickerBooks(candidates, query)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shelves_picker_title, picker.shelfName)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // The field only shows while there is something to search: an empty pickable list has
                // its own sentence and nothing a query could narrow.
                if (candidates.isNotEmpty()) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(stringResource(R.string.shelves_picker_search_label)) },
                        trailingIcon = {
                            // A real button instead of holding backspace: clearing is the way back to
                            // the whole pickable list.
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(
                                        imageVector = Icons.Filled.Clear,
                                        contentDescription = stringResource(R.string.shelves_picker_search_clear),
                                    )
                                }
                            }
                        },
                    )
                }
                when {
                    candidates.isEmpty() -> Text(stringResource(R.string.shelves_picker_empty))
                    rows.isEmpty() -> Text(stringResource(R.string.shelves_picker_no_matches))
                    else -> LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(rows, key = { book -> book.id }) { book ->
                            val checked = book.id in picker.selectedBookIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(
                                        value = checked,
                                        role = Role.Checkbox,
                                        onValueChange = { onToggle(book.id) },
                                    )
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = book.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = book.author,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = picker.selectedBookIds.isNotEmpty(),
            ) {
                Text(
                    stringResource(
                        R.string.shelves_picker_confirm_count,
                        pickerAddCount(candidates, picker.selectedBookIds),
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.shelves_cancel))
            }
        },
    )
}

/**
 * The book-detail sheet (M9/T5, S6): the reference's book-detail modal, carrying the two actions a book
 * on a shelf needs — flip it between spine and cover, and take it off the shelf.
 *
 * WHAT the reference shows that this drops: the genre label (the shelf name stands in its place), the
 * page count (this app has no page counts) and the favourite heart (no favourites model). The Read action
 * is added so the sheet offers the same reader entry point a tap on the book does (S4).
 *
 * WHY the sheet never keeps its own copy of the mode: [shelfBook] comes from the shelf's live links, so
 * the selected chip is whatever the link currently stores. Tapping the other chip reports the flip; the
 * stream's next emission moves the chip. The same book on another shelf is another link, untouched.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShelfBookDetailSheet(
    shelfBook: ShelfBook,
    shelfName: String,
    onToggleDisplayMode: () -> Unit,
    onRemove: () -> Unit,
    onRead: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ShelfCover(
                    book = shelfBook.book,
                    modifier = Modifier
                        .width(72.dp)
                        .aspectRatio(2f / 3f),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = shelfName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = shelfBook.book.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = shelfBook.book.author,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = stringResource(R.string.shelves_book_mode_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = shelfBook.displayMode == ShelfDisplayMode.SPINE,
                    onClick = { if (shelfBook.displayMode != ShelfDisplayMode.SPINE) onToggleDisplayMode() },
                    label = { Text(stringResource(R.string.shelves_mode_spine)) },
                )
                FilterChip(
                    selected = shelfBook.displayMode == ShelfDisplayMode.COVER,
                    onClick = { if (shelfBook.displayMode != ShelfDisplayMode.COVER) onToggleDisplayMode() },
                    label = { Text(stringResource(R.string.shelves_mode_cover)) },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = onRead) {
                    Text(stringResource(R.string.shelves_book_read))
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onRemove) {
                    Text(
                        text = stringResource(R.string.shelves_book_remove),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

/**
 * The removal confirmation (S3): names the book and the shelf and says the book stays in the library with
 * its progress, bookmarks and notes. Only the shelf link goes — the same promise the shelf delete makes,
 * because both are non-destructive by decision.
 */
@Composable
private fun RemoveBookDialogContent(
    target: RemoveBookRequest,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shelves_book_remove_title)) },
        text = { Text(stringResource(R.string.shelves_book_remove_message, target.title, target.shelfName)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.shelves_book_remove_confirm),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.shelves_cancel))
            }
        },
    )
}

