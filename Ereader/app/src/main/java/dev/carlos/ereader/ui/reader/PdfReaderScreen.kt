package dev.carlos.ereader.ui.reader

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.EreaderApplication
import dev.carlos.ereader.R
import dev.carlos.ereader.data.BookRepository
import dev.carlos.ereader.data.local.BookmarkEntity
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.ui.reader.pdf.PDF_TOC_THUMBNAIL_CACHE_ENTRIES
import dev.carlos.ereader.ui.reader.pdf.PdfBookmarkState
import dev.carlos.ereader.ui.reader.pdf.PdfBookmarks
import dev.carlos.ereader.ui.reader.pdf.PdfBookmarksSheet
import dev.carlos.ereader.ui.reader.pdf.PdfPageCache
import dev.carlos.ereader.ui.reader.pdf.PdfPageLayout
import dev.carlos.ereader.ui.reader.pdf.PdfPageRange
import dev.carlos.ereader.ui.reader.pdf.PdfPageRenderer
import dev.carlos.ereader.ui.reader.pdf.PdfReadingPosition
import dev.carlos.ereader.ui.reader.pdf.PdfReadingSettingsSheet
import dev.carlos.ereader.ui.reader.pdf.PdfTableOfContentsSheet
import dev.carlos.ereader.ui.reader.pdf.PdfTocSheetState
import dev.carlos.ereader.ui.reader.pdf.PdfZoomState
import dev.carlos.ereader.ui.reader.pdf.toPdfBookmarkEntries
import dev.carlos.ereader.ui.reader.spoiler.AntiSpoilerFilter
import dev.carlos.ereader.ui.theme.PaperInk
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * One "the user is reading page [lastPage] of this book" fact, reported upwards by the reader.
 *
 * WHY a value instead of the screen writing to the database itself: the screen owns *when* a
 * position is worth persisting (debounced while reading, flushed on exit); the repository owns
 * *how* it is stored (S2/R13). Keeping the screen free of the DAO is also what lets the whole
 * reader be wired from the NavHost with one callback.
 */
data class ReadingPositionUpdate(
    val bookId: String,
    val lastPage: Int,
    /** 0..100 derived from [lastPage] by [PdfReadingPosition.progressPercent]. */
    val progressPercent: Int,
    val lastOpenedEpochDay: Long,
)

