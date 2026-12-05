package dev.carlos.ereader.data

import dev.carlos.ereader.data.local.BookDao
import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Single entry point the UI uses to read and write library data (M2: metadata only).
 *
 * Why a repository instead of the DAO directly: the screens must not know where the
 * data comes from (Room today, mock yesterday, maybe files later). It also keeps the
 * entity-to-UI-model mapping in one place.
 */
class BookRepository(private val bookDao: BookDao) {

    /** Library as the UI sees it, updated automatically on every DB change. */
    val books: Flow<List<Book>> = bookDao.observeAll().map { entities ->
        entities.map { it.toUiModel() }
    }

    /** Publishes a completed scan result (M2: called from the scanner in T4). */
    suspend fun replaceAll(entities: List<BookEntity>) {
        bookDao.replaceAll(entities)
    }
}

internal fun BookEntity.toUiModel(): Book = Book(
    id = id,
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
