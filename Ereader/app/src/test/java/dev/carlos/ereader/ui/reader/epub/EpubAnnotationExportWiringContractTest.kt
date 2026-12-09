package dev.carlos.ereader.ui.reader.epub

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wiring contract for S10's "share-intent text export" (M6/T10c). The export FORMAT is pinned by
 * [EpubAnnotationExportTest]; these tripwires pin the Android half that a JVM test cannot execute —
 * that the sheet offers exactly the gated share action, that the payload is built by the pure formatter
 * at click time, and that it really goes out as a plain-text ACTION_SEND inside the platform chooser.
 */
class EpubAnnotationExportWiringContractTest {

    private val sheetPath = "src/main/java/dev/carlos/ereader/ui/reader/epub/EpubAnnotationsSheet.kt"
    private val screenPath = "src/main/java/dev/carlos/ereader/ui/reader/epub/EpubReaderScreen.kt"
    private val sharePath = "src/main/java/dev/carlos/ereader/ui/reader/epub/EpubAnnotationShare.kt"

    private fun squashed(text: String): String = text.replace(Regex("\\s+"), "")

    @Test
    fun `the sheet offers one share action gated on a non empty list`() {
        val sheet = squashed(File(sheetPath).readText())
        assertTrue(
            "the share button must be disabled when there is nothing to export",
            sheet.contains("IconButton(onClick=onShareAnnotations,enabled=annotations.isNotEmpty()"),
        )
        assertTrue(
            "the share button must be labelled for TalkBack (S12 lead)",
            sheet.contains("contentDescription=stringResource(R.string.epub_reader_annotations_share)"),
        )
    }

    @Test
    fun `the export payload is built by the pure formatter at click time`() {
        val screen = squashed(File(screenPath).readText())
        assertTrue(
            "the screen must format through EpubAnnotationExport",
            screen.contains("EpubAnnotationExport.shareText("),
        )
        assertTrue(
            "the screen must hand the result to the share helper",
            screen.contains("shareAnnotationExport("),
        )
    }

    @Test
    fun `the payload goes out as a plain text action send chooser`() {
        val share = squashed(File(sharePath).readText())
        assertTrue(share.contains("Intent(Intent.ACTION_SEND)"))
        assertTrue(share.contains("type=\"text/plain\""))
        assertTrue(share.contains("putExtra(Intent.EXTRA_TEXT,text)"))
        assertTrue(share.contains("Intent.createChooser(send,title)"))
    }
}