/**
 * Paged PDF reader (M3/T2-T4, PRD R12 "PDF rendering: zoom, pan, page navigation" + R13 resume +
 * R17 immersive reading).
 *
 * One page per pager slot, each rasterized with the framework [android.graphics.pdf.PdfRenderer]
 * (decision D3: no third-party PDF library). The heavy lifting lives in two small collaborators:
 * [PdfPageRenderer] owns the native document and serializes access to it, [PdfPageCache] keeps the
 * pages already rasterized so swiping back is instant (M3 decision L3b).
 *
 * Zoom and pan (T3) are layered on top of the rasterized page: the bitmap is transformed by a
 * `graphicsLayer`, so a pinch never re-renders the PDF (R26). The rules that constrain that
 * transform — how far the page may be magnified and where it stops when dragged — live in the pure
 * [PdfZoomState].
 *
 * Reading position (T4) is the other way around: the pure rules of *where the user is* live in
 * [PdfReadingPosition] (resume page, progress percent, slider position) and are unit tested, while
 * this file only decides when to read and write them.
 *
 * Bookmarks (M6/T3, S3) follow the EPUB reader's model: the rules live in the pure [PdfBookmarks] (a page
 * written into the shared `bookmarks` table's `locator` column, so no Room migration), the pager exposes
 * its page through [PdfBookmarkState], and this file owns the two actions and the sheet.
 *
 * Reading settings (M6/T5, S5/R17 "option keep screen on"): the PDF reader had no settings surface, so
 * the top bar grew one action that opens [PdfReadingSettingsSheet]. Its single switch drives the same
 * global preference the EPUB sheet drives, and [ReaderKeepScreenOnEffect] — installed next to the
 * immersive effect — is what turns that preference into a window flag. The PDF keeps the system
 * brightness: a rasterized page has no theme to paint, and dimming is a separate decision (see
 * [ReaderBrightnessEffect]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfReaderScreen(
    book: Book?,
    onBack: () -> Unit,
    /** Called whenever the reader wants the position persisted; wired to the repository upstream. */
    onSaveReadingPosition: (ReadingPositionUpdate) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // S3/R17: full-screen reading. The effect is scoped to this screen, so leaving it (back to the
    // library, or the document failing) always restores the system bars.
    ImmersiveReadingEffect()

    // S5/R17 "option keep screen on" (M6/T5): one global preference, the same one the EPUB reader reads,
    // so a reader who pinned the screen awake for a book keeps it awake for a PDF too. The PDF reader does
    // not wait for the store before opening the document (a rasterized page needs none of the reflow
    // settings), so an unanswered store simply reads as the default "off" for the first frame.
    val preferences = rememberReaderPreferences()
    val storedSettings by preferences.settings.collectAsState(initial = null)
    ReaderKeepScreenOnEffect(enabled = storedSettings?.isKeepScreenOn ?: false)
    val scope = rememberCoroutineScope()

    // Reading chrome = title bar + page slider. It starts visible (on a first open the user must see
    // where "back" is) and a single tap on the page toggles it: with the bars hidden, the page owns
    // the whole screen, and the controls are one tap away instead of pinned over the text. The state
    // is saveable so a rotation does not pop the chrome back over a full-screen page.
    var chromeVisible by rememberSaveable { mutableStateOf(true) }

    // M6/T3 (S3): the bookmark seam of the pager and the state of its sheet. Remembered at screen level
    // because both must survive a recomposition of the document (and a rotation with the sheet open
    // should not drop it), while the pager only installs its jump handler while it is alive.
    val bookmarkState = remember { PdfBookmarkState() }
    var bookmarksSheetOpen by rememberSaveable { mutableStateOf(false) }
    // M6/T4 (S4/R15): the contents sheet's state — open/closed, the typed page and the message of a
    // rejected input. Remembered at screen level so a recomposition of the document (or of the pager
    // inside it) does not close the sheet or lose the typed number; a rotation recreates the activity
    // and therefore closes it, which costs nothing because the whole document is reopened anyway. The
    // sheet itself is composed by the document, the only place that has the renderer and the page count
    // a grid of thumbnails needs.
    val tocState = remember { PdfTocSheetState() }
    // M6/T5 (S5/R17): the reading-settings sheet. Saveable like every other sheet flag: a rotation with it
    // open should not drop it.
    var settingsSheetOpen by rememberSaveable { mutableStateOf(false) }
    // The bookmark list is data, not state: it comes from Room through the repository, so the screen
    // resolves the graph the same way the EPUB reader does.
    val repository = rememberBookRepository()

    // M6/T3 (S3): this book's bookmarks. A null id means the row vanished between the tap and the open
    // (a rescan while the library was showing it): there is nothing to observe, and observing "" would
    // be a query for bookmarks of a book that does not exist.
    val bookId = book?.id
    val bookmarkRows: List<BookmarkEntity> by remember(bookId, repository) {
        if (bookId == null) flowOf(emptyList()) else repository.observeBookmarks(bookId)
    }.collectAsState(initial = emptyList())
    // Decoded once per change of the stored rows. The PDF codec is plain string handling (see
    // PdfBookmarks), so unlike the EPUB mapping this needs nothing from `org.json`.
    val bookmarkEntries = remember(bookmarkRows) { bookmarkRows.toPdfBookmarkEntries() }
    // The toggle's state: the bookmark that already covers the page the user is looking at, if any.
    // Recomputes on every page change because `currentPage` is observed state.
    val bookmarkHereId = PdfBookmarks.findAt(bookmarkEntries, bookmarkState.currentPage)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            // Deliberately not animated: an animated bar changes the padding the pages are laid out
            // in, and re-fitting a page while the bar slides makes the text visibly jump.
            if (chromeVisible) {
                TopAppBar(
                    title = {
                        Text(
                            text = book?.title ?: stringResource(R.string.reader_unknown_book),
                            maxLines = 1,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.back),
                            )
                        }
                    },
                    // M6/T3 (S3): exactly the EPUB reader's pair of bookmark actions, in the same order.
                    actions = {
                        // M6/T4 (S4/R15): the contents — a grid of page thumbnails plus a "go to page"
                        // jump (see PdfTableOfContentsSheet). First in the row and drawn with the same
                        // glyph as the EPUB reader's contents action, because it is the same action and
                        // the one a reader reaches for most often. Enabled only once the pager reports a
                        // page, exactly like the bookmark toggle next to it: a grid of thumbnails needs
                        // a document that opened, and a button that visibly does nothing is worse than
                        // one that is visibly not available yet.
                        IconButton(
                            onClick = { tocState.open() },
                            enabled = bookmarkState.currentPage != null,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.List,
                                contentDescription = stringResource(R.string.pdf_reader_toc),
                            )
                        }
                        // One button with two meanings (add / remove), so the icon *and* the
                        // description follow `bookmarked`: a filled bookmark that would add one is the
                        // single most confusing state this bar can be in. Disabled until the pager
                        // reports a page — a bookmark for a page nobody has seen would be a guess.
                        IconButton(
                            onClick = {
                                val current = book
                                val existing = bookmarkHereId
                                when {
                                    // A second tap on an already-bookmarked page removes that bookmark:
                                    // one button, one meaning ("this page is / is not bookmarked"),
                                    // never a duplicate row for the same page.
                                    existing != null -> repository.deleteBookmark(existing)

                                    // PDF pages are exact, so there is nothing to capture beyond the
                                    // page itself: the label is rendered live (see the sheet), which is
                                    // why the column stores an empty string.
                                    current != null -> bookmarkState.currentPage?.let { page ->
                                        repository.saveBookmark(
                                            bookId = current.id,
                                            locator = PdfBookmarks.encode(page),
                                            label = "",
                                            // Today, not the day reading started: the list is ordered by
                                            // when the bookmark was made, and a session can run past
                                            // midnight.
                                            createdAtEpochDay = LocalDate.now().toEpochDay(),
                                        )
                                    }
                                }
                            },
                            enabled = bookmarkState.currentPage != null,
                        ) {
                            val bookmarked = bookmarkHereId != null
                            Icon(
                                imageVector = if (bookmarked) {
                                    Icons.Filled.Bookmark
                                } else {
                                    Icons.Outlined.BookmarkBorder
                                },
                                contentDescription = stringResource(
                                    if (bookmarked) {
                                        R.string.pdf_reader_bookmark_remove
                                    } else {
                                        R.string.pdf_reader_bookmark_add
                                    },
                                ),
                            )
                        }
                        // The list of this book's bookmarks (a sheet, see PdfBookmarksSheet). The plural
                        // ribbon glyph, so it is not mistaken for the toggle right next to it. Enabled
                        // before a page is known: reading (and deleting from) the list is data, and a
                        // tap on a row only needs the pager that is being created.
                        IconButton(onClick = { bookmarksSheetOpen = true }) {
                            Icon(
                                imageVector = Icons.Filled.Bookmarks,
                                contentDescription = stringResource(R.string.pdf_reader_bookmarks),
                            )
                        }
                        // M6/T5 (S5/R17): reading settings — the entry point this reader did not have.
                        // Last in the row, because it is the rarest action, and a Tune glyph instead of a
                        // gear so it reads as "reading settings", not "app settings". Enabled before a
                        // page is known: the only row in it (keep screen on) does not need the document.
                        IconButton(onClick = { settingsSheetOpen = true }) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = stringResource(R.string.pdf_reader_settings),
                            )
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        val contentModifier = Modifier
            .padding(innerPadding)
            .fillMaxSize()
        val current = book
        if (current == null || current.uri.isBlank()) {
            // No file to read (the row disappeared between the tap and the open): same error state,
            // because from the user's point of view the book cannot be opened.
            PdfErrorState(modifier = contentModifier)
        } else {
            PdfDocument(
                book = current,
                chromeVisible = chromeVisible,
                bookmarkState = bookmarkState,
                tocState = tocState,
                onToggleChrome = { chromeVisible = !chromeVisible },
                onSaveReadingPosition = onSaveReadingPosition,
                modifier = contentModifier,
            )
        }
    }

    // M6/T3 (S3): the bookmark list, drawn over the whole screen (a sheet inside the content area would
    // be clipped by the reading surface) and only composed while it is open. Deleting goes through the
    // repository, so the Room Flow re-emits and both the list and the toggle icon follow without a
    // manual reload.
    if (bookmarksSheetOpen) {
        PdfBookmarksSheet(
            bookmarks = bookmarkEntries,
            onBookmarkSelected = { entry ->
                // Navigate first, then close: the sheet then slides away over the page the user asked
                // for instead of over the one they were leaving.
                bookmarkState.goToPage(entry.page)
                bookmarksSheetOpen = false
            },
            onDeleteBookmark = { id -> repository.deleteBookmark(id) },
            onDismissRequest = { bookmarksSheetOpen = false },
        )
    }

    // M6/T5 (S5/R17): the reading-settings sheet, composed only while it is open (the same rule the other
    // sheets follow: a closed sheet costs nothing and can claim no gesture). Its one row writes the
    // global "keep screen on" preference, and the collected settings above are what actually flip the
    // window flag — the sheet never keeps the value itself.
    if (settingsSheetOpen) {
        PdfReadingSettingsSheet(
            keepScreenOn = storedSettings?.isKeepScreenOn ?: false,
            onKeepScreenOnChange = { value -> scope.launch { preferences.setKeepScreenOn(value) } },
            onDismissRequest = { settingsSheetOpen = false },
        )
    }
}

