package dev.carlos.ereader.data.scan

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import dev.carlos.ereader.data.epub.EpubMetadata
import dev.carlos.ereader.data.epub.EpubMetadataExtractor
import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.data.pdf.PdfCoverGenerator
import dev.carlos.ereader.data.pdf.PdfMetadata
import dev.carlos.ereader.model.BookFormat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/**
 * What one scan produced: the books to persist plus one warning per skipped item (PRD R6).
 *
 * Warnings travel with the result instead of being printed or thrown because they are UI
 * state, not errors: a folder with three broken files still yields a usable library.
 */
data class ScanResult(
    val books: List<BookEntity>,
    val warnings: List<String>,
)

/**
 * Recursive scanner over the single user-granted folder (S1, S2, S7).
 *
 * Security model (S1): the app never asks for broad storage permissions. It asks the system
 * picker for one folder tree URI, keeps that grant persistable, and then reads *inside* it
 * through ContentResolver. DocumentFile is the thin wrapper that turns tree URIs into a
 * file-like API, so the scan code is provider-agnostic (local storage, SD card, Drive).
 *
 * Everything here runs on [ioDispatcher]: listing a tree means dozens of binder calls to the
 * DocumentsProvider, and doing that on the main thread would drop frames during the scan.
 *
 * Broken files never abort the scan (PRD R6): fail one file, add one warning, continue.
 */
