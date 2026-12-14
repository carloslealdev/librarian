package dev.carlos.ereader.ui.reader.epub

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.EreaderApplication
import dev.carlos.ereader.R
import dev.carlos.ereader.data.BookRepository
import dev.carlos.ereader.data.ReaderBrightness
import dev.carlos.ereader.data.ReaderPreferences
import dev.carlos.ereader.data.ReaderSettings
import dev.carlos.ereader.data.ReaderTheme
import dev.carlos.ereader.data.effectiveReaderTheme
import dev.carlos.ereader.data.local.AnnotationEntity
import dev.carlos.ereader.data.local.BookmarkEntity
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.ui.reader.ImmersiveReadingEffect
import dev.carlos.ereader.ui.reader.ReaderBrightnessEffect
import dev.carlos.ereader.ui.reader.ReaderKeepScreenOnEffect
import dev.carlos.ereader.ui.reader.rememberReaderPreferences
import dev.carlos.ereader.ui.reader.spoiler.AntiSpoilerFilter
import dev.carlos.ereader.ui.theme.LocalAppDarkTheme
import java.time.LocalDate
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * One "the user is reading *here* of this book" fact, reported upwards by the EPUB reader.
 *
 * Why a value and not the screen writing to the database itself: the reader owns *when* a position is
 * worth persisting (debounced while reading, flushed on exit); the repository owns *how* it is stored
 * (S2/R13). Same contract as the PDF reader's `ReadingPositionUpdate`, with the locator in place of the
 * page — the two readings of "where I am" cannot be the same value, because reflowable text has no
 * pages. Keeping the type in the reader package is also what lets the whole reader be wired from one
 * place instead of reaching into Room from a composable.
 */
data class EpubReadingPositionUpdate(
    val bookId: String,
    /** The Readium Locator, already serialized (see [EpubLocatorJson]): text position, not a page. */
    val locator: String,
    /** 0..100, from the locator's `totalProgression` (see [EpubReadingPosition]). */
    val progressPercent: Int,
    val lastOpenedEpochDay: Long,
)

