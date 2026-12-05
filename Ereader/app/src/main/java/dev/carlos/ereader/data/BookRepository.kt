package dev.carlos.ereader.data

import android.net.Uri
import dev.carlos.ereader.data.local.BookDao
import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.data.scan.LibraryScanner
import dev.carlos.ereader.data.scan.ScanResult
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

/**
 * Single entry point the UI uses to read and write library data (M2: metadata only).
 *
 * Why a repository instead of the DAO directly: the screens must not know where the
 * data comes from (Room today, mock yesterday, maybe files later). It also keeps the
 * entity-to-UI-model mapping in one place, and now it owns the scan pipeline
 * (scan -> persist -> publish warnings) so the UI never talks to the scanner itself.
 */
class BookRepository(
    private val bookDao: BookDao,
    private val scanner: LibraryScanner,
) {

    /** Library as the UI sees it, updated automatically on every DB change. */
    val books: Flow<List<Book>> = bookDao.observeAll().map { entities ->
        entities.map { it.toUiModel() }
    }

    private val _scanWarnings = MutableStateFlow<List<String>>(emptyList())

    /**
     * Warnings of the most recent scan (PRD R6), one per skipped file.
     *
     * State, not an event: a rotation (or leaving and re-entering the library screen) must not
     * lose the reason why a book is missing, and re-showing the same banner is harmless.
     */
    val scanWarnings: StateFlow<List<String>> = _scanWarnings.asStateFlow()

    /**
     * Scans the granted folder and replaces the library with what the folder contains (S2, S6).
     *
     * The DB write is [BookDao.replaceAll] so files deleted outside the app disappear from the
     * library on the same pass that finds new ones. Warnings are published even when the result
     * is empty: an unreadable folder must still tell the user what happened.
     *
     * Reading state (progress, last opened, resume page) is preserved by the merge inside
     * [BookDao.replaceAll]: a rescan refreshes metadata, it never resets what the user has read (S4).
     */
    suspend fun rescan(treeUri: Uri): ScanResult {
        val result = scanner.scan(treeUri)
        replaceAll(result.books)
        _scanWarnings.value = result.warnings
        return result
    }

    /** Publishes a completed scan result to the database (atomic replace, reading state preserved). */
    suspend fun replaceAll(entities: List<BookEntity>) {
        bookDao.replaceAll(entities)
    }
}

internal fun BookEntity.toUiModel(): Book = Book(
    id = id,
    // The readers open the file through this URI, so it must survive the entity -> model mapping.
    uri = uri,
    title = title,
    author = author,
    language = language,
    format = BookFormat.valueOf(format),
    fileSizeLabel = formatFileSize(fileSizeBytes),
    progressPercent = progressPercent,
    lastOpenedEpochDay = lastOpenedEpochDay,
    supported = supported,
    coverPath = coverPath,
)

/** Human-readable file size ("1.2 MB"), matching what the M1 mock showed. */
internal fun formatFileSize(bytes: Long): String = when {
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1_024L -> "%.0f KB".format(bytes / 1_024.0)
    else -> "$bytes B"
}
