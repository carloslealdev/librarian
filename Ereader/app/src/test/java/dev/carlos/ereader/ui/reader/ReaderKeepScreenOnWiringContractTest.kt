package dev.carlos.ereader.ui.reader

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the "keep screen on" wiring (M6/T5, S5/R17 "option keep screen on").
 *
 * The model rule (one global boolean, default off, read back from storage) is pinned by
 * `ReaderSettingsTest`. What a JVM test cannot observe — and what this file therefore reads out of the
 * source text, the same way `EpubChromeWiringContractTest` and `PdfTableOfContentsWiringContractTest`
 * do — is *where* that boolean reaches the window:
 *
 *  - both readers must install the same effect. A toggle that only reaches the EPUB reader is a setting
 *    that silently stops working when the user opens a PDF;
 *  - there must be exactly ONE stored key. A second DataStore key would let the two readers disagree
 *    about the same preference, and the "one global preference, two entry points" design would be lost
 *    without any test noticing;
 *  - the flag must be cleared both when the toggle goes off and when the reader leaves (the window
 *    outlives the reader: a flag left behind keeps the library — and every later screen — awake);
 *  - no other window flag may be touched from the effect. `FLAG_KEEP_SCREEN_ON` is one bit of a
 *    process-wide surface; a stray `addFlags` there would change every screen of the app.
 */
class ReaderKeepScreenOnWiringContractTest {

    private val sourceRoot = File("src/main")

    private val keepScreenOnFile = File("src/main/java/dev/carlos/ereader/ui/reader/ReaderKeepScreenOn.kt")
    private val preferencesFile = File("src/main/java/dev/carlos/ereader/data/ReaderPreferences.kt")
    private val pdfScreenFile = File("src/main/java/dev/carlos/ereader/ui/reader/PdfReaderScreen.kt")
    private val epubScreenFile =
        File("src/main/java/dev/carlos/ereader/ui/reader/epub/EpubReaderScreen.kt")
    private val epubSheetFile =
        File("src/main/java/dev/carlos/ereader/ui/reader/epub/EpubReadingSettingsSheet.kt")
    private val pdfSheetFile =
        File("src/main/java/dev/carlos/ereader/ui/reader/pdf/PdfReadingSettingsSheet.kt")