/**
 * Reflowable EPUB reader (M4/T2, T3, T4, T5, T6): the screen the library opens for an `.epub` file.
 *
 * Six specs meet here:
 * - **S1** — "EPUB (reflowable) rendering: paginated mode and scroll mode". The rendition itself is
 *   Readium's Compose navigator ([EpubReaderHost]); this screen adds the chrome action that switches
 *   between its two layouts. Since T5 the mode is also a *persisted* setting (S3), so the choice
 *   survives a cold start like any other reading preference.
 * - **S3** — "reading settings: font family/size, line spacing, margins, theme (day / sepia / night),
 *   brightness". The `Aa` action opens the sheet ([EpubReadingSettingsSheet]); the values live in
 *   DataStore ([ReaderPreferences]) and are applied to the live navigator by the host, so a change
 *   restyles the open book instead of making the user reopen it.
 * - **S4** — "Table of contents navigation + progress slider". The drawer and the bottom slider are
 *   driven by [EpubNavigationState], which the host fills from the live navigator. Keeping that state
 *   behind one holder is what keeps this file a plain Compose screen: it never touches the Readium
 *   controller, and the mapping rules it does own (indentation, progression) live in
 *   [EpubTableOfContents] and [EpubProgress], where they are unit tested on the JVM.
 * - **S7** — a file we cannot read says *why*. The messages live in `strings.xml` and are mapped by
 *   [EpubOpenFailure], one case per situation.
 * - **S5** — "Text search inside the book (EPUB only; PDF has no text layer in v1 — D3)" (T6). The
 *   search action opens [EpubSearchSheet]; the engine itself lives in the host (it needs the open
 *   publication) behind [EpubSearchState].
 * - **S6** — "Bookmarks" (T6). Two surfaces: the toggle in the bar marks the place the user is at, and
 *   [EpubBookmarksSheet] lists this book's bookmarks. Both go through the repository, and the rows live
 *   in their own Room table, which is what makes them survive a rescan.
 * - **S10/R19** — "Highlights + notes, exportable" (M6/T10b). Selecting text offers Highlight and Note in
 *   the text-selection toolbar ([EpubSelectionMenu], installed by the host), the stored rows are drawn as
 *   Readium decorations, a tapped highlight opens [EpubAnnotationDetailsSheet], and the `⋮` menu's
 *   "Annotations" entry opens [EpubAnnotationsSheet]. The export half of S10 is a later slice.
 *
 * **S2 — exact resume** (T3): the position the user leaves on is persisted as a Readium locator (see
 * [EpubReadingPositionUpdate]) and handed back to the navigator when the book is opened again. The
 * page-granular `lastPage` of the PDF reader is untouched: for reflowable text a page number is not
 * a position.
 *
 * WHAT is deliberately missing:
 * - The UI of deleting a book (M6/T15, S14 delivered the DATA half only: `BookRepository.deleteBook` deletes the
 *   document, then the row, its bookmarks and its annotations in one transaction, then prunes the cover). The
 *   screen that offers it is the follow-up slice, so there is nothing to reach from here yet.
 * - M6 owns reading settings *outside* the reader. The brightness effect is scoped to this screen on
 *   purpose: dimming the window is a property of reading. R17's "keep screen on" (M6/T5, S5) lives in the
 *   same sheet, backed by the same global preference the PDF reader's settings sheet edits.
 *
 * The chrome is [EpubReaderTopBar]'s parameter list on purpose: a new action (search, the bookmark
 * toggle, the bookmark list — all added here in T6) is one more parameter, not a redesign of this
 * file. Since T6b (S20) a parameter ends up in one of two places — a bar `IconButton` or an entry of
 * the `⋮` overflow ([EpubReaderTopBarOverflow]) — and which one is a UX decision made in the bar, not
 * here.
 *
 * @param book the latched library snapshot of the tapped book
 *   (see [dev.carlos.ereader.ui.reader.rememberBookSnapshot]).
 * @param onSaveReadingPosition where a position goes when the reader decides to persist it. The
 *   default resolves the app's single repository, so the destination does not have to grow a second
 *   persistence callback per format.
 * @param preferences the reading-settings store (S3). The default resolves the app's graph, which keeps
 *   the navigation destination unchanged: it still passes only the book and the back action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpubReaderScreen(
    book: Book?,
    onBack: () -> Unit,
    onSaveReadingPosition: (EpubReadingPositionUpdate) -> Unit = rememberReadingPositionWriter(),
    preferences: ReaderPreferences = rememberReaderPreferences(),
    modifier: Modifier = Modifier,
) {
    // S3/R17: full-screen reading, shared with the PDF reader. Scoped to this screen, so leaving it
    // (back to the library, or the book failing to open) always restores the system bars.
    ImmersiveReadingEffect()

    // S3: null until DataStore has answered. The reader waits for it instead of starting from the
    // defaults and restyling a moment later — a book that opens at 16 sp and jumps to 24 sp has
    // re-paginated twice, and the position the user resumes at would be the second layout's.
    val storedSettings by preferences.settings.collectAsState(initial = null)
    val settings = storedSettings

    // M8/T1 (S1): "el tema oscuro deberia cambiar automaticamente el tema de los lectores a night".
    // The rule is [effectiveReaderTheme] (pure, tested): a dark app opens this reader at NIGHT, and a
    // theme the user picks here wins for the rest of the session (their words: "Auto al entrar, tu
    // elección gana"). The dark flag arrives already resolved from ui/theme ([LocalAppDarkTheme]) — this
    // screen never sees how the app theme was configured, only whether it is dark.
    val appDarkTheme = LocalAppDarkTheme.current
    // Keyed by book so navigating to another book re-opens it at NIGHT in dark mode; saveable so a
    // rotation does not quietly reset what the user just chose.
    var sessionThemeChoice by rememberSaveable(book?.id) { mutableStateOf<ReaderTheme?>(null) }
    val effectiveTheme = effectiveReaderTheme(
        appDarkTheme = appDarkTheme,
        storedTheme = settings?.theme ?: ReaderTheme.DAY,
        sessionChoice = sessionThemeChoice,
    )

    // S3 "brightness": the window override is applied while this screen is in the composition and
    // removed when it leaves (see ReaderBrightnessEffect). Follow-system is the default, and passing the
    // sentinel through is what makes "no override" the same code path as a chosen brightness.
    ReaderBrightnessEffect(brightness = settings?.brightness ?: ReaderBrightness.FOLLOW_SYSTEM)

    // S5/R17 "option keep screen on" (M6/T5): the same window effect the PDF reader installs, fed by the
    // same stored preference. Before DataStore answers it reads as off — the default — so a cold start
    // never pins the screen awake for a user who never asked.
    ReaderKeepScreenOnEffect(enabled = settings?.isKeepScreenOn ?: false)

    // S4: the host fills this with the publication's TOC and the live position; the drawer and the
    // slider are readers of it. Remembered at screen level because it must survive the host
    // recomposing when a setting changes.
    val navigationState = remember { EpubNavigationState() }
    // S5 + S6 (M4/T6): the two new seams, remembered at screen level for the same reason — a settings
    // change recomposes the host, and a search in flight or a visible "bookmarked" icon must not be
    // thrown away by that.
    val searchState = remember { EpubSearchState() }
    val bookmarkState = remember { EpubBookmarkState() }
    // The bookmark list is data, not state: it comes from Room through the repository, which is why the
    // screen resolves the graph exactly like it does for the position writer and the settings.
    val repository = rememberBookRepository()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    // Saveable (unlike the settings themselves): a rotation with the sheet open should not drop it, and
    // "the sheet is open" is a transient UI fact, not a preference to persist.
    var settingsSheetOpen by rememberSaveable { mutableStateOf(false) }
    // Same rule for the two T6 sheets (S5, S6).
    var searchSheetOpen by rememberSaveable { mutableStateOf(false) }
    var bookmarksSheetOpen by rememberSaveable { mutableStateOf(false) }
    // M6/T1 (S1): the reading chrome (top bar + progress slider) starts visible and is toggled by a
    // tap the rendition does not consume — the same contract as the PDF reader's chrome. Saveable,
    // like the sheets: a rotation mid-read should not flash the chrome back on.
    var chromeVisible by rememberSaveable { mutableStateOf(EpubChrome.STARTS_VISIBLE) }
    val scope = rememberCoroutineScope()

    // S6: this book's bookmarks. `null` id means the row vanished between the tap and the open (a rescan
    // while the library was showing it): there is nothing to observe, and observing "" would be a
    // query for bookmarks of a book that does not exist.
    val bookId = book?.id
    val bookmarkRows: List<BookmarkEntity> by remember(bookId, repository) {
        if (bookId == null) flowOf(emptyList()) else repository.observeBookmarks(bookId)
    }.collectAsState(initial = emptyList())
    // Decoded once per change of the stored rows (the mapping needs `org.json`, see EpubLocatorJson).
    val bookmarkEntries = remember(bookmarkRows) { bookmarkRows.toBookmarkEntries() }

    // M6/T10b (S10/R19): highlights and notes. The seam to the engine (a selection action, a tapped
    // decoration) is one small state holder, and the list is data from Room — the same split S6 uses.
    val annotationState = remember { EpubAnnotationState() }
    // `null` bookId means the row vanished between the tap and the open (a rescan while the library was
    // showing it): observing "" would be a query for the annotations of a book that does not exist.
    val annotationRows: List<AnnotationEntity> by remember(bookId, repository) {
        if (bookId == null) flowOf(emptyList()) else repository.observeAnnotations(bookId)
    }.collectAsState(initial = emptyList())
    // Decoded once per change of the stored rows, and already ordered: the mapping drops what cannot be
    // decoded and decides the order (see EpubAnnotations), exactly like the bookmark entries do.
    val annotationEntries = remember(annotationRows) { annotationRows.toAnnotationEntries() }
    var annotationsSheetOpen by rememberSaveable { mutableStateOf(false) }
    // The note editor's target, or null while it is closed. Plain `remember` (not saveable) on purpose: an
    // editor is anchored to a selection the WebView no longer holds after a rotation, or to a row a Room
    // re-emission can delete — restoring "a dialog for annotation 7" would restore it over data the screen
    // may not have any more. The field's own draft is `rememberSaveable` inside the dialog, so a rotation
    // that does not kill the composition keeps what was typed.
    var noteEditor by remember { mutableStateOf<EpubNoteEditorTarget?>(null) }
    // The toggle's state: the bookmark that already covers the page the user is looking at, if any.
    // Recomputes on every position change because `currentPosition` is observed state.
    val bookmarkHereId = EpubBookmarks.findAt(bookmarkEntries, bookmarkState.currentPosition)

    // S10: one save per selection. The host captures the selection (it is the only place with the live
    // navigator) and publishes it here; this effect is the only writer, keyed on the request so a
    // recomposition cannot store the same highlight twice, and it consumes the request when it is done.
    // A highlight is saved immediately; a note opens the editor first, because S10's note is a highlight
    // *plus text* and storing the highlight before the text exists would leave a half-made annotation
    // behind if the editor is dismissed.
    val annotationRequest = annotationState.request
    LaunchedEffect(annotationRequest) {
        when (annotationRequest?.intent) {
            EpubAnnotationIntent.HIGHLIGHT -> {
                val current = book
                val selection = annotationRequest.selection
                if (current != null) {
                    repository.saveAnnotation(
                        bookId = current.id,
                        locator = selection.locator,
                        selectedText = selection.selectedText,
                        // A highlight is the row without text; the detail sheet's editor is the only way
                        // to add a note to it later.
                        note = null,
                        // Today, not the day reading started: the list is ordered by when the annotation
                        // was made, and a session can run past midnight.
                        createdAtEpochDay = LocalDate.now().toEpochDay(),
                    )
                }
                annotationState.consumeRequest()
            }

            EpubAnnotationIntent.NOTE -> {
                noteEditor = EpubNoteEditorTarget.New(annotationRequest.selection)
            }

            null -> Unit
        }
    }

    // S10: a tapped highlight opens its row. Resolved against the observed entries, because the state only
    // carries the id — and closed when the row is already gone, so a deletion elsewhere cannot leave a
    // sheet showing text that no longer exists.
    val activatedId = annotationState.activatedId
    val activatedAnnotation = activatedId?.let { annotationId ->
        annotationEntries.firstOrNull { it.id == annotationId }
    }
    LaunchedEffect(activatedId, activatedAnnotation) {
        if (activatedId != null && activatedAnnotation == null) {
            annotationState.closeActivated()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        // Swipe-to-open is disabled on purpose: in paginated mode a horizontal swipe turns the page,
        // and a drawer claiming edge swipes would swallow page turns near the margin (R26 wants a
        // reader whose gestures are predictable). While open, swiping to close still works.
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            EpubTableOfContentsDrawer(
                state = navigationState,
                onEntrySelected = { entry ->
                    // S4: navigate first, then close — the close animation then runs over the page
                    // the user asked for instead of over the one they were leaving.
                    navigationState.goTo(entry)
                    scope.launch { drawerState.close() }
                },
            )
        },
    ) {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            topBar = {
                // M6/T1 (S1): the bar is reading chrome and hides on tap, exactly like the PDF
                // reader. The old reason for never hiding it ("the rendition consumes taps") only
                // rules out a Compose overlay: Readium forwards the taps it does not consume to its
                // fallback input listener (EpubChromeTapListener, wired in EpubReaderHost), which is
                // where the toggle lives now.
                if (chromeVisible) {
                    EpubReaderTopBar(
                        title = book?.title ?: stringResource(R.string.reader_unknown_book),
                        // S1: the toggle's icon has to describe the *other* mode, so it needs to know which
                        // one is on. Before DataStore answers, paginated is shown: the same value the store
                        // would return for a fresh install, so the icon does not flip on first open.
                        mode = EpubReadingMode.fromScroll(isScroll = settings?.isScroll ?: false),
                        onBack = onBack,
                        // S4: only a publication that is actually open has a TOC. Disabling the action
                        // until then keeps the drawer from promising contents while the book is still
                        // parsing — and keeps it from showing an empty sheet when the open failed (S7).
                        tableOfContentsAvailable = navigationState.tableOfContentsLoaded,
                        onOpenTableOfContents = { scope.launch { drawerState.open() } },
                        onToggleMode = {
                            // S1 + S3: the toggle writes the preference; the navigator follows through the
                            // same flow as any other settings change. One source of truth beats an
                            // optimistic local state that can disagree with the store after a rotation.
                            settings?.let { current ->
                                scope.launch { preferences.setScroll(!current.isScroll) }
                            }
                        },
                        onOpenSettings = { settingsSheetOpen = true },
                        // S5: disabled until the open publication reports a search service. A book that is
                        // still opening is not a book without search, so the action waits instead of
                        // opening a panel that could only say "cannot be searched".
                        searchAvailable = searchState.available,
                        onOpenSearch = { searchSheetOpen = true },
                        // S6: the toggle needs a position to bookmark — the navigator reports one a frame or
                        // two after the book is laid out. Until then a disabled button is the honest state.
                        bookmarkAvailable = bookmarkState.currentPosition != null,
                        bookmarked = bookmarkHereId != null,
                        onToggleBookmark = {
                            val current = book
                            val existing = bookmarkHereId
                            when {
                                // A second tap on an already-bookmarked page removes that bookmark: one
                                // button, one meaning ("this page is / is not bookmarked"), never a duplicate
                                // row for the same place.
                                existing != null -> repository.deleteBookmark(existing)
    
                                current != null -> bookmarkState.candidate()?.let { candidate ->
                                    repository.saveBookmark(
                                        bookId = current.id,
                                        locator = candidate.locator,
                                        label = candidate.label,
                                        // Today, not the day reading started: the list is ordered by when the
                                        // bookmark was made, and a session can run past midnight.
                                        createdAtEpochDay = LocalDate.now().toEpochDay(),
                                    )
                                }
                            }
                        },
                        onOpenBookmarks = { bookmarksSheetOpen = true },
                        // S10: the annotations list, a seventh action and (like the other three
                        // low-frequency ones) an entry behind the `⋮` rather than a bar slot.
                        onOpenAnnotations = { annotationsSheetOpen = true },
                    )
                }
            },
        ) { innerPadding ->
            // The rendition and the slider share one Box so the slider floats over the last line of
            // text instead of shrinking the reading area: a smaller area would re-flow the whole
            // book, and the position the user is reading would move just because a control appeared.
            Box(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
            ) {
                val current = book
                when {
                    // S3: the settings are the last thing between the user and the text. Showing the same
                    // "opening" state keeps a cold start from flickering through an unstyled page.
                    settings == null -> EpubLoadingState(modifier = Modifier.fillMaxSize())

                    // No file to read (the row vanished between the tap and the open, or the scan
                    // recorded a book without a URI): S7 wants that explained, not a crash and not an
                    // empty page.
                    current == null || current.uri.isBlank() -> EpubErrorState(
                        failure = EpubOpenFailure.MISSING_URI,
                        modifier = Modifier.fillMaxSize(),
                    )

                    else -> {
                        // One timestamp for the whole session: a session that runs past midnight should
                        // not keep rewriting "last opened" on every position change.
                        val sessionEpochDay = remember(current.id) { LocalDate.now().toEpochDay() }
                        EpubReaderHost(
                            book = current,
                            // The page theme is the S1 policy's answer; every other setting is the stored
                            // one. `copy` keeps the data-class equality, so a recomposition that changes
                            // nothing does not re-style the rendition.
                            settings = settings.copy(theme = effectiveTheme),
                            navigationState = navigationState,
                            // S5 + S6 (M4/T6): the host installs the search runner and the bookmark
                            // capture, because it is the only place with the open publication and the
                            // live locator.
                            searchState = searchState,
                            bookmarkState = bookmarkState,
                            // S10 (M6/T10b): the selection seam and the rows that are drawn as
                            // decorations. Both go down, because reading a selection and rebuilding a
                            // decoration location are the two things only the engine side can do.
                            annotationState = annotationState,
                            annotationEntries = annotationEntries,
                            // M6/T1 (S1): the toggle rule lives in EpubChrome; the host wires it to the
                            // engine's fallback tap listener.
                            onToggleChrome = { chromeVisible = EpubChrome.toggle(chromeVisible) },
                            // S2/R13: the host hands us a locator when it is worth persisting (debounced
                            // while reading, flushed on exit). Deriving progress here keeps the reader
                            // free of Room and of the library's progress rules — and keeps both testable
                            // on the JVM.
                            onLocatorChanged = { locator ->
                                onSaveReadingPosition(
                                    EpubReadingPositionUpdate(
                                        bookId = current.id,
                                        locator = EpubLocatorJson.encode(locator),
                                        progressPercent = EpubReadingPosition.progressPercent(
                                            totalProgression = locator.locations.totalProgression,
                                            // The snapshot's value is the last stored progress: a
                                            // locator without a total progression must not reset the
                                            // library to 0%.
                                            fallback = current.progressPercent,
                                        ),
                                        lastOpenedEpochDay = sessionEpochDay,
                                    ),
                                )
                            },
                            modifier = Modifier.fillMaxSize(),
                        )

                        // M5/T3 (S3/R23): the anti-spoiler mask over the rendition, persisted per
                        // book. Composed *after* the host so it paints over the text, and *before*
                        // the slider so the slider keeps winning hit-testing for its own thumb.
                        //
                        // M8/T3 (S3): the drag pill stacks on whatever bottom chrome is below it
                        // ("justo encima de la pill del contador de paginas"), so the chrome reports its
                        // measured height here and the pill never floats over the page's last lines.
                        var bottomChromeHeightPx by remember { mutableStateOf<Int?>(null) }
                        AntiSpoilerFilter(
                            bookId = current.id,
                            storedHeightFraction = current.spoilerHeightFraction,
                            bottomChromeHeightPx = bottomChromeHeightPx,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )

                        // S4 + M6/T1 + M6/T2: the progress slider is reading chrome too — it
                        // disappears with the top bar (the PDF reader pairs its own slider with the
                        // same toggle). It appears only once the navigator reports a position: a
                        // thumb at 0% while the book is still parsing would be a guess, not a
                        // position.
                        //
                        // Without the slider (chrome hidden, or no position to slide to) the pill
                        // takes over, mirroring the PDF reader: knowing where you are is part of
                        // reading, not part of the chrome.
                        val sliderValue = EpubChrome.sliderValue(
                            chromeVisible = chromeVisible,
                            position = EpubProgress.sliderValue(navigationState.totalProgression),
                        )
                        if (sliderValue != null) {
                            EpubProgressSlider(
                                progression = sliderValue,
                                onSeek = { value ->
                                    navigationState.seekTo(EpubProgress.progression(value))
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .onSizeChanged { bottomChromeHeightPx = it.height },
                            )
                        } else {
                            EpubChapterPositionPill(
                                position = navigationState.chapterPosition,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .onSizeChanged { bottomChromeHeightPx = it.height },
                            )
                        }
                    }
                }
            }
        }
    }

    // S3: the sheet lives outside the Scaffold so it is drawn over the whole screen (a ModalBottomSheet
    // in the content area would be clipped by the reading surface). It is rendered only when open, so a
    // closed sheet costs nothing.
    if (settingsSheetOpen) {
        EpubReadingSettingsSheet(
            // Settings are non-null whenever the action is reachable; the defaults keep the sheet
            // renderable for the one frame between a tap and the store's answer. The sheet shows (and
            // edits) the theme that is actually painted, so in a dark app it opens on Night.
            settings = (settings ?: ReaderSettings()).copy(theme = effectiveTheme),
            onFontSizeChange = { value -> scope.launch { preferences.setFontSize(value) } },
            onFontFamilyChange = { value -> scope.launch { preferences.setFontFamily(value) } },
            onLineHeightChange = { value -> scope.launch { preferences.setLineHeight(value) } },
            onMarginsChange = { value -> scope.launch { preferences.setMargins(value) } },
            // S1's session rule: the manual choice wins until this book closes, so it is recorded here
            // *and* stored globally (the light-mode behaviour is unchanged).
            onThemeChange = { value ->
                sessionThemeChoice = value
                scope.launch { preferences.setTheme(value) }
            },
            onBrightnessChange = { value -> scope.launch { preferences.setBrightness(value) } },
            onKeepScreenOnChange = { value -> scope.launch { preferences.setKeepScreenOn(value) } },
            onDismissRequest = { settingsSheetOpen = false },
        )
    }

    // S5: the search panel. Closing it stops the engine (S5 requires that a search is not left walking
    // the book in the background) and resets the query, so reopening behaves like opening search.
    if (searchSheetOpen) {
        EpubSearchSheet(
            state = searchState,
            onResultSelected = { result ->
                // Navigate first, then close: the sheet then slides away over the page the user asked
                // for instead of over the one they were leaving.
                navigationState.goToLocator(result.locator)
                searchSheetOpen = false
                searchState.reset()
            },
            onDismissRequest = {
                searchSheetOpen = false
                searchState.reset()
            },
        )
    }

    // S6: the bookmark list. Deleting goes through the repository, so the Room Flow re-emits and both the
    // list and the toggle icon follow without a manual reload.
    if (bookmarksSheetOpen) {
        EpubBookmarksSheet(
            bookmarks = bookmarkEntries,
            onBookmarkSelected = { entry ->
                navigationState.goToLocator(entry.locator)
                bookmarksSheetOpen = false
            },
            onDeleteBookmark = { id -> repository.deleteBookmark(id) },
            onDismissRequest = { bookmarksSheetOpen = false },
        )
    }

    // S10: the annotations list. The same shape as the bookmark list on purpose (a place to jump to, a
    // delete that goes straight through the repository) — and, like every sheet here, composed only while
    // it is open.
    if (annotationsSheetOpen) {
        val exportContext = LocalContext.current
        val exportTitle = book?.title ?: stringResource(R.string.reader_unknown_book)
        val exportNoteLabel = stringResource(R.string.epub_reader_annotations_export_note)
        EpubAnnotationsSheet(
            annotations = annotationEntries,
            onAnnotationSelected = { entry ->
                // The stored locator is the target: no position is re-derived from the label.
                navigationState.goToLocator(entry.locator)
                annotationsSheetOpen = false
            },
            onDeleteAnnotation = { id -> repository.deleteAnnotation(id) },
            onShareAnnotations = {
                // The text is built at click time: the list can change while the sheet is open.
                shareAnnotationExport(
                    context = exportContext,
                    title = exportTitle,
                    text = EpubAnnotationExport.shareText(
                        bookTitle = exportTitle,
                        entries = annotationEntries,
                        noteLabel = exportNoteLabel,
                    ),
                )
            },
            onDismissRequest = { annotationsSheetOpen = false },
        )
    }

    // S10: the sheet a tapped highlight opens: the quote, its note, and the two actions on the row.
    val openedAnnotation = activatedAnnotation
    if (openedAnnotation != null) {
        EpubAnnotationDetailsSheet(
            annotation = openedAnnotation,
            onEditNote = {
                noteEditor = EpubNoteEditorTarget.Existing(
                    id = openedAnnotation.id,
                    note = openedAnnotation.note,
                )
                annotationState.closeActivated()
            },
            onDelete = {
                repository.deleteAnnotation(openedAnnotation.id)
                annotationState.closeActivated()
            },
            onDismissRequest = { annotationState.closeActivated() },
        )
    }

    // S10: the note editor, for both ways a note exists — the "Note" action on a fresh selection and the
    // detail sheet's "Edit note". The differences (what the field starts with, whether it may be saved)
    // are EpubAnnotations' rules, so nothing is decided here.
    val editor = noteEditor
    if (editor != null) {
        EpubNoteEditorDialog(
            target = editor,
            onSave = { text ->
                val note = EpubAnnotations.normalizedNote(text)
                when (editor) {
                    is EpubNoteEditorTarget.New -> book?.let { current ->
                        repository.saveAnnotation(
                            bookId = current.id,
                            locator = editor.selection.locator,
                            selectedText = editor.selection.selectedText,
                            note = note,
                            createdAtEpochDay = LocalDate.now().toEpochDay(),
                        )
                    }

                    // Editing keeps the row (and its id): re-creating it would lose the identity the list
                    // and the decoration are keyed on.
                    is EpubNoteEditorTarget.Existing -> repository.updateAnnotationNote(editor.id, note)
                }
                noteEditor = null
                annotationState.consumeRequest()
            },
            onDismissRequest = {
                noteEditor = null
                // A dismissed "Note" request is dropped: the selection it came from is gone from the page
                // (the action mode closed), and a request left behind would re-open the editor on the
                // next recomposition. For an edit there is no request to drop, so this is a no-op.
                annotationState.consumeRequest()
            },
        )
    }
}

/**
 * The "Chapter 12 (15/32)" pill shown when the progress slider is not on screen (M6/T2, S2),
 * mirroring the PDF reader's `PageIndicator`: same shape, same typography, same bottom-center slot,
 * so switching between the two readers does not feel like switching apps.
 *
 * The numbers come from [EpubChapterPosition], which already decided which ones exist; this function
 * only maps that shape onto a string resource. Nothing is rendered for
 * [EpubChapterPosition.Display.NONE] — the same rule the PDF reader follows instead of printing
 * "0/0" while the book is still opening.
 */