class LibraryScanner(
    context: Context,
    private val coverDir: File = File(context.filesDir, COVERS_DIR_NAME),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val appContext: Context = context.applicationContext

    /**
     * Walks [treeUri] and returns everything the library needs.
     *
     * Covers are cached under [coverDir] in `filesDir`, not `cacheDir`: the system may delete
     * cache files under storage pressure, and a library that loses its covers on low storage is
     * a visible bug (PRD R26). Only the EPUB parse copy goes to `cacheDir`, and it is deleted
     * before the function returns.
     */
    suspend fun scan(treeUri: Uri): ScanResult = withContext(ioDispatcher) {
        coverDir.mkdirs()

        val books = mutableListOf<BookEntity>()
        val warnings = mutableListOf<String>()
        // One timestamp for the whole scan: "added" means "first seen", and a single value keeps
        // the ordering of a freshly imported folder deterministic.
        val addedAtEpochDay = LocalDate.now().toEpochDay()

        val root: DocumentFile? = try {
            DocumentFile.fromTreeUri(appContext, treeUri)
        } catch (e: Exception) {
            // A malformed or already-revoked tree URI throws here instead of returning null.
            null
        }
        if (root == null) {
            return@withContext ScanResult(emptyList(), listOf(ScanWarnings.unreadableFolder(folderLabel(treeUri))))
        }

        // Breadth-first with an explicit queue (no recursion): a deep folder tree would otherwise
        // risk a stack overflow, and the queue makes progress inspectable while debugging.
        val pending = ArrayDeque<DocumentFile>()
        pending.addLast(root)
        while (pending.isNotEmpty()) {
            val dir = pending.removeFirst()
            val children = listChildren(dir, warnings) ?: continue
            children.forEach { child ->
                val isDirectory = try {
                    child.isDirectory
                } catch (e: Exception) {
                    // The document vanished between listing and inspecting it.
                    warnings += ScanWarnings.unreadableFolder(folderLabel(child))
                    return@forEach
                }
                if (isDirectory) {
                    if (LibraryFileRules.shouldVisitDirectory(child.name)) pending.addLast(child)
                } else {
                    scanFile(child, addedAtEpochDay, books, warnings)
                }
            }
        }

        ScanResult(books, warnings)
    }

    /**
     * One file: classify by name, then extract metadata for its format.
     *
     * A null entity from the extractors means "unreadable" and produces exactly one warning,
     * so a broken file costs one banner and never breaks the rest of the scan.
     */
    private fun scanFile(
        file: DocumentFile,
        addedAtEpochDay: Long,
        books: MutableList<BookEntity>,
        warnings: MutableList<String>,
    ) {
        // A nameless document cannot be classified (and probably cannot be opened either).
        val displayName = file.name ?: return
        val format = LibraryFileRules.formatOf(displayName) ?: return
        if (LibraryFileRules.isHidden(displayName)) return

        val uri = file.uri
        val id = LibraryFileRules.stableId(uri.toString())
        val sizeBytes = try {
            file.length()
        } catch (e: Exception) {
            0L // Providers are allowed to report no size; 0 means "unknown", never "empty".
        }

        val entity = when (format) {
            BookFormat.EPUB -> epubEntity(id, uri, displayName, sizeBytes, addedAtEpochDay)
            BookFormat.PDF -> pdfEntity(id, uri, displayName, sizeBytes, addedAtEpochDay)
        }
        if (entity == null) {
            warnings += ScanWarnings.brokenFile(displayName, format)
        } else {
            books += entity
        }
    }

    /**
     * EPUB: real metadata from the package document (S3), plus the embedded cover if any.
     *
     * Empty strings for missing author/language mean "unknown": the UI hides blank lines, and an
     * empty value is honest, while a placeholder like "Unknown Author" would look like data.
     */
    private fun epubEntity(
        id: String,
        uri: Uri,
        displayName: String,
        sizeBytes: Long,
        addedAtEpochDay: Long,
    ): BookEntity? {
        val metadata = extractEpubMetadata(uri) ?: return null
        return BookEntity(
            id = id,
            uri = uri.toString(),
            // Some EPUBs ship without <dc:title>; the file name is a better title than nothing.
            // PdfMetadata.titleFromFileName is reused because it is format-agnostic string work.
            title = metadata.title ?: PdfMetadata.titleFromFileName(displayName),
            author = metadata.author ?: "",
            language = metadata.language ?: "",
            format = BookFormat.EPUB.name,
            fileSizeBytes = sizeBytes,
            coverPath = metadata.coverImageBytes?.let { writeCover(id, it) },
            addedAtEpochDay = addedAtEpochDay,
        )
    }

    /**
     * PDF: filename title (decision D3: PdfRenderer exposes no metadata) and a first-page cover.
     *
     * The cover render doubles as the integrity check: if PdfRenderer cannot open page 1, no PDF
     * reader will be able to open the file either, so the book is skipped with a warning (S7).
     */
    private fun pdfEntity(
        id: String,
        uri: Uri,
        displayName: String,
        sizeBytes: Long,
        addedAtEpochDay: Long,
    ): BookEntity? {
        val coverPath = renderPdfCover(id, uri) ?: return null
        return BookEntity(
            id = id,
            uri = uri.toString(),
            title = PdfMetadata.titleFromFileName(displayName),
            author = "",
            language = "",
            format = BookFormat.PDF.name,
            fileSizeBytes = sizeBytes,
            coverPath = coverPath,
            addedAtEpochDay = addedAtEpochDay,
        )
    }

    /**
     * Copies the document to a temp file and parses it.
     *
     * Why a copy: EpubMetadataExtractor needs a real file because a ZIP must be randomly
     * accessible (java.util.zip.ZipFile), and SAF only offers streams. The copy lives in
     * `cacheDir` and is deleted in `finally`, so a failed parse cannot leak disk space.
     */
    private fun extractEpubMetadata(uri: Uri): EpubMetadata? = try {
        val temp = File.createTempFile(TEMP_FILE_PREFIX, TEMP_FILE_SUFFIX, appContext.cacheDir)
        try {
            val opened = appContext.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
                true
            } ?: false
            if (opened) EpubMetadataExtractor.extract(temp) else null
        } finally {
            temp.delete()
        }
    } catch (e: Exception) {
        // InvalidEpubException, IOException, SecurityException: all mean "skip this file".
        null
    }

    /** Renders page 1 to `<id>.jpg`; null when the PDF cannot be rendered (broken file). */
    private fun renderPdfCover(id: String, uri: Uri): String? {
        val output = coverFile(id)
        val generator = PdfCoverGenerator(
            // UriSource is lazy on purpose: PdfCoverGenerator asks for the descriptor itself and
            // turns a failure into `false` instead of an exception.
            PdfCoverGenerator.Source.UriSource {
                try {
                    appContext.contentResolver.openFileDescriptor(uri, "r")
                } catch (e: Exception) {
                    null
                }
            },
        )
        return if (generator.generate(output, COVER_WIDTH_PX)) {
            output.absolutePath
        } else {
            output.delete() // A half-written JPEG must never be served as a cover.
            null
        }
    }

    /**
     * Persists the EPUB cover bytes as `<id>.jpg`.
     *
     * The bytes are stored exactly as they are inside the EPUB, which may be PNG/GIF/WebP; the
     * ".jpg" suffix is only the naming convention of the cache. Decoders sniff the real format
     * from the bytes, so re-encoding here would lose quality for no benefit.
     */
    private fun writeCover(id: String, bytes: ByteArray): String? = try {
        val output = coverFile(id)
        output.writeBytes(bytes)
        output.absolutePath
    } catch (e: Exception) {
        null // No cover is a cosmetic loss; the book itself is still valid.
    }

    private fun coverFile(id: String): File = File(coverDir, "$id$COVER_EXTENSION")

    /** Lists a folder, converting a provider failure (revoked grant, deleted folder) to a warning. */
    private fun listChildren(dir: DocumentFile, warnings: MutableList<String>): Array<DocumentFile>? = try {
        dir.listFiles()
    } catch (e: Exception) {
        warnings += ScanWarnings.unreadableFolder(folderLabel(dir))
        null
    }

    private fun folderLabel(dir: DocumentFile): String = try {
        dir.name ?: folderLabel(dir.uri)
    } catch (e: Exception) {
        folderLabel(dir.uri)
    }

    /** Human-readable folder name for warnings: the last path segment of the tree URI. */
    private fun folderLabel(uri: Uri): String = uri.lastPathSegment ?: uri.toString()

    /**
     * Deletes cached cover files whose book is no longer in the library (M6/T15, S14 "prune orphan cover
     * JPEGs").
     *
     * Runs after a replace ([dev.carlos.ereader.data.BookRepository.replaceAll]) and after a single book is
     * deleted: a book that leaves the library leaves its `<id>.jpg` behind, and the cache folder would otherwise
     * grow by one thumbnail per book the user ever had. The keep set comes from the surviving rows, never from
     * the scan result alone, so a cover of a book that survived is never a candidate.
     *
     * WHY it is `suspend` and not a plain function (M6/T16, FIX 3): the walk lists every entry of the cover folder
     * (1,204 of them at R26's library size) and unlinks the orphans — I/O, and it used to run on whichever thread
     * called it, including the main thread for a delete triggered from a tap. [pruneCoversOn] moves it onto
     * [ioDispatcher], which is what [scan] already uses for its own binder-bound file work.
     *
     * WHY it is a thin delegation to [pruneCoversOn] and [pruneCoverFiles]: `LibraryScanner` needs a `Context` (that
     * is where `coverDir` comes from) and JVM tests have none, so the file rule and the dispatcher hop live in
     * functions they can call.
     *
     * @return how many files were deleted. Best effort: a file that cannot be deleted is simply left for the
     * next pass (the same "cache is cosmetic" rule the scan follows when it fails to write a cover).
     */
    suspend fun pruneCovers(keepBookIds: Set<String>): Int = pruneCoversOn(ioDispatcher, coverDir, keepBookIds)

    companion object {
        /** Cover cache folder inside `filesDir` (see the KDoc on [scan] for why not cacheDir). */
        const val COVERS_DIR_NAME: String = "covers"

        /** The cover naming convention: one `<book id>.jpg` per book ([coverFile]). */
        const val COVER_EXTENSION: String = ".jpg"

        /** Thumbnail width: cards are ~160dp wide, so 320px stays sharp on a 2x screen. */
        private const val COVER_WIDTH_PX = 320

        private const val TEMP_FILE_PREFIX = "scan-"
        private const val TEMP_FILE_SUFFIX = ".epub"
    }
}

