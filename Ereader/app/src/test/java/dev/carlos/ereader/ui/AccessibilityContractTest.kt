package dev.carlos.ereader.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TalkBack labels and the fontScale audit (M6/T13, spec S12/R28).
 *
 * WHAT this pins, and why it needs the source:
 *
 *  - **Every icon-only action is named.** An `IconButton` draws a glyph and nothing else, so its
 *    `contentDescription` *is* its only name; a missing one is a button TalkBack announces as "unlabelled
 *    button". No JVM test can see the rendered tree, and a UI test that walks it would only cover the
 *    screens it visits — the source rule covers every screen that exists, including the ones added
 *    tomorrow.
 *  - **The decorative nulls are deliberate and counted.** An icon inside a row or card that already
 *    carries text must keep `contentDescription = null`: a label there would make TalkBack read the same
 *    sentence twice. The per-file counts are the honest form of that rule — they cannot prove an icon is
 *    decorative, but they force every new `null` to be added here on purpose, next to the reason.
 *  - **The anti-spoiler drag pill is reachable.** It is the one touch control in the app that is drawn
 *    without text (a coloured pill over the mask), so a screen reader had no way to find it, and touch
 *    exploration could not activate it.
 *  - **No text-bearing container claims a fixed height.** S12 requires the UI not to clip at
 *    `fontScale` 2.0; `sp` already scales, so the only way text gets cut off vertically is a container
 *    that refuses to grow. This scans for exactly that, with the non-text exceptions named one by one.
 *
 * Font sizes at 2.0 and the rendered result are the device smoke's job (T18); what a JVM test can hold
 * down is that no component *asks* to be too short.
 */
class AccessibilityContractTest {

    private val sourceRoot = File("src/main/java/dev/carlos/ereader")

    @Test
    fun `every icon button carries a localized label`() {
        val unlabelled = mainSources().flatMap { (path, source) ->
            unlabelledIconButtonLines(source).map { line -> "$path:$line" }
        }

        assertTrue(
            "these IconButtons paint a glyph with no contentDescription from strings.xml, so TalkBack " +
                "announces them as an unlabelled button:\n" + unlabelled.joinToString("\n"),
            unlabelled.isEmpty(),
        )
    }

    /**
     * Where `contentDescription = null` is allowed to be, and why.
     *
     * Each entry is "the icon is decorative because the node around it already says it": a menu row whose
     * text names the choice, a glyph beside a sentence or a labelled button, a cover image whose card reads
     * the book, a thumbnail labelled by its page number. The counts make additions deliberate; they are not
     * a style preference.
     */
    private val decorativeNullSites = mapOf(
        // The two check marks of the long-press status menu (the row text names the status), the grid
        // card's "unsupported file" glyph, the continue-reading glyph (the card reads the book), and the
        // four large empty/warning illustrations that sit above their sentence.
        "ui/library/LibraryScreen.kt" to 8,
        // The bottom bar's two destination glyphs: each NavigationBarItem carries its own visible label
        // ("Library" / "Bookshelves"), so the icon adds no text of its own (M9/T3).
        "ui/navigation/EreaderBottomBar.kt" to 1,
        // Edit and Delete glyphs beside the detail sheet's own labelled buttons.
        "ui/reader/epub/EpubAnnotationDetailsSheet.kt" to 2,
        // The Edit glyph of a row whose text is the selected quote.
        "ui/reader/epub/EpubAnnotationsSheet.kt" to 1,
        // The BookmarkBorder glyph of a bookmark row (its label is the row's text), in both readers.
        "ui/reader/epub/EpubBookmarksSheet.kt" to 1,
        "ui/reader/pdf/PdfBookmarksSheet.kt" to 1,
        // The open-failure illustration, which is followed by the message that explains it.
        "ui/reader/epub/EpubReaderScreen.kt" to 1,
        // The search field's leading glyph: the placeholder names the field.
        "ui/reader/epub/EpubSearchSheet.kt" to 1,
        // The page thumbnail: the page number under the cell is its label.
        "ui/reader/pdf/PdfTableOfContentsSheet.kt" to 1,
        // The rendered page bitmap (book content, not a control) and the unreadable-document glyph.
        "ui/reader/PdfReaderScreen.kt" to 2,
        // The reader stub's illustration, above its placeholder message.
        "ui/reader/ReaderScreen.kt" to 1,
        // The Bookshelves section's decorative glyphs: the switcher's drop-down arrow, the menu's
        // active-shelf check and new-shelf plus (each item's own text names it), the palette badge's glyph
        // (the badge text names the palette), the empty-section illustration above its sentence, the empty
        // shelf's illustration, the BookmarkAdd glyph of the two "Add books" buttons (their own labels
        // name the action), and the check marking the active palette in the header strip's "+" submenu
        // (the submenu row's own text names the palette) (M9/T4/T5/T7).
        "ui/shelves/BookshelvesScreen.kt" to 9,
        // The cover image of a book standing front-facing: the title strip over the cover and the detail
        // sheet's heading name the book, so the picture itself is decorative (M9/T5, S5).
        "ui/shelves/ShelfBookcase.kt" to 1,
        // The backup row's glyph: the row carries its own label.
        "ui/settings/SettingsScreen.kt" to 1,
    )