/**
 * The app's single [BookRepository], resolved from the process-wide graph.
 *
 * Same lookup as the EPUB reader's ([dev.carlos.ereader.ui.reader.epub.EpubReaderScreen]): the reader
 * resolves the container rather than growing a second persistence callback, so the navigation
 * destination keeps passing only the book and the back action — and both readers end up with the same
 * repository (the same write scope), never two.
 */
@Composable
private fun rememberBookRepository(): BookRepository {
    val context = LocalContext.current
    return remember(context.applicationContext) {
        (context.applicationContext as EreaderApplication).appContainer.bookRepository
    }
}

/** Opening state of the document itself, before any page can be shown. */
private sealed interface PdfDocumentState {
    data object Loading : PdfDocumentState
    data class Ready(val pageCount: Int) : PdfDocumentState
    data object Error : PdfDocumentState
}

/**
 * Opens the document and swaps between the three states.
 *
 * Opening is suspending work on the renderer's IO thread; `produceState` gives us that coroutine
 * and cancels it automatically when the screen leaves the composition.
 */
@Composable
private fun PdfDocument(
    book: Book,
    chromeVisible: Boolean,
    bookmarkState: PdfBookmarkState,
    tocState: PdfTocSheetState,
    onToggleChrome: () -> Unit,
    onSaveReadingPosition: (ReadingPositionUpdate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uri = book.uri
    val contentResolver = LocalContext.current.contentResolver
    val renderer = remember(uri) {
        val parsed = Uri.parse(uri)
        // The lambda runs on a background thread inside the renderer, never here: the reader must
        // not block the main thread on file access, and a revoked SAF grant surfaces as null there.
        PdfPageRenderer { contentResolver.openFileDescriptor(parsed, "r") }
    }
    // Closing releases the native document. It is safe while a render is in flight: the renderer
    // waits for that render instead of closing underneath it.
    DisposableEffect(renderer) {
        onDispose { renderer.close() }
    }

    // The cache belongs to this screen instance: a rotation (which recreates the activity) throws
    // away bitmaps that would be the wrong width anyway, while swipes inside one session stay fast.
    val cache = remember(renderer) { PdfPageCache<Int, Bitmap>() }

    // M6/T4 (S4/R15): thumbnails get their own cache, sized for a grid instead of for one screen, and
    // deliberately separate from the page cache: sharing it would evict the page the user is reading
    // every time the contents are opened. It outlives the sheet, so reopening the contents is instant.
    val thumbnails = remember(renderer) {
        PdfPageCache<Int, Bitmap>(maxEntries = PDF_TOC_THUMBNAIL_CACHE_ENTRIES)
    }

    val document by produceState<PdfDocumentState>(PdfDocumentState.Loading, renderer) {
        val pageCount = renderer.pageCount()
        value = when {
            pageCount == null -> PdfDocumentState.Error
            pageCount <= 0 -> PdfDocumentState.Error
            else -> PdfDocumentState.Ready(pageCount)
        }
    }

    when (val state = document) {
        PdfDocumentState.Loading -> PdfLoadingState(modifier = modifier)
        PdfDocumentState.Error -> PdfErrorState(modifier = modifier)
        is PdfDocumentState.Ready -> PdfPager(
            book = book,
            pageCount = state.pageCount,
            renderer = renderer,
            cache = cache,
            chromeVisible = chromeVisible,
            bookmarkState = bookmarkState,
            onToggleChrome = onToggleChrome,
            onSaveReadingPosition = onSaveReadingPosition,
            modifier = modifier,
        )
    }

    // M6/T4 (S4/R15): the contents sheet, written only while [PdfTocSheetState.isOpen] says so — and
    // gated on a document that has laid out its pages, because a grid of thumbnails needs a page count
    // and a renderer. Composed as a SIBLING of the pager (not inside its layout): the sheet is a surface
    // over the reader, never a hit-testable layer on top of the page, so a closed sheet cannot claim a
    // swipe or a pinch (the M5 rule, restated by this task's handoff).
    val ready = document as? PdfDocumentState.Ready
    if (ready != null) {
        if (tocState.isOpen) {
            PdfTableOfContentsSheet(
                state = tocState,
                pageCount = ready.pageCount,
                // Null before the pager reports a page: the grid then highlights nothing, which is the
                // honest answer for a document whose current page nobody can vouch for.
                currentPage = bookmarkState.currentPage,
                renderer = renderer,
                thumbnails = thumbnails,
                onPageSelected = { page ->
                    // A **1-based** page, exactly like a bookmark row: goToPage is the single boundary
                    // that turns it into the pager's 0-based index. Navigate first, then close, so the
                    // sheet slides away over the page the user asked for instead of over the one they
                    // were leaving.
                    bookmarkState.goToPage(page)
                    tocState.dismiss()
                },
                // A swipe-down or a tap outside closes the sheet and forgets the typed number, so the
                // next open starts clean (see PdfTocSheetState.open).
                onDismissRequest = tocState::dismiss,
            )
        }
    }
}

/** How long the reader waits after a page change before writing it to the database. */
private const val POSITION_WRITE_DEBOUNCE_MS = 500L

/**
 * The pages themselves, the resume-on-open rule, the persisted position and the page slider.
 *
 * Why a pager and not a scrollable column: a PDF is paged, so snapping one page per swipe is the
 * natural reading gesture, and the pager already knows which page is visible — which is exactly the
 * fact T4 persists.
 *
 * Two gestures share the same finger here — turning the page and panning a zoomed page — so the
 * pager and the page have to agree on who owns a horizontal drag. The contract is
 * [PdfZoomState.isZoomed]: `false` means the drag is a page turn (the page never consumes it),
 * `true` means the drag pans (the page consumes it and the pager is told to stand down below).
 */
@Composable
private fun PdfPager(
    book: Book,
    pageCount: Int,
    renderer: PdfPageRenderer,
    cache: PdfPageCache<Int, Bitmap>,
    chromeVisible: Boolean,
    bookmarkState: PdfBookmarkState,
    onToggleChrome: () -> Unit,
    onSaveReadingPosition: (ReadingPositionUpdate) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Resume (S2/R13): the first page composed is the page the book was left on. Clamping happens
    // inside PdfReadingPosition because the stored page may outlive the file it was recorded against.
    val pagerState = rememberPagerState(
        initialPage = PdfReadingPosition.resumePage(lastPage = book.lastPage, pageCount = pageCount),
        pageCount = { pageCount },
    )
    // One zoom state for the whole reader instead of one per page slot: the user magnifies "the page
    // I am looking at", and a single owner makes the reset below one assignment.
    var zoom by remember { mutableStateOf(PdfZoomState.Identity) }
    // A page turn means a new page at 1x. Keeping 2x across pages would show the next page cropped
    // at a magnification chosen for a different page's layout (M3 decision L3a: the page is the unit
    // of reading, so this is also the granularity of the zoom).
    LaunchedEffect(pagerState.currentPage) { zoom = PdfZoomState.Identity }

    val scope = rememberCoroutineScope()
    // One timestamp for the whole session: a session that runs past midnight should not keep
    // rewriting "last opened" on every page turn.
    val sessionEpochDay = remember(book.id) { LocalDate.now().toEpochDay() }
    // The page already handed to the writer. The debounced write and the exit flush can describe the
    // same page, and every UPDATE re-emits the whole `books` table, so the duplicate is not free.
    var savedPage by remember(book.id) { mutableStateOf<Int?>(null) }
    val savePage: (Int) -> Unit = { page ->
        if (page != savedPage) {
            savedPage = page
            onSaveReadingPosition(
                ReadingPositionUpdate(
                    bookId = book.id,
                    lastPage = page,
                    progressPercent = PdfReadingPosition.progressPercent(page, pageCount),
                    lastOpenedEpochDay = sessionEpochDay,
                ),
            )
        }
    }
    // The effects below outlive a single recomposition (the debounce even outlives the page), so they
    // read the latest writer through a state holder instead of capturing a stale lambda.
    val currentSavePage = rememberUpdatedState(savePage)

    // Persistence policy (S2/R13), part 1: debounce while reading.
    // WHY not write on every single page change: every UPDATE invalidates the `books` table, so Room
    // re-emits the whole library Flow and the library screen recomposes — flipping through ten pages
    // would cost ten writes plus ten library re-emissions for one final position. A 500 ms window is
    // longer than a page turn settles and far shorter than reading a page, so a normal reader still
    // persists every page they actually read.
    val currentPage = pagerState.currentPage
    LaunchedEffect(currentPage, pageCount, book.id) {
        delay(POSITION_WRITE_DEBOUNCE_MS)
        currentSavePage.value(currentPage)
    }

    // Part 2: flush on exit. Leaving the reader cancels the effect above, so without this the last
    // half second of reading would be lost — precisely the page the user expects to be resumed on
    // (back press is the normal way out of a book). The callback is non-suspending for this reason:
    // it hands the write to a repository-owned scope that outlives this composition.
    DisposableEffect(pagerState) {
        onDispose { currentSavePage.value(pagerState.currentPage) }
    }

    // M6/T3 (S3): the bookmark seam. One handler, installed while this pager is alive, so a tapped
    // bookmark row scrolls the same pager the slider drives. A jump, not an animated scroll: the user
    // asked for a page, so sliding through the pages in between would rasterize every one of them for
    // nothing (the same rule as the slider). Cleared on dispose, so a tap on a row of a closing document
    // reaches nothing.
    DisposableEffect(bookmarkState, pagerState) {
        bookmarkState.jumpToPage = { page -> scope.launch { pagerState.scrollToPage(page) } }
        onDispose { bookmarkState.clearHandlers() }
    }

    // The bookmark toggle and the sheet's "is this page bookmarked" answer read this page. Deliberately
    // *not* folded into the debounced write above: an icon describing the page the user left half a
    // second ago is a wrong answer, while the position write can afford to wait.
    LaunchedEffect(pagerState.currentPage, pageCount) {
        bookmarkState.updatePage(pagerState.currentPage, pageCount)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // Render at the width the page will actually occupy, so the bitmap is neither upscaled
        // (blurry text) nor wasted memory. Reading it from the layout instead of the screen size
        // also handles split-screen and other multi-window sizes.
        val targetWidthPx = with(LocalDensity.current) { maxWidth.roundToPx() }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            // Rasterize one neighbour ahead: the next swipe then shows content instead of a
            // spinner. Safe because PdfPageRenderer serializes access to the native document.
            beyondViewportPageCount = 1,
            // Second half of the gesture arbitration: the page consumes pans while zoomed, but a
            // pager that is still scrolling (a fling started before the pinch) must not be able to
            // turn a page behind a magnified one either. At 1x this is a plain `true`.
            userScrollEnabled = !zoom.isZoomed,
        ) { pageIndex ->
            PdfPageSlot(
                renderer = renderer,
                pageIndex = pageIndex,
                targetWidthPx = targetWidthPx,
                cache = cache,
                // The pager also composes the neighbouring pages for the next swipe; handing them
                // the magnified state would paint their scaled content over the visible page.
                zoom = if (pageIndex == pagerState.currentPage) {
                    zoom
                } else {
                    PdfZoomState.Identity
                },
                onZoomChange = { zoom = it },
                onTap = onToggleChrome,
            )
        }

        // M5/T3 (S3/R23): the anti-spoiler mask over the page, persisted per book. After the pager
        // so it paints over the bitmap, before the bottom chrome so the slider/page indicator keeps
        // winning hit-testing where they overlap.
        //
        // M8/T3 (S3): the drag pill stacks on whatever bottom chrome is below it ("justo encima de
        // la pill del contador de paginas"), so the chrome reports its measured height here and the
        // pill never floats over the page's last lines.
        var bottomChromeHeightPx by remember { mutableStateOf<Int?>(null) }
        AntiSpoilerFilter(
            bookId = book.id,
            storedHeightFraction = book.spoilerHeightFraction,
            bottomChromeHeightPx = bottomChromeHeightPx,
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        if (chromeVisible && pageCount > 1) {
            ReaderPageSlider(
                pageCount = pageCount,
                currentPage = pagerState.currentPage,
                // A jump, not an animated scroll: the user asked for a specific page, so sliding
                // through the pages in between would rasterize every one of them for nothing.
                onPageSelected = { page -> scope.launch { pagerState.scrollToPage(page) } },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { bottomChromeHeightPx = it.height },
            )
        } else {
            // Without the slider (chrome hidden, or a single-page document) the page number stays:
            // knowing where you are is part of reading, not part of the chrome.
            PageIndicator(
                currentPage = pagerState.currentPage,
                pageCount = pageCount,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { bottomChromeHeightPx = it.height },
            )
        }
    }
}

/** The "3 / 120" pill shown when the slider is not on screen. */
@Composable
private fun PageIndicator(
    currentPage: Int,
    pageCount: Int,
    modifier: Modifier = Modifier,
) {
    Text(
        text = PdfPageRange.label(currentPage, pageCount),
        style = MaterialTheme.typography.labelMedium,
        modifier = modifier
            .padding(bottom = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f))
            .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

/**
 * One page of the document.
 *
 * Renders on first composition of the slot and keeps the result in [cache], so scrolling back to a
 * page never re-rasterizes it. While the first render is running the slot shows a spinner instead
 * of a blank area, which is also the state for a page too broken to render.
 */
@Composable
private fun PdfPageSlot(
    renderer: PdfPageRenderer,
    pageIndex: Int,
    targetWidthPx: Int,
    cache: PdfPageCache<Int, Bitmap>,
    zoom: PdfZoomState,
    onZoomChange: (PdfZoomState) -> Unit,
    onTap: () -> Unit,
) {
    val bitmap by produceState(
        initialValue = cache.get(pageIndex),
        renderer,
        pageIndex,
        targetWidthPx,
    ) {
        if (value != null) return@produceState
        val rendered = renderer.renderPage(pageIndex, targetWidthPx)
        if (rendered != null) {
            // Cache before publishing: the bitmap stays useful even if this coroutine is cancelled
            // because the user swiped past the page while it was rendering.
            cache.put(pageIndex, rendered)
            value = rendered
        }
    }

    val page = bitmap
    Box(
        modifier = Modifier
            .fillMaxSize()
            // Explicit white: the reading surface is paper, not the app theme (dark mode included),
            // and PDF pages are transparent.
            .background(Color.White)
            // A magnified page is wider and taller than its slot; without this it would paint over
            // the neighbouring page the pager keeps composed for the next swipe.
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        if (page != null) {
            ZoomablePage(
                page = page,
                zoom = zoom,
                onZoomChange = onZoomChange,
                onTap = onTap,
            )
        } else {
            // S12 contrast: the plate behind this spinner is white in both app themes, so the spinner
            // cannot inherit `primary` (lavender in the dark scheme measures 1.70:1 on white).
            CircularProgressIndicator(color = PaperInk)
        }
    }
}

/**
 * The rendered page plus its zoom/pan gestures.
 *
 * WHY `graphicsLayer` instead of re-laying-out or re-rasterizing the page: scaling a layer is a GPU
 * transform of a bitmap that is already in memory, so a pinch costs nothing to redraw (R26 wants a
 * smooth reader). Rasterizing the PDF at 5x would need a 5x-size bitmap — tens of MB for one page,
 * an OutOfMemoryError on a budget phone. The trade-off is soft text at high magnification; v1 accepts
 * it, and this note exists so "render at zoom" stays a decision instead of an oversight.
 *
 * The single tap carries no reading meaning of its own (page turning is a drag, zooming is a double
 * tap), so it is spent on the one control the reader still needs in full screen: toggling the chrome.
 * It fires after the double-tap window closes, which is the price of sharing the gesture with zoom.
 */
@Composable
private fun ZoomablePage(
    page: Bitmap,
    zoom: PdfZoomState,
    onZoomChange: (PdfZoomState) -> Unit,
    onTap: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // The fitted page (what ContentScale.Fit draws) is the reference for every clamp bound.
        val layout = remember(page, constraints) {
            PdfPageLayout.fit(
                viewportWidth = constraints.maxWidth.toFloat(),
                viewportHeight = constraints.maxHeight.toFloat(),
                pageWidth = page.width.toFloat(),
                pageHeight = page.height.toFloat(),
            )
        }
        // The gesture coroutines live as long as the slot. They read the latest zoom and layout
        // through these holders: a `pointerInput` *key* would restart the detector, and the zoom
        // value changes during the very pinch that changes it — keying on it would cancel every
        // pinch right after it started working.
        val currentZoom = rememberUpdatedState(zoom)
        val currentLayout = rememberUpdatedState(layout)
        val currentOnZoomChange = rememberUpdatedState(onZoomChange)
        val currentOnTap = rememberUpdatedState(onTap)

        Image(
            bitmap = remember(page) { page.asImageBitmap() },
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                // Both gesture modifiers sit OUTSIDE graphicsLayer on purpose: a pointer input node
                // that is itself transformed receives positions already mapped back through the
                // scale, so a pan would follow the finger at 1/scale speed. Outside, the deltas are
                // plain viewport pixels — exactly the space PdfZoomState expects.
                .pointerInput(Unit) {
                    detectPdfZoomGestures(
                        zoom = currentZoom,
                        layout = currentLayout,
                        onZoomChange = { next -> currentOnZoomChange.value(next) },
                    )
                }
                .pointerInput(Unit) {
                    // Double tap is the one-gesture way in and out of a zoom; a single tap toggles the
                    // reading chrome (M3/T4). Neither of them consumes drags, which is why page
                    // turning still works underneath.
                    detectTapGestures(
                        onTap = { currentOnTap.value() },
                        onDoubleTap = { tap ->
                            currentOnZoomChange.value(
                                currentZoom.value.doubleTapped(tap.x, tap.y, currentLayout.value),
                            )
                        },
                    )
                }
                .graphicsLayer {
                    // Scale about the viewport center (the default TransformOrigin.Center) and then
                    // translate: the same order PdfZoomState assumes when it computes the offsets.
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.offsetX
                    translationY = zoom.offsetY
                },
        )
    }
}

/**
 * Zoom + pan detector for one page (M3/T3, PRD R12 "zoom, pan").
 *
 * WHY hand-written instead of `detectTransformGestures`/`Modifier.transformable`: those two claim the
 * gesture — they consume every position change once touch slop is passed — and the very same drag
 * has to mean "pan the page" when magnified and "turn the page" when not. Only a detector that
 * decides per gesture can express that. The decision, in order:
 *
 * 1. A second finger means pinch: always ours, since the pager has no meaning for two fingers.
 * 2. A single finger at 1x belongs to the pager: we never consume it, so page turning works.
 * 3. A single finger while magnified is ours as soon as it passes touch slop. Below slop it stays
 *    unconsumed so the double-tap detector next door still sees its taps.
 *
 * Consumption *is* the arbitration: Compose dispatches pointer events to inner modifiers first in
 * the Main pass, so the page sees the move, consumes it, and the pager's drag detector cancels (it
 * refuses consumed position changes). `userScrollEnabled = !zoom.isZoomed` in [PdfPager] is the belt
 * to this pair of braces.
 */
private suspend fun PointerInputScope.detectPdfZoomGestures(
    zoom: State<PdfZoomState>,
    layout: State<PdfPageLayout>,
    onZoomChange: (PdfZoomState) -> Unit,
) {
    val touchSlop = viewConfiguration.touchSlop
    awaitEachGesture {
        // requireUnconsumed = false: the double-tap detector consumes every down event already.
        awaitFirstDown(requireUnconsumed = false)
        var ownsGesture = false
        var travelBeforeClaim = 0f
        do {
            val event = awaitPointerEvent()
            val pinching = event.changes.count { it.pressed } > 1
            val pan = event.calculatePan()
            if (!ownsGesture) {
                travelBeforeClaim += pan.getDistance()
                ownsGesture = pinching || (zoom.value.isZoomed && travelBeforeClaim > touchSlop)
            }
            if (ownsGesture) {
                val centroid = event.calculateCentroid(useCurrent = true)
                val zoomChange = event.calculateZoom()
                if (zoomChange != 1f || pan != Offset.Zero) {
                    onZoomChange(
                        zoom.value.transformed(
                            zoomChange = zoomChange,
                            panX = pan.x,
                            panY = pan.y,
                            focusX = centroid.x,
                            focusY = centroid.y,
                            layout = layout.value,
                        ),
                    )
                }
                // Consume the movement so the pager cannot also read it as a page turn (and so the
                // double-tap detector does not read a slow pan as the first half of a double tap).
                event.changes.forEach { change ->
                    if (change.positionChanged()) change.consume()
                }
            }
        } while (event.changes.any { it.pressed })
    }
}

@Composable
private fun PdfLoadingState(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/** PRD R6: an unreadable file explains itself and never crashes the reader. */
@Composable
private fun PdfErrorState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.error,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.pdf_reader_unreadable),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
}
