package dev.carlos.ereader.ui.reader.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Owns exactly one [PdfRenderer] and rasterizes pages at the width the screen asks for
 * (M3/T2, decision D3: the framework renderer, no third-party PDF dependency).
 *
 * **Threading (important):** `PdfRenderer` is not thread-safe — the native document handle and, even
 * more, a `PdfRenderer.Page` must never be touched from two threads at once. Compose happily renders
 * the current page and its neighbours concurrently, so this class is the single owner of the native
 * document and serializes *every* native call (open, render, close) on one monitor. The blocking
 * work itself runs on [Dispatchers.IO], never on the main thread: rasterizing a full-screen page
 * takes tens of milliseconds, which would be a visible dropped frame.
 *
 * **Failure policy:** every method returns null instead of throwing when the file cannot be opened
 * or a page cannot be rasterized. A broken PDF, a revoked SAF grant or an encrypted file must show
 * the reader's error state, never crash it (PRD R6).
 *
 * The file is opened lazily on the first access and kept open until [close], because reopening the
 * descriptor per page would pay the (slow) PDF parse on every swipe.
 */
class PdfPageRenderer(
    private val openDescriptor: () -> ParcelFileDescriptor?,
) {

    /** Guards [renderer], [descriptor], [failed] and [closed]; also serializes native calls. */
    private val lock = Any()

    private var renderer: PdfRenderer? = null
    private var descriptor: ParcelFileDescriptor? = null

    /** True once opening the document failed, so a broken file is not retried on every page. */
    private var failed = false

    /** True after [close]; a closed renderer must not silently reopen the file. */
    private var closed = false

    /**
     * Page count of the document, or null when it cannot be opened. The reader uses null to switch
     * from its loading state to its error state.
     */
    suspend fun pageCount(): Int? = withContext(Dispatchers.IO) {
        synchronized(lock) { ensureRenderer()?.pageCount }
    }

    /**
     * Rasterizes [pageIndex] into a white bitmap [targetWidthPx] wide, keeping the page aspect
     * ratio. Returns null when the document/page cannot be rendered.
     */
    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            synchronized(lock) { renderLocked(pageIndex, targetWidthPx) }
        }

    /**
     * Releases the native document. Safe to call twice, and safe while a render is in flight: the
     * monitor makes the close wait for that one render instead of pulling the page out from under it.
     */
    fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            runCatching { renderer?.close() }
            renderer = null
            // PdfRenderer.close() already closes the descriptor it was given; this only covers the
            // case where constructing the renderer failed and the descriptor is still ours.
            runCatching { descriptor?.close() }
            descriptor = null
        }
    }

    private fun renderLocked(pageIndex: Int, targetWidthPx: Int): Bitmap? {
        val open = ensureRenderer() ?: return null
        return try {
            // `use` matters: PdfRenderer only allows one page open at a time, and forgetting to
            // close it makes every later openPage() call throw.
            open.openPage(PdfPageRange.clamp(pageIndex, open.pageCount)).use { page ->
                renderBitmap(page, targetWidthPx)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun renderBitmap(page: PdfRenderer.Page, targetWidthPx: Int): Bitmap {
        val width = targetWidthPx.coerceAtLeast(1)
        // Keep the page aspect ratio; the coerceAtLeast guards a degenerate 0-width page instead of
        // dividing by zero and asking for an impossible bitmap.
        val aspectRatio = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
        val height = (width * aspectRatio).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return try {
            // PDF pages are transparent, so without a white background the bitmap renders black.
            // Same reasoning as PdfCoverGenerator, and white is what paper looks like.
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        } catch (e: Exception) {
            // Nothing will draw this bitmap, so free it immediately instead of waiting for the GC.
            bitmap.recycle()
            throw e
        }
    }

    private fun ensureRenderer(): PdfRenderer? {
        renderer?.let { return it }
        if (failed || closed) return null
        return try {
            val fd = openDescriptor()
            if (fd == null) {
                failed = true
                null
            } else {
                descriptor = fd
                PdfRenderer(fd).also { renderer = it }
            }
        } catch (e: Exception) {
            // Broken file, encrypted document, revoked folder grant: report it, never crash (R6).
            failed = true
            null
        }
    }
}