    @Test
    fun `decorative icons stay confined to the documented sites`() {
        val found = mutableMapOf<String, Int>()

        mainSources().forEach { (path, source) ->
            val count = source.windowed("contentDescription = null".length)
                .count { it == "contentDescription = null" }
            if (count > 0) found[path] = count
        }

        val unexpected = found.filterKeys { it !in decorativeNullSites }
        assertTrue(
            "these files draw an icon with contentDescription = null and are not documented as " +
                "decorative:\n" + unexpected.keys.joinToString("\n") +
                "\nIf the icon is decorative (a row or card already says it in words), add the file to " +
                "AccessibilityContractTest.decorativeNullSites. If it is a control, give it a label " +
                "from strings.xml.",
            unexpected.isEmpty(),
        )

        val drifted = decorativeNullSites.filter { (path, expected) -> found[path] != expected }
        assertTrue(
            "the decorative-null count no longer matches:\n" +
                drifted.entries.joinToString("\n") { (path, expected) ->
                    "$path: documented $expected, found ${found[path] ?: 0}"
                } +
                "\nUpdate the count next to its reason, or label the icon if it became a control.",
            drifted.isEmpty(),
        )
    }

    @Test
    fun `the anti-spoiler drag pill announces itself and can be activated`() {
        val overlay = text("ui/reader/spoiler/AntiSpoilerOverlay.kt")

        assertTrue(
            "the pill (the app's only text-less control) carries a localized description",
            overlay.contains("contentDescription = handleDescription"),
        )
        // A name TalkBack cannot act on is half a control: touch exploration never reaches a custom
        // `pointerInput`. The semantics action reuses the pill's own tap callback, so no behaviour is
        // added — only the way a screen reader triggers the one that exists.
        assertTrue(
            "the pill exposes an accessibility click action",
            overlay.contains("onClick(label = handleDescription)"),
        )
        assertTrue(
            "the label comes from strings.xml like every other description",
            overlay.contains("val handleDescription = stringResource(R.string.anti_spoiler_handle)"),
        )
    }

    /**
     * The only fixed heights in the app, each with the reason it cannot clip text.
     *
     * S12's rule is "no fixed `height()` where text can grow": a pill, badge, chip, dialog button, sheet
     * row or app-bar title sizes itself from its padding and its `sp` text, so at `fontScale` 2.0 the box
     * grows with the glyphs. Anything left in this list must therefore be an image, an icon, a placeholder
     * or a gesture handle.
     */
    private val allowedFixedHeights = mapOf(
        // M8/T2 (S2) removed the grid card's one fixed height (".height(140.dp)", the cover art): the cover
        // box now derives its height from the cover's own 2:3 proportion (`aspectRatio` on a full-width
        // box), so nothing in the library claims a fixed height any more and the card grows with its
        // column. It is gone from this list on purpose — see the staleness check below.
        "ui/reader/spoiler/AntiSpoilerOverlay.kt" to listOf(
            ".height(AntiSpoilerGeometry.PILL_HEIGHT_DP.dp)" to "the drag pill: a gesture handle with no " +
                "text, and the number the edge-zone arithmetic is derived from",
        ),
        "ui/reader/pdf/PdfTableOfContentsSheet.kt" to listOf(
            ".height(120.dp)" to "the thumbnail placeholder that keeps the grid from reflowing while " +
                "pages render (no text)",
        ),
        // M9/T5 (S5): a board is a wooden ledge drawn under its books — a graphic with no text, so its
        // thickness cannot clip anything at fontScale 2.0. The spine bands are `Spacer`s (exempt).
        "ui/shelves/ShelfBookcase.kt" to listOf(
            ".height(ShelfBookcaseMetrics.BOARD_HEIGHT_DP.dp)" to "the shelf board: a wooden ledge under " +
                "the books, no text",
        ),
    )