@Composable
private fun EpubChapterPositionPill(
    position: EpubChapterPosition,
    modifier: Modifier = Modifier,
) {
    val chapter = position.chapterNumber
    val pageInChapter = position.pageInChapter
    val pagesInChapter = position.pagesInChapter
    val pageInBook = position.pageInBook
    val pagesInBook = position.pagesInBook

    // Each branch re-checks its own numbers, so the copy and the format can never disagree with the
    // shape the derivation chose.
    val text = when {
        position.display == EpubChapterPosition.Display.CHAPTER_AND_PAGES &&
            chapter != null && pageInChapter != null && pagesInChapter != null ->
            stringResource(
                R.string.epub_reader_chapter_position,
                chapter,
                pageInChapter,
                pagesInChapter,
            )

        position.display == EpubChapterPosition.Display.CHAPTER_ONLY && chapter != null ->
            stringResource(R.string.epub_reader_chapter_position_chapter_only, chapter)

        position.display == EpubChapterPosition.Display.BOOK_ONLY &&
            pageInBook != null && pagesInBook != null ->
            stringResource(R.string.epub_reader_chapter_position_book, pageInBook, pagesInBook)

        else -> null
    } ?: return

    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        modifier = modifier
            .padding(bottom = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f))
            .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

/**
 * The reading chrome of the EPUB reader: back, table of contents, the bookmark toggle, the `Aa`
 * settings and a `⋮` overflow holding the rest (in-book search, the bookmark list and the reading-mode
 * toggle).
 *
 * Extracted from [EpubReaderScreen] so the drawer and the rendition cannot push it deeper into the
 * layout, and so a new action is added in one obvious place (T6 added two: search and the bookmark
 * toggle, plus the bookmark list). The actions describe what a tap *does* ("switch to scroll mode",
 * "remove bookmark"), never the current state: an action button that reads "scroll" while the book is
 * already scrolling is the classic way to make a toggle unusable. The one exception is the bookmark
 * icon, whose *shape* (outlined vs filled) is the state — that is what a bookmark toggle looks like
 * everywhere, and its content description follows the shape instead.
 *
 * WHY every action is a parameter and none is looked up here: the bar owns no state. It renders what
 * the screen computed (a mode, an availability flag, whether this page is bookmarked) and reports taps,
 * which is what keeps it previewable and keeps Readium and Room out of the drawing code.
 *
 * **S6 (M6/T6) — the title truncates, the controls do not shrink.** Back plus six actions was 7 × 48dp
 * of touch target, and Material3's `TopAppBar` measure policy hands the title only what those controls
 * leave over (`barWidth - navigationIcon - actions`, then the title's own 4dp horizontal inset). That
 * leftover is what has to shrink on a narrow phone, so the title is deliberately *bounded by the bar*
 * and never claims width of its own: no `weight(...)`, no `fillMaxWidth()`, no third row. The one thing
 * the slot has to state is how it gives up that space — `maxLines = 1` with
 * [TextOverflow.Ellipsis], because `Text`'s default (`Clip`) is what cut the title mid-glyph.
 *
 * **S20 (M6/T6b) — the row got shorter instead of the title getting thinner.** On a 360dp phone (the
 * most common Android width) back + six actions left the title ~16dp: an ellipsis of one glyph, i.e. no
 * title at all, and no layout fix could buy it more room while seven controls shared the bar. The
 * decided shape keeps the three actions a reader reaches for *while reading* — table of contents, the
 * bookmark toggle and `Aa` — visible, and moves the other three (search, the bookmark list, the
 * reading-mode toggle) behind [EpubReaderTopBarOverflow]. The bar is now back + four slots, so the
 * title keeps a readable slot at 360dp; the moved actions cost one extra tap and nothing else: same
 * callbacks, same availability rules, no new feature and no dropped one.
 *
 * **S10 (M6/T10b) — a seventh action, and it does not take a slot back.** "Annotations" (the list of this
 * book's highlights and notes) is reached at a session boundary, not while reading a page, so it follows
 * S20's rule and goes behind the `⋮` with the other three. The split is therefore 4 moved / 7 total since
 * T10b (see EpubReaderTopBarOverflowContractTest, where that count change is deliberate).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpubReaderTopBar(
    title: String,
    mode: EpubReadingMode,
    onBack: () -> Unit,
    tableOfContentsAvailable: Boolean,
    onOpenTableOfContents: () -> Unit,
    searchAvailable: Boolean,
    onOpenSearch: () -> Unit,
    bookmarkAvailable: Boolean,
    bookmarked: Boolean,
    onToggleBookmark: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenAnnotations: () -> Unit,
    onToggleMode: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    TopAppBar(
        // S6: one line, ellipsized — never clipped mid-glyph (see the contract above).
        title = {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
        actions = {
            // S4: the table of contents, first in the row because it is the action a reader reaches
            // for most often. Disabled while the publication is not open (see the caller).
            IconButton(onClick = onOpenTableOfContents, enabled = tableOfContentsAvailable) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.List,
                    contentDescription = stringResource(R.string.epub_reader_toc),
                )
            }
            // S6: the bookmark toggle. Two different actions in one place (add / remove), so the icon
            // and the description both follow `bookmarked` — a filled bookmark that would *add* one is
            // the single most confusing state this bar can be in.
            IconButton(onClick = onToggleBookmark, enabled = bookmarkAvailable) {
                Icon(
                    imageVector = if (bookmarked) {
                        Icons.Filled.Bookmark
                    } else {
                        Icons.Outlined.BookmarkBorder
                    },
                    contentDescription = stringResource(
                        if (bookmarked) {
                            R.string.epub_reader_bookmark_remove
                        } else {
                            R.string.epub_reader_bookmark_add
                        },
                    ),
                )
            }
            // S3: "Aa" is the glyph every reading app uses for text appearance, which makes it the one
            // icon a user already knows. It sits after the two navigation actions and before the `⋮`:
            // the row is ordered by how often a reader reaches for each control while reading.
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Filled.FormatSize,
                    contentDescription = stringResource(R.string.epub_reader_settings),
                )
            }
            // S20 (M6/T6b): everything else — search, the bookmark list, the annotations list and the
            // reading-mode toggle — lives behind the `⋮`, which is why the title has room again on a 360dp
            // phone. The control owns its own open/closed state, so the bar stays stateless about the book.
            EpubReaderTopBarOverflow(
                mode = mode,
                searchAvailable = searchAvailable,
                onOpenSearch = onOpenSearch,
                onOpenBookmarks = onOpenBookmarks,
                onOpenAnnotations = onOpenAnnotations,
                onToggleMode = onToggleMode,
            )
        },
    )
}

/**
 * The EPUB top bar's `⋮` overflow (M6/T6b, S20): in-book search, the bookmark list, the annotations list
 * and the paginated/scroll toggle, one tap further away than they were.
 *
 * WHY these four and not the other three: the bar keeps what a reader reaches for *while reading a page*
 * (contents, bookmark this page, text appearance). The four here are reached at a chapter or a session
 * boundary, so a menu entry costs them nothing they were not already paying in attention. S10's
 * annotations list (M6/T10b) joined them for exactly that reason.
 *
 * WHY labelled rows and not the old icon buttons: the actions were recognisable by their glyph because
 * they sat alone in a bar. A row of four unnamed icons in a popup is a puzzle; the label is what
 * carries the meaning, so each entry shows the same words that used to be its content description and
 * the popup draws no glyph at all (the `⋮` itself keeps one, and its description).
 *
 * WHY the popup state lives here: "is my own menu open" is a property of the trigger, not of the
 * reading session — it must not survive the bar being hidden (chrome toggle) or the screen leaving, and
 * it is not a preference. [DropdownMenu] composes its content only while it is expanded, so a closed
 * menu is a `Popup` that does not exist: no overlay node ever sits over the rendition (the M5 rule).
 *
 * The four actions keep their exact previous callbacks and availability rules — search still waits for
 * the publication's search service, and the mode label still names the mode a tap switches *to*.
 */
