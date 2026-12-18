package dev.carlos.ereader.ui.shelves

import dev.carlos.ereader.model.ShelfPalette
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wiring tripwires for the Bookshelves section (M9/T4, S1/S2), in the house pattern of
 * `LibrarySortFilterContractTest` and `BottomNavContractTest`.
 *
 * WHAT is pinned: the rules themselves are JVM-tested (`ShelvesStateTest`, `ShelfPaletteColorsTest`,
 * `ShelfRulesTest`), so what no JVM test can see is the seam between them —
 *  - the section's shelves live in ONE state holder, created by the graph above the NavHost and rendered
 *    by a stateless screen (a second copy of the list would let the switcher and the panel disagree);
 *  - the create/rename dialogs reject a blank name through `ShelfNameRules`, not a local blank check;
 *  - create, rename and delete call the repository methods (and the palette strip the palette one);
 *  - deleting a shelf asks first, and the confirmation promises the books stay in the library (S3);
 *  - the palette presets are the user's reference's five plus the T7 growth to 15+ (S2 addendum), each
 *    named in `strings.xml`, and their colours are resolved from `LocalAppDarkTheme` — never from
 *    `ThemeMode` (M8's layering rule);
 *  - the header strip shows at most five dots plus a `+` that opens a submenu listing every palette,
 *    and both paths repaint the active shelf through the same callback (M9/T7).
 *
 * Compose UI needs a device, so the wiring is pinned from the source text as the other contract tests do.
 */
class BookshelvesContractTest {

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

    private fun String.count(needle: String): Int = windowed(needle.length).count { it == needle }

    @Test
    fun `the section state lives in one ViewModel created by the graph above the NavHost`() {
        val navHost = source("navigation/EreaderNavHost.kt")

        assertTrue(
            "the section's state holder is created next to the Library's, above the NavHost",
            navHost.contains("val shelvesViewModel: ShelvesViewModel = viewModel("),
        )
        assertEquals("one construction of the state holder", 1, navHost.count("ShelvesViewModel("))
        assertTrue(
            "it reads the one shelf repository of the app graph",
            navHost.contains("repository = app.appContainer.shelfRepository,"),
        )
        assertTrue(
            "the Bookshelves destination renders the collected state",
            navHost.contains("uiState = shelvesViewModel.uiState.collectAsState().value"),
        )
        assertTrue(
            "the ViewModel is created above the NavHost graph",
            navHost.indexOf("viewModelFactory") < navHost.indexOf("NavHost("),
        )
    }

    @Test
    fun `the screen is a stateless renderer of the one state holder`() {
        val screen = source("ui/shelves/BookshelvesScreen.kt")
        val viewModel = source("ui/shelves/ShelvesViewModel.kt")

        assertTrue("the screen takes the one snapshot", screen.contains("uiState: ShelvesUiState"))
        assertEquals(
            "exactly one state holder for the section's shelves",
            1,
            viewModel.count("MutableStateFlow(ShelvesUiState())"),
        )
        assertFalse("the screen must not hold a second copy of the state", screen.contains("collectAsState"))
        assertFalse("the screen must not build the section state itself", screen.contains("mutableStateOf(ShelvesUiState"))
        assertFalse("the screen must not touch the repository directly", screen.contains("ShelfRepository"))
    }

    @Test
    fun `the dialogs validate the shelf name through ShelfNameRules`() {
        val state = source("ui/shelves/ShelvesState.kt")
        val screen = source("ui/shelves/BookshelvesScreen.kt")

        assertEquals(
            "the one name rule is the only validation seam (shared with the repository and the restore)",
            1,
            state.count("ShelfNameRules.validated("),
        )
        assertTrue("the field's submit goes through the rule", state.contains("fun submit(): ShelfNameSubmit"))
        assertFalse("the screen must not trim the name itself", screen.contains(".trim()"))
        assertFalse("the screen must not test blankness itself", screen.contains("isBlank()"))
        assertTrue("the dialog marks the field with the error state", screen.contains("isError = "))
        assertTrue(
            "the dialog shows the error copy from strings.xml",
            screen.contains("R.string.shelves_name_required"),
        )
    }

    @Test
    fun `creating, renaming and deleting call the repository methods`() {
        val viewModel = source("ui/shelves/ShelvesViewModel.kt")

        assertEquals("one create write", 1, viewModel.count("repository.createShelf("))
        assertEquals("one rename write", 1, viewModel.count("repository.renameShelf("))
        assertEquals("one delete write", 1, viewModel.count("repository.deleteShelf("))
        assertEquals("one palette write", 1, viewModel.count("repository.changeShelfPalette("))
        assertTrue("a create stores the validated name", viewModel.contains("name = submit.name"))
        assertTrue("a create stores the chosen preset key", viewModel.contains("paletteKey = dialog.palette.key"))
        assertTrue("a create stamps the creation day", viewModel.contains("createdAtEpochDay = today()"))
        assertTrue("a rename stores the validated name", viewModel.contains("name = submit.name"))
    }

    @Test
    fun `deleting a shelf asks first and the confirmation says the books stay in the library`() {
        val viewModel = source("ui/shelves/ShelvesViewModel.kt")
        val screen = source("ui/shelves/BookshelvesScreen.kt")
        val strings = strings()

        // The request only raises the confirmation; the write happens in the confirmed answer (S3).
        val request = viewModel
            .substringAfter("fun requestDelete(")
            .substringBefore("fun confirmDelete(")
        assertTrue("the request opens the confirmation", request.contains("deleteTarget = "))
        assertFalse("requesting a delete must write nothing", request.contains("repository."))
        assertTrue(
            "the confirmed answer calls the repository delete",
            viewModel.substringAfter("fun confirmDelete(").contains("repository.deleteShelf("),
        )
        assertTrue(
            "the confirmation names the shelf through the message",
            screen.contains("stringResource(R.string.shelves_delete_message, "),
        )
        assertTrue(
            "the confirmation has its destructive answer",
            screen.contains("R.string.shelves_delete_confirm"),
        )
        assertTrue(
            "the message says the books stay in the library: " +
                Regex("<string name=\"shelves_delete_message\">.*</string>").find(strings)?.value,
            Regex(
                "<string name=\"shelves_delete_message\">[^<]*%1\\\$s[^<]*books on it stay in your library",
            ).containsMatchIn(strings),
        )
    }

    @Test
    fun `the palette presets are fifteen plus and every one is named in strings xml`() {
        val strings = strings()
        val paletteFile = source("ui/shelves/ShelfPaletteColors.kt")

        // S2 addendum (M9/T7): the first five are still the reference's five; the list grew to 15+.
        assertTrue(
            "S2 addendum asks for at least 15 presets, found ${ShelfPalette.entries.size}",
            ShelfPalette.entries.size >= 15,
        )
        assertEquals(
            listOf("terracotta", "sage", "amber", "plum", "cedar"),
            ShelfPalette.entries.take(5).map { it.key },
        )
        val expectedLabels = mapOf(
            "terracotta" to "Terracotta",
            "sage" to "Forest",
            "amber" to "Honey",
            "plum" to "Plum",
            "cedar" to "Cedar",
            "ocean" to "Ocean",
            "indigo" to "Indigo",
            "moss" to "Moss",
            "rosewood" to "Rosewood",
            "sand" to "Sand",
            "ember" to "Ember",
            "teal" to "Teal",
            "lavender" to "Lavender",
            "graphite" to "Graphite",
            "ochre" to "Ochre",
        )
        assertEquals(
            "every preset must have a pinned English label",
            expectedLabels.keys.toList(),
            ShelfPalette.entries.map { it.key },
        )
        assertEquals("two presets must never share a label", 15, expectedLabels.values.toSet().size)
        expectedLabels.forEach { (key, label) ->
            assertTrue(
                "missing English label for the $key preset",
                strings.contains("<string name=\"shelf_palette_$key\">$label</string>"),
            )
            assertTrue(
                "the label lookup must point at shelf_palette_$key",
                paletteFile.contains("R.string.shelf_palette_$key"),
            )
        }
    }

    @Test
    fun `the header strip shows at most five dots plus a submenu that lists every palette`() {
        val screen = source("ui/shelves/BookshelvesScreen.kt")
        val state = source("ui/shelves/ShelvesState.kt")
        val strings = strings()

        // The count decision is a pure rule in the shelves package, pinned by `ShelvesStateTest`.
        assertTrue(
            "the strip choice lives in a pure rule in the shelves package",
            state.contains("fun stripPalettes("),
        )
        assertTrue(
            "the rule caps the strip at five dots (S2 addendum)",
            state.contains("const val SHELF_STRIP_PALETTE_LIMIT: Int = 5"),
        )
        val strip = screen
            .substringAfter("private fun ShelfPaletteStrip(")
            .substringBefore("@Composable\nprivate fun PaletteBadge(")
        // The row splits at the weight spacer: the dots come from the pure rule, the submenu after the
        // "+" lists every preset itself.
        val dots = strip.substringBefore("Spacer(Modifier.weight(1f))")
        val submenu = strip.substringAfter("Spacer(Modifier.weight(1f))")
        assertTrue(
            "the strip's dots are the pure rule's choice for the active palette",
            dots.contains("stripPalettes(active = active.palette)"),
        )
        assertFalse(
            "the strip must not render every preset as its own dot",
            dots.contains("ShelfPalette.entries"),
        )
        // The "+" is a labelled control (the label rule in `AccessibilityContractTest`) opening a submenu
        // that lists every available palette, NOT only the five dots.
        assertTrue("the + opens the submenu through a local open flag", strip.contains("var paletteMenuExpanded by rememberSaveable"))
        assertTrue("the + button opens the submenu", strip.contains("IconButton(onClick = { paletteMenuExpanded = true })"))
        assertTrue(
            "the + control carries a strings.xml label",
            strip.contains("contentDescription = stringResource(R.string.shelves_all_palettes)"),
        )
        assertTrue(
            "the + label lives in strings.xml",
            strings.contains("<string name=\"shelves_all_palettes\">"),
        )
        assertTrue("the submenu is a DropdownMenu", submenu.contains("DropdownMenu("))
        assertTrue(
            "the submenu lists every available palette",
            submenu.contains("ShelfPalette.entries.forEach { palette ->"),
        )
        assertTrue("each submenu row is a menu item", submenu.contains("DropdownMenuItem("))
        assertTrue(
            "each submenu row names its palette from strings.xml",
            strip.contains("stringResource(palette.labelRes())"),
        )
        // Choosing in the submenu repaints the active shelf exactly as a strip tap does: both paths call
        // the same callback with the chosen palette, wired to the active shelf's id.
        assertEquals(
            "both the strip dots and the submenu items choose through onPaletteSelected(palette)",
            2,
            strip.count("onPaletteSelected(palette)"),
        )
        assertTrue(
            "the strip repaints the active shelf through the one palette write",
            screen.contains("onPaletteSelected = { palette -> onChangePalette(active.id, palette) },"),
        )
        assertEquals(
            "the create dialog keeps its own every-preset row (S2 addendum: accepted behaviour)",
            2,
            screen.count("ShelfPalette.entries.forEach { palette ->"),
        )
        assertTrue(
            "the create dialog's palette row still scrolls horizontally (accepted in S2 addendum)",
            screen.contains("Modifier.horizontalScroll(rememberScrollState())"),
        )
    }

    @Test
    fun `the shelf panel paints the active palette from the resolved app theme`() {
        val screen = source("ui/shelves/BookshelvesScreen.kt")
        val paletteFile = source("ui/shelves/ShelfPaletteColors.kt")

        assertTrue(
            "the panel paints the active shelf, not a fixed shelf",
            screen.contains("uiState.activeShelf"),
        )
        assertTrue(
            "the palette colours are resolved from the resolved dark flag (M8 layering)",
            screen.contains("LocalAppDarkTheme.current"),
        )
        assertTrue("the screen paints through the one palette mapping", screen.contains("ShelfPaletteColors.of("))
        assertFalse(
            "the shelves UI never imports the theme mode",
            screen.contains("dev.carlos.ereader.data.ThemeMode"),
        )
        assertFalse(
            "the shelves UI never branches on the theme mode",
            screen.contains("ThemeMode."),
        )
        assertFalse(
            "the palette mapping never imports the theme mode",
            paletteFile.contains("dev.carlos.ereader.data.ThemeMode"),
        )
    }

    @Test
    fun `the empty states keep their copy and the empty shelf offers adding books`() {
        val screen = source("ui/shelves/BookshelvesScreen.kt")

        assertTrue("no shelves at all keeps the existing empty copy", screen.contains("R.string.bookshelves_empty"))
        assertTrue(
            "a shelf with no books shows its own empty sentence",
            screen.contains("R.string.shelves_shelf_empty"),
        )
        // M9/T5 replaced the T4 placeholder plate with the bookcase: the empty shelf now offers the
        // action S5 asks for, and the bookcase itself is wired by `ShelfBookcaseContractTest`.
        assertTrue(
            "the empty shelf offers adding books (S5)",
            screen.contains("R.string.shelves_add_books"),
        )
    }
}