    @Test
    fun `no text-bearing container claims a fixed height`() {
        val found = mutableListOf<Pair<String, String>>()

        mainSources().forEach { (path, source) ->
            source.lines().forEachIndexed { index, line ->
                // Spacers are deliberate empty gaps, not containers of anything.
                if (line.contains(".height(") && !line.contains("Spacer")) {
                    found += path to line.trim()
                }
            }
        }

        val undocumented = found.filter { (path, line) ->
            allowedFixedHeights[path]?.any { (needle, _) -> line.contains(needle) } != true
        }
        assertTrue(
            "these fixed heights are not documented as text-free. If the container holds text, size it " +
                "with its padding or `heightIn(min = ...)` instead, so it can grow at fontScale 2.0:\n" +
                undocumented.joinToString("\n") { (path, line) -> "$path: $line" },
            undocumented.isEmpty(),
        )

        // The exceptions have to stay real: a needle that matches nothing means the component changed
        // shape and its reason is now stale.
        val stale = allowedFixedHeights.flatMap { (path, needles) ->
            needles.filter { (needle, _) ->
                mainSources()[path]?.lines()?.any { it.contains(needle) && !it.contains("Spacer") } != true
            }
        }
        assertTrue(
            "documented non-text heights that no longer exist: " + stale.joinToString { it.first },
            stale.isEmpty(),
        )
    }

    // ---------------------------------------------------------------- the label rule's own shape

    /**
     * The label rule reads CODE, and these four samples are the same trap in four shapes.
     *
     * WHY the rule needs its own tests: it is a source grep, so the needle can appear in the one place it
     * is supposed to police. A commented-out label inside an unlabelled block satisfied it once — the T13
     * verification's M3b mutation — and the rule then vouched for a button TalkBack reads as "unlabelled
     * button", which is worse than having no rule. The first three samples must be reported; the fourth,
     * a label written in code, must not, or the rule would be satisfied by reporting everything.
     */
    @Test
    fun `the label rule cannot be fed by a comment`() {
        val lineComment = """
            fun Toolbar() {
                IconButton(onClick = onBack) {
                    // contentDescription = stringResource(R.string.back)
                    Icon(Icons.Filled.Close, contentDescription = null)
                }
            }
        """.trimIndent()
        val blockComment = """
            fun Toolbar() {
                IconButton(onClick = onBack) {
                    /* contentDescription = stringResource(R.string.back) */ Icon(Icons.Filled.Close)
                }
            }
        """.trimIndent()
        // The comment sits INSIDE the needle, so the needle's two halves are code and the comment between
        // them is not a label: [stripComments] leaves a space where the comment was (two tokens must never
        // fuse into a third), so the halves stay apart and the button is still unlabelled. Writing a label
        // around a comment is the one shape this rule will not credit — write the label plainly instead.
        val splitNeedle = """
            fun Toolbar() {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = /* the arrow's name */ stringResource(R.string.back),
                    )
                }
            }
        """.trimIndent()
        val realLabel = """
            fun Toolbar() {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.back))
                }
            }
        """.trimIndent()

        mapOf(
            "a line comment" to lineComment,
            "a block comment" to blockComment,
            "a needle split by a comment" to splitNeedle,
        ).forEach { (shape, source) ->
            assertEquals(
                "$shape carrying the label needle satisfied the rule, so an IconButton with no name of " +
                    "its own would pass",
                listOf(2),
                unlabelledIconButtonLines(source),
            )
        }

        assertEquals(
            "a label written in code must satisfy the rule (otherwise the rule only textbook-passes by " +
                "reporting every button)",
            emptyList<Int>(),
            unlabelledIconButtonLines(realLabel),
        )
    }

    /**
     * A failure has to point at the line a human can open, not at the line the stripped text would give.
     *
     * WHY: the rule strips comments from each call block, and a multi-line comment collapses several lines
     * into one, so any line number taken from the stripped text drifts further the more prose precedes the
     * button — a failure message that sends its reader to the wrong line of a 400-line screen file. The one
     * thing a source-level failure has going for it is that it names a real place; this pins that.
     */
    @Test
    fun `label failures report the line of the unstripped source`() {
        val source = """
            /* A block comment
               that spans three
               lines. */
            fun Toolbar() {
                // A line comment above the button.
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.Close)
                }
                IconButton(onClick = onForward) {
                    Icon(Icons.Filled.Add)
                }
            }
        """.trimIndent()

        assertEquals(
            "each unlabelled button is reported at its own line in the file: the three-line block comment " +
                "above collapses to one line when stripped, which would shift both reports up by two",
            listOf(6, 9),
            unlabelledIconButtonLines(source),
        )
    }