/**
 * Runs the orphan-cover walk on [dispatcher] (M6/T16, FIX 3).
 *
 * WHY this is its own function: the rule is "the directory walk never runs on the caller's thread", and the caller
 * in production is [LibraryScanner], which a JVM test cannot build (it needs a `Context`). Splitting the dispatcher
 * hop out makes that rule observable — `CoverPruneDispatcherTest` runs it on a named dispatcher and asserts which
 * thread listed the folder. [pruneCoverFiles] stays the pure rule about *what* may be deleted.
 *
 * @return how many files [pruneCoverFiles] deleted.
 */
internal suspend fun pruneCoversOn(
    dispatcher: CoroutineDispatcher,
    dir: File,
    keepBookIds: Set<String>,
): Int = withContext(dispatcher) { pruneCoverFiles(dir, keepBookIds) }

/**
 * Deletes orphan cover files in [dir]: `<book id>.jpg` entries whose id is not in [keepBookIds]
 * (M6/T15, S14).
 *
 * The rule in one sentence: **only a `*.jpg` regular file whose name without the extension is not in the keep
 * set is deleted**, and everything else in the folder is left alone.
 *
 * WHY so narrow — the two ways an "orphan cleanup" eats user data:
 *  - deleting the *directory* (`deleteRecursively`) would take the covers of live books with it, which is why
 *    this walks entries and deletes one file at a time, and why a non-`.jpg` entry (a future index, a temp file,
 *    a directory named `x.jpg`) is skipped;
 *  - deleting by "not mentioned in this scan" instead of "not a book in the library" would delete the cover of
 *    every book a single failed scan missed, so the keep set is [keepBookIds] — the surviving rows.
 *
 * The `*.jpg` match is case-sensitive on purpose: the cache writes exactly [LibraryScanner.COVER_EXTENSION] (the
 * bytes inside may be any image format, but the name is the app's own convention), so anything else is not ours
 * to delete.
 *
 * @return how many files were deleted. Best effort, like the rest of the cover cache: a file that cannot be
 * deleted stays until the next pass instead of failing the caller.
 */
internal fun pruneCoverFiles(dir: File, keepBookIds: Set<String>): Int {
    val entries = dir.listFiles() ?: return 0
    var deleted = 0
    entries.forEach { file ->
        // A directory named `cover.jpg` is not a cover: it is somebody else's entry.
        if (!file.isFile) return@forEach
        if (!file.name.endsWith(LibraryScanner.COVER_EXTENSION)) return@forEach
        if (file.nameWithoutExtension in keepBookIds) return@forEach
        if (file.delete()) deleted++
    }
    return deleted
}