@Composable
private fun EpubReaderTopBarOverflow(
    mode: EpubReadingMode,
    searchAvailable: Boolean,
    onOpenSearch: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenAnnotations: () -> Unit,
    onToggleMode: () -> Unit,
) {
    var overflowOpen by remember { mutableStateOf(false) }
    // The label names the mode a tap switches to, not the one the book is in (the same rule the icon
    // followed): an entry that reads "scroll mode" while the book already scrolls is a trap.
    val modeLabel = if (mode.isScroll) {
        R.string.epub_reader_switch_to_paginated
    } else {
        R.string.epub_reader_switch_to_scroll
    }

    // DropdownMenu positions itself against this Box: the anchor has to wrap the trigger, or the popup
    // would open at the wrong corner of the bar.
    Box {
        IconButton(onClick = { overflowOpen = true }) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = stringResource(R.string.epub_reader_more_options),
            )
        }
        DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
            // S6: the list of this book's bookmarks (a sheet, see EpubBookmarksSheet). Enabled even
            // before the navigator reports a position: reading (and deleting from) the list is data,
            // and a tap on a row only needs the navigator that is being created — not a position
            // anyone has visited.
            DropdownMenuItem(
                text = { Text(text = stringResource(R.string.epub_reader_bookmarks)) },
                onClick = {
                    // Close first: the sheet opens over a bar that is already back to normal, instead
                    // of over a popup that is still animating away.
                    overflowOpen = false
                    onOpenBookmarks()
                },
            )
            // S10 (M6/T10b): this book's highlights and notes. Enabled before the navigator reports a
            // position for the same reason the bookmark list is: reading (and deleting from) the list is
            // data, and a tap on a row only needs the navigator that is being created.
            DropdownMenuItem(
                text = { Text(text = stringResource(R.string.epub_reader_annotations)) },
                onClick = {
                    overflowOpen = false
                    onOpenAnnotations()
                },
            )
            // S5: in-book search. Disabled until the open publication reports a search service — a
            // book that is still opening is not a book without search, and a greyed entry says so
            // without opening a panel that could only answer "cannot be searched".
            DropdownMenuItem(
                text = { Text(text = stringResource(R.string.epub_reader_search)) },
                onClick = {
                    overflowOpen = false
                    onOpenSearch()
                },
                enabled = searchAvailable,
            )
            // S1 + S3: paginated ↔ scroll. The toggle writes the preference; the navigator follows
            // through the same flow as any other settings change.
            DropdownMenuItem(
                text = { Text(text = stringResource(modeLabel)) },
                onClick = {
                    overflowOpen = false
                    onToggleMode()
                },
            )
        }
    }
}

