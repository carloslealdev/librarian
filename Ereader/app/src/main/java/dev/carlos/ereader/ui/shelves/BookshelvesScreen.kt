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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import dev.carlos.ereader.model.Shelf
import dev.carlos.ereader.model.ShelfPalette
import dev.carlos.ereader.ui.theme.LocalAppDarkTheme

/**
 * The Bookshelves section (M9/T4, S1/S2): the user's shelves in creation order, switching between them,
 * creating one with a name and a preset palette, renaming it, repainting it and deleting it behind a
 * confirmation.
 *
 * WHAT this is *not*: the bookcase itself. S5's boards, spines and covers, adding/removing books and the
 * per-book mode toggle belong to T5 — this screen paints the active shelf in its palette with an empty
 * state until then, so the section is complete for S1/S2 without pretending a shelf has books.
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
 * active shelf, and the rounded shelf plate painted in the palette's soft colour. The reference's book
 * rows, book-detail sheet and "favorite books" picker are T5's.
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
                ShelfPanel(active = active, darkTheme = darkTheme, modifier = Modifier.weight(1f))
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
 * The five preset swatches for the active shelf (S2, the reference's header strip). Each swatch is a
 * labelled radio-like control: its content description is the palette's own name, and the check glyph
 * plus the semantics `selected` state tell TalkBack which preset is in force.
 */
@Composable
private fun ShelfPaletteStrip(
    active: Shelf,
    darkTheme: Boolean,
    onPaletteSelected: (ShelfPalette) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShelfPalette.entries.forEach { palette ->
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
 * The plate under the switcher: the active shelf in its own palette, with the empty state until T5 draws
 * the bookcase. The heading and the sentence are painted in the palette's `onContainer` ink, which is
 * the pair `ShelfPaletteColorsTest` measures in both app themes.
 */
@Composable
private fun ShelfPanel(active: Shelf, darkTheme: Boolean, modifier: Modifier = Modifier) {
    val colors = ShelfPaletteColors.of(active.palette, darkTheme)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.container,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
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
                text = active.name,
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
