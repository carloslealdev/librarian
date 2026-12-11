package dev.carlos.ereader

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.carlos.ereader.data.AppContainer
import dev.carlos.ereader.data.BookRepository
import dev.carlos.ereader.data.ThemeMode
import dev.carlos.ereader.data.backup.ReadingBackup
import dev.carlos.ereader.data.local.BookEntity
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.ui.library.LibraryLayout
import dev.carlos.ereader.ui.library.LibraryScreen
import dev.carlos.ereader.ui.library.LibraryUiState
import dev.carlos.ereader.ui.theme.EreaderTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * The real process graph, and the fixtures, that the device smoke tests drive (M6/T18, S17's run clause).
 *
 * WHAT these helpers are and are not: they never fake the app. Every test that uses them runs inside the app
 * process, so `EreaderApplication.appContainer` already exists with the production Room database on the
 * emulator's storage, the production DataStore files and the production `BookRepository` (one write queue).
 * The helpers only (a) reach that graph from the instrumentation thread, (b) put rows in it through the
 * repository's own public writes, and (c) put it back to empty between tests.
 *
 * WHY the reset goes through the app instead of a hand-written Room/DAO accessor: the tests must leave the
 * emulator's database in a state the NEXT run can start from, and a second `Room.databaseBuilder` on the same
 * file would be a second connection whose writes the app's own `InvalidationTracker` cannot observe — the
 * library would then keep rendering rows that were already deleted. So the reset uses the app's own two
 * whole-table writes, exactly as the product does:
 *  - `ReadingBackupService.restore` on an EMPTY backup runs the S11 replace-all (`RESET_ALL_BOOK_READING`,
 *    `DELETE FROM bookmarks`, `DELETE FROM annotations`) — the real statement list, in one transaction;
 *  - `BookRepository.replaceAll(emptyList())` removes every `books` row and cascades the child tables for the
 *    ids that vanished.
 * Together they empty all three tables without a second writer anywhere near the database file.
 *
 * The seeded books deliberately carry a URI under a `.invalid` authority: no document provider can ever back
 * it, so the delete flow's `SafeDocumentDeleter` cannot delete anything on the device, which is precisely the
 * `FileNotDeleted` half of the S14 contract the delete test has to prove.
 */
internal fun testContext(): Context = InstrumentationRegistry.getInstrumentation().targetContext

/** The one object graph the app process built in `EreaderApplication.onCreate`. */
internal fun appGraph(): AppContainer = (testContext().applicationContext as EreaderApplication).appContainer

internal val bookRepository: BookRepository get() = appGraph().bookRepository

/**
 * Empties `books`, `bookmarks` and `annotations` and waits until the library flow agrees it is empty.
 *
 * The wait is not decoration: every test seeds immediately after this, and a seed that ran while the reset's
 * transaction was still in flight would be deleted by it.
 */
internal fun resetLibraryState() {
    runBlocking {
        appGraph().readingBackupService.restore(ReadingBackup(exportedAtEpochDay = 0L, books = emptyList()))
        bookRepository.replaceAll(emptyList())
        withTimeout(20_000) { bookRepository.books.first { it.isEmpty() } }
    }
}

/** Puts the app theme back to what a fresh install reads, so the run that follows starts from the default. */
internal fun resetAppTheme() {
    runBlocking {
        appGraph().appThemePreferences.setThemeMode(ThemeMode.DEFAULT)
    }
}

/**
 * One book row, as the scanner would have written it (the only fields a test needs are the ones it asserts).
 *
 * [lastOpenedEpochDay] and [progressPercent] are parameters because they decide the S9 status the card shows
 * and the order the RECENT sort produces — the two things the library smoke test reads off the screen. A
 * `progressPercent` of 100 (or 0 with no session) keeps a book out of `continueReading` (S9: only READING
 * books are offered there), so a title cannot appear twice on the screen and every text assertion stays
 * unambiguous.
 */
internal fun seededBook(
    id: String,
    title: String,
    progressPercent: Int = 0,
    lastOpenedEpochDay: Long? = null,
) = BookEntity(
    id = id,
    uri = "content://dev.carlos.ereader.instrumented.test.invalid/books/$id.epub",
    title = title,
    author = "Instrumented Test",
    language = "en",
    format = "EPUB",
    fileSizeBytes = 1_048_576,
    coverPath = null,
    progressPercent = progressPercent,
    lastOpenedEpochDay = lastOpenedEpochDay,
    addedAtEpochDay = 1L,
)

/**
 * The library's reading data as the database currently holds it.
 *
 * Read through the repository's public flow (a fresh query per call, not a cached composition value), so an
 * assertion after an action observes what the database says rather than what the screen happened to keep.
 */
internal fun storedBooks(): List<Book> = runBlocking {
    withTimeout(10_000) { bookRepository.books.first() }
}

internal fun storedTitles(): List<String> = storedBooks().map { it.title }

internal suspend fun seedBookmark(bookId: String) {
    bookRepository.saveBookmark(
        bookId = bookId,
        locator = """{"href":"chapter-1.xhtml","type":"application/xhtml+xml","locations":{"position":3}}""",
        label = "",
        createdAtEpochDay = 1L,
    )
    // The write is fire-and-forget on the repository's own scope (it must outlive the caller), so the seed
    // waits for the row to be observable instead of guessing a delay.
    withTimeout(10_000) { bookRepository.observeBookmarks(bookId).first { it.isNotEmpty() } }
}

internal suspend fun seedAnnotation(bookId: String) {
    bookRepository.saveAnnotation(
        bookId = bookId,
        locator = """{"href":"chapter-1.xhtml","type":"application/xhtml+xml","locations":{"position":3}}""",
        selectedText = "It was the best of times",
        note = null,
        createdAtEpochDay = 1L,
    )
    withTimeout(10_000) { bookRepository.observeAnnotations(bookId).first { it.isNotEmpty() } }
}

/**
 * Composes the REAL `LibraryScreen` against the REAL database.
 *
 * WHY this is not a mock: the state handed to the screen is the repository's own two flows collected in the
 * composition — books (Room's `observeAll`, mapped by the repository) and the reading-status overrides — so
 * every action taken on the screen writes through the production graph and every row it renders came out of
 * SQLite. The only thing the test supplies is the two state fields the navigation graph normally owns and
 * these tests are not about: `hasFolder` (the folder gate, which would otherwise render "choose a folder"
 * instead of the library) and the layout (LIST, so a vertical assertion can compare two cards by position).
 *
 * The library's own folder-gated `LibraryViewModel` is deliberately NOT used: it rescans the granted SAF
 * folder when it starts, and that replace-all would delete the rows a test just seeded (the rescan's keep set
 * is the folder's contents, not the test's). Tests that need a folder's contents would need a real folder
 * grant — a device-only, human-driven flow the T18 checklist covers instead.
 */
internal fun ComposeContentTestRule.showLibrary(layout: LibraryLayout = LibraryLayout.LIST) {
    setContent {
        val repository = remember { bookRepository }
        val books by repository.books.collectAsState(initial = emptyList())
        val overrides by repository.readingStatusOverrides.collectAsState(initial = emptyMap())
        // The app's own theme wrapper: the screen is painted exactly as the app paints it.
        EreaderTheme {
            LibraryScreen(
                uiState = LibraryUiState(
                    books = books,
                    layout = layout,
                    hasFolder = true,
                    readingStatusOverrides = overrides,
                ),
                onToggleLayout = {},
                onBookClick = {},
                onFolderGranted = {},
                onRescan = {},
                onOpenSettings = {},
            )
        }
    }
}
