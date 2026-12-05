package dev.carlos.ereader.data

import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat

/**
 * Mock library used until M2 wires SAF + Room. Also demonstrates the PRD R6 states:
 * a broken file is skipped with a visible, non-blocking warning instead of failing.
 */
object MockBooks {

    val warnings: List<String> = listOf(
        """Skipped 1 file: "damaged.epub" (unreadable EPUB structure)""",
    )

    val books: List<Book> = listOf(
        Book(
            id = "pragmatic-programmer",
            title = "The Pragmatic Programmer",
            author = "Andrew Hunt, David Thomas",
            language = "English",
            format = BookFormat.EPUB,
            fileSizeLabel = "1.2 MB",
            progressPercent = 42,
            lastOpenedEpochDay = 20_261_128L,
        ),
        Book(
            id = "clean-code",
            title = "Clean Code",
            author = "Robert C. Martin",
            language = "English",
            format = BookFormat.EPUB,
            fileSizeLabel = "2.1 MB",
            progressPercent = 100,
            lastOpenedEpochDay = 20_261_115L,
        ),
        Book(
            id = "el-aleph",
            title = "El Aleph",
            author = "Jorge Luis Borges",
            language = "Español",
            format = BookFormat.EPUB,
            fileSizeLabel = "0.8 MB",
            progressPercent = 15,
            lastOpenedEpochDay = 20_261_120L,
        ),
        Book(
            id = "ddia",
            title = "Designing Data-Intensive Applications",
            author = "Martin Kleppmann",
            language = "English",
            format = BookFormat.PDF,
            fileSizeLabel = "12.4 MB",
            progressPercent = 0,
        ),
        Book(
            id = "refactoring",
            title = "Refactoring: Improving the Design of Existing Code",
            author = "Martin Fowler",
            language = "English",
            format = BookFormat.PDF,
            fileSizeLabel = "8.7 MB",
            progressPercent = 63,
            lastOpenedEpochDay = 20_261_204L,
        ),
        // DRM-protected (OQ5): shown as unsupported with a clear message, never opened.
        Book(
            id = "drm-example",
            title = "A DRM-Protected Book",
            author = "Unknown Author",
            language = "English",
            format = BookFormat.EPUB,
            fileSizeLabel = "3.4 MB",
            supported = false,
        ),
    )

    fun findBook(id: String?): Book? = books.find { it.id == id }
}