    /** Every Kotlin source of the module, so "nothing else does this" can actually be asserted. */
    private val allKotlin: List<File> by lazy {
        assertTrue("source root not found at ${sourceRoot.absolutePath}", sourceRoot.isDirectory)
        sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    private fun text(file: File): String {
        assertTrue("wiring file not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private val keepScreenOnText: String by lazy { text(keepScreenOnFile) }
    private val preferencesText: String by lazy { text(preferencesFile) }
    private val pdfScreenText: String by lazy { text(pdfScreenFile) }
    private val epubScreenText: String by lazy { text(epubScreenFile) }

    @Test
    fun `there is exactly one stored key for the whole app`() {
        // One key, one preference: both readers read it, both entry points write it. A second key
        // ("pdf_keep_screen_on", a per-reader copy) would split the setting in two and nothing else
        // would fail.
        val occurrences = allKotlin.filter { file ->
            file.readText().contains("\"keep_screen_on\"")
        }
        assertEquals(
            "exactly one source file may declare the keep_screen_on key, found: " +
                occurrences.joinToString { it.path },
            1,
            occurrences.size,
        )
        assertEquals(
            "the key is DataStore's, declared in ReaderPreferences",
            preferencesFile.absolutePath,
            occurrences.single().absolutePath,
        )

        // The store must map it into the settings snapshot the readers collect...
        assertTrue(
            "ReaderPreferences must map the key with KEEP_SCREEN_ON_KEY",
            preferencesText.contains("val KEEP_SCREEN_ON_KEY = booleanPreferencesKey(\"keep_screen_on\")"),
        )
        assertTrue(
            "the settings Flow must read the keep-screen-on flag",
            preferencesText.contains("isKeepScreenOn = preferences[KEEP_SCREEN_ON_KEY]"),
        )
        // ...and write it through one setter, mirroring setScroll.
        assertTrue(
            "ReaderPreferences must expose setKeepScreenOn",
            preferencesText.contains("suspend fun setKeepScreenOn(") &&
                preferencesText.contains("preferences[KEEP_SCREEN_ON_KEY] = "),
        )
    }

    @Test
    fun `both readers apply the window flag from the stored preference`() {
        listOf("PDF" to pdfScreenText, "EPUB" to epubScreenText).forEach { (reader, screenText) ->
            assertTrue(
                "$reader must install the shared effect",
                screenText.contains("ReaderKeepScreenOnEffect("),
            )
            assertTrue(
                "$reader must feed the effect from the collected preference, not a local flag",
                screenText.contains("isKeepScreenOn"),
            )
        }
    }

    @Test
    fun `the flag is cleared when the toggle is off and when the reader leaves`() {
        assertTrue(
            "turning the toggle off must clear the flag immediately",
            keepScreenOnText.contains("window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)"),
        )
        // The window outlives the reader, so the flag has to be dropped on dispose: the same rule the
        // brightness and immersive effects follow. Read the dispose block itself instead of trusting an
        // "onDispose" somewhere above a clearFlags somewhere below.
        assertTrue(
            "the effect must key its restore on the window, like the brightness effect",
            keepScreenOnText.contains("DisposableEffect(window)"),
        )
        val dispose = blockAfter("onDispose", keepScreenOnText)
        assertTrue(
            "the dispose block must clear FLAG_KEEP_SCREEN_ON, found: $dispose",
            dispose.contains("clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)"),
        )
    }

    @Test
    fun `no other window flag is touched anywhere in the app`() {
        // WindowManager.LayoutParams.FLAG_* is the window-flag namespace this effect borrows; the only
        // member of it that may appear in the module is the one this feature owns. (Intent flags in
        // FolderPreferences — FLAG_GRANT_*_URI_PERMISSION — are a different namespace and are untouched
        // by this assertion.)
        val windowFlags = Regex("WindowManager\\.LayoutParams\\.(FLAG_[A-Z_]+)")
        val offenders = allKotlin.mapNotNull { file ->
            windowFlags.findAll(file.readText())
                .map { it.groupValues[1] }
                .filter { it != "FLAG_KEEP_SCREEN_ON" }
                .takeIf { it.any() }
                ?.let { flags -> "${file.path}: ${flags.toSet()}" }
        }
        assertTrue("only FLAG_KEEP_SCREEN_ON may be used, found: $offenders", offenders.isEmpty())

        // And the effect itself may not grow a second flag of any kind.
        assertFalse(
            "ReaderKeepScreenOn.kt must not touch another flag constant",
            Regex("FLAG_(?!KEEP_SCREEN_ON)[A-Z_]+").containsMatchIn(keepScreenOnText),
        )
    }

    @Test
    fun `one shared preferences resolver serves every reader surface`() {
        // Two private copies existed before this task; a third would make "the same store" a hope. One
        // internal helper, resolved from the same AppContainer entry.
        val declarations = allKotlin.filter { file ->
            Regex("fun rememberReaderPreferences\\s*\\(").containsMatchIn(file.readText())
        }
        assertEquals(
            "exactly one rememberReaderPreferences may be declared, found: " +
                declarations.joinToString { it.path },
            1,
            declarations.size,
        )
        assertEquals(
            "the one resolver belongs to the shared reader package",
            File("src/main/java/dev/carlos/ereader/ui/reader/ReaderPreferencesGraph.kt").absolutePath,
            declarations.single().absolutePath,
        )
        assertTrue(
            "the shared resolver must stay behavior-identical: the same AppContainer lookup",
            text(declarations.single())
                .contains("(context.applicationContext as EreaderApplication).appContainer.readerPreferences"),
        )
    }

    @Test
    fun `both settings sheets expose the same switch row`() {
        listOf("EPUB" to epubSheetFile, "PDF" to pdfSheetFile).forEach { (reader, sheetFile) ->
            assertTrue(
                "the $reader settings sheet must render the shared keep-screen-on row",
                text(sheetFile).contains("ReaderKeepScreenOnRow("),
            )
        }
        // One row definition, so the two sheets cannot describe the same toggle differently.
        assertTrue(
            "the shared row must be a Switch bound to the stored value",
            Regex("Switch\\(\\s*checked\\s*=\\s*checked").containsMatchIn(keepScreenOnText) &&
                Regex("onCheckedChange\\s*=\\s*onCheckedChange").containsMatchIn(keepScreenOnText),
        )
    }

    /**
     * The brace-balanced block that follows the first occurrence of [marker] in [source].
     *
     * WHY brace balancing instead of a regex: an `onDispose` block carries prose comments, and a character
     * budget around it either fails on a longer comment or passes on a block that never clears anything.
     */
    private fun blockAfter(marker: String, source: String): String {
        val markerAt = source.indexOf(marker)
        assertTrue("`$marker` not found in the effect source", markerAt >= 0)
        val open = source.indexOf('{', markerAt)
        assertTrue("`$marker` has no block", open >= 0)
        var depth = 0
        for (index in open until source.length) {
            when (source[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(open, index + 1)
                }
            }
        }
        throw AssertionError("the block after `$marker` is not closed")
    }
}