/**
 * The default [EpubReaderScreen.onSaveReadingPosition]: the app's single repository.
 *
 * Why the screen resolves the graph itself instead of waiting for a callback: the readers are mounted
 * from the navigation graph, and the EPUB destination is created without a persistence callback (the
 * PDF one gets an explicit lambda there). Resolving the process-wide [EreaderApplication] container is
 * the same lookup the navigation graph already performs one level up, and it keeps this task's change
 * inside the reader. A caller that wants to own the write (a preview, a test, or a future
 * per-destination wiring) simply passes its own callback instead.
 */
@Composable
private fun rememberReadingPositionWriter(): (EpubReadingPositionUpdate) -> Unit {
    val repository = rememberBookRepository()

    return remember(repository) {
        { update ->
            repository.saveEpubPosition(
                bookId = update.bookId,
                locator = update.locator,
                progressPercent = update.progressPercent,
                lastOpenedEpochDay = update.lastOpenedEpochDay,
            )
        }
    }
}

/**
 * The app's single [BookRepository], resolved from the process-wide graph.
 *
 * Shared by the position writer (S2), the bookmark writes (S6) and the bookmark list: one lookup in one
 * place, so the reader cannot end up with two repositories (two write queues) by resolving them
 * separately.
 */
@Composable
private fun rememberBookRepository(): BookRepository {
    val context = LocalContext.current
    return remember(context.applicationContext) {
        (context.applicationContext as EreaderApplication).appContainer.bookRepository
    }
}

/** A book is being unzipped and laid out: the only state without content to show yet. */
@Composable
internal fun EpubLoadingState(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CircularProgressIndicator()
            Spacer(modifier = Modifier.height(16.dp))
            // A spinner alone leaves a large book looking frozen: opening parses the whole spine.
            Text(
                text = stringResource(R.string.epub_reader_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The S7 screen: the failure says what happened and, implicitly, what the user can do about it.
 *
 * One layout for every failure mode because the *shape* of the answer is always the same ("this book
 * will not open here"); only the sentence changes, and it comes from [EpubOpenFailure].
 */
@Composable
internal fun EpubErrorState(failure: EpubOpenFailure, modifier: Modifier = Modifier) {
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
            text = stringResource(failure.messageId),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
}
