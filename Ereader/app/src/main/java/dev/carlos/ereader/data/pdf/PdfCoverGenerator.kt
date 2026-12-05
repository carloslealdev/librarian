package dev.carlos.ereader.data.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Renders the first page of a PDF as a cover thumbnail (S4), using the framework
 * PdfRenderer (decision D3: zero third-party dependencies).
 *
 * All methods return false instead of throwing when a PDF cannot be rendered:
 * broken files must produce a warning, never a crash (PRD R6).
 */
class PdfCoverGenerator(private val source: Source) {

    /** Where the PDF bytes come from: a SAF URI (scanner) or a plain File (tests/tools). */
    sealed interface Source {
        class UriSource(val openDescriptor: () -> ParcelFileDescriptor?) : Source
        class FileSource(val file: File) : Source
    }

    fun generate(output: File, targetWidthPx: Int = 320): Boolean {
        val descriptor = when (source) {
            is Source.FileSource -> ParcelFileDescriptor.open(
                source.file,
                ParcelFileDescriptor.MODE_READ_ONLY,
            )
            is Source.UriSource -> source.openDescriptor()
        } ?: return false

        return try {
            descriptor.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    if (renderer.pageCount == 0) return false
                    renderFirstPage(renderer, output, targetWidthPx)
                }
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun renderFirstPage(renderer: PdfRenderer, output: File, targetWidthPx: Int) {
        renderer.openPage(0).use { page ->
            val scale = targetWidthPx / page.width.toFloat()
            val targetHeightPx = (page.height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(targetWidthPx, targetHeightPx, Bitmap.Config.ARGB_8888)
            try {
                // PDF pages are transparent; without a white background the JPEG shows black.
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                output.outputStream().use { stream ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 85, stream)
                }
            } finally {
                bitmap.recycle()
            }
        }
    }
}