    // ---------------------------------------------------------------- source helpers

    /**
     * The label rule itself: the lines of the `IconButton(` calls in [source] that have no name.
     *
     * Shared by the three tests above on purpose — a rule copied into its own test proves nothing about
     * the rule the main-source scan runs. The needle has to be found in CODE. `// contentDescription =
     * stringResource(…)` inside an unlabelled block used to satisfy it while the button still had no name
     * (the T13 verification's M3b mutation), so comments are removed before the match — while the LINE
     * NUMBER comes from [callBlocks], which reads the source as written.
     */
    private fun unlabelledIconButtonLines(source: String): List<Int> =
        callBlocks(source, "IconButton(")
            .filter { (_, block) -> !stripComments(block).contains("contentDescription = stringResource(") }
            .map { (line, _) -> line }

    private fun text(relativePath: String): String {
        val file = File(sourceRoot, relativePath)
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private fun mainSources(): Map<String, String> {
        assertTrue("source root not found at ${sourceRoot.absolutePath}", sourceRoot.isDirectory)
        return sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            // Relative paths: every allowlist below (and every failure message) speaks the same
            // repository-relative language as the sources themselves.
            .associate {
                it.relativeTo(sourceRoot).path.replace('\\', '/') to it.readText()
            }
    }

    /**
     * Every call of [opener] in [source], as `line number -> the call's own text`.
     *
     * The block is the call's argument list plus its trailing lambda — `IconButton(onClick = …) { Icon(…) }`
     * is one unit, and the label lives in the lambda — so "the call contains a label" cannot be fooled by
     * a label belonging to the next composable. Matches that start inside a comment are skipped: the KDoc
     * above the bars describes these controls, and prose is not a call.
     */
    private fun callBlocks(source: String, opener: String): List<Pair<Int, String>> {
        val blocks = mutableListOf<Pair<Int, String>>()
        var searchFrom = 0

        while (true) {
            val index = source.indexOf(opener, searchFrom)
            if (index < 0) return blocks
            searchFrom = index + opener.length

            val lineStart = source.lastIndexOf('\n', index).let { if (it < 0) 0 else it + 1 }
            val leading = source.substring(lineStart, index).trim()
            if (leading.startsWith("*") || leading.startsWith("//")) continue

            val open = source.indexOf('(', index)
            if (open < 0) continue
            var end = matching(open, source, '(', ')')
            // The trailing lambda is part of the call: that is where an IconButton's Icon lives.
            var afterLambda = end + 1
            while (afterLambda < source.length && source[afterLambda].isWhitespace()) afterLambda++
            if (afterLambda < source.length && source[afterLambda] == '{') {
                end = matching(afterLambda, source, '{', '}')
            }
            val line = source.substring(0, index).count { it == '\n' } + 1
            blocks += line to source.substring(open, minOf(end + 1, source.length))
        }
    }

    /**
     * [source] with its comments removed.
     *
     * WHY a source-grep rule needs this: the text it looks for can appear in a comment. `//
     * contentDescription = stringResource(R.string.x)` written inside an unlabelled `IconButton` block
     * satisfied the label rule while the button still had no name (the T13 verification's M3b mutation), so
     * the needle is matched against code only. Both `//` line comments and `/* … */` blocks are stripped;
     * string literals are not special-cased because no string in this app contains a comment marker.
     */
    private fun stripComments(source: String): String {
        val code = StringBuilder()
        var index = 0
        while (index < source.length) {
            val blockStart = source.indexOf("/*", index)
            if (blockStart < 0) {
                code.append(source, index, source.length)
                break
            }
            code.append(source, index, blockStart)
            val blockEnd = source.indexOf("*/", blockStart + 2)
            if (blockEnd < 0) break
            index = blockEnd + 2
            // A space keeps two tokens from fusing into one when the comment separated them.
            code.append(' ')
        }
        return code.lineSequence()
            .map { line ->
                val lineComment = line.indexOf("//")
                if (lineComment < 0) line else line.substring(0, lineComment)
            }
            .joinToString("\n")
    }

    /** Index of the bracket that closes the one at [openIndex]. */
    private fun matching(openIndex: Int, source: String, open: Char, close: Char): Int {
        var depth = 0
        var index = openIndex
        while (index < source.length) {
            when (source[index]) {
                open -> depth++
                close -> {
                    depth--
                    if (depth == 0) return index
                }
            }
            index++
        }
        return source.lastIndex
    }
}
