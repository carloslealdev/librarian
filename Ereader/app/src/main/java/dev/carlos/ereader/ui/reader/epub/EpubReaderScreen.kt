package dev.carlos.ereader.ui.reader.epub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.EreaderApplication
import dev.carlos.ereader.R
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.ui.reader.ImmersiveReadingEffect
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * One "the user is reading *here* of this book" fact, reported upwards by the EPUB reader.
 *
 * Why a value and not the screen writing to the database itself: the reader owns *when* a position is
 * worth persisting (debounced while reading, flushed on exit); the repository owns *how* it is stored
 * (S2/R13). Same contract as the PDF reader's `ReadingPositionUpdate`, with the locator in place of
 * the page — the two readings of "where I am" cannot be the same value, because reflowable text has
 * no pages. Keeping the type in the reader package is also what lets the whole reader be wired from
 * one place instead of reaching into Room from a composable.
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
 * Reflowable EPUB reader (M4/T2, T4): the screen the library opens for an `.epub` file.
 *
 * Three specs meet here:
 * - **S1** — "EPUB (reflowable) rendering: paginated mode and scroll mode". The rendition itself is
 *   Readium's Compose navigator ([EpubReaderHost]); this screen adds the chrome action that switches
 *   between its two layouts.
 * - **S4** — "Table of contents navigation + progress slider". The drawer and the bottom slider are
 *   driven by [EpubNavigationState], which the host fills from the live navigator. Keeping that state
 *   behind one holder is what keeps this file a plain Compose screen: it never touches the Readium
 *   controller, and the mapping rules it does own (indentation, progression) live in
 *   [EpubTableOfContents] and [EpubProgress], where they are unit tested on the JVM.
 * - **S7** — a file we cannot read says *why*. The messages live in `strings.xml` and are mapped by
 *   [EpubOpenFailure], one case per situation.
 *
 * WHAT is deliberately missing (other M4 tasks own it, so the seams stay visible):
 * - T5 replaces the in-memory [EpubReadingMode] with persisted reading settings (S3) and will use
 *   the same `LaunchedEffect` that applies the mode today.
 * - T6 adds search and bookmarks. Both are S4 neighbours (a bar or a sheet opened from the top bar),
 *   which is why the chrome actions are [EpubReaderTopBar] parameters: a new action is one more
 *   `IconButton`, not a redesign of this file.
 *
 * **S2 — exact resume** (T3): the position the user leaves on is persisted as a Readium locator (see
 * [EpubReadingPositionUpdate]) and handed back to the navigator when the book is opened again. The
 * page-granular `lastPage` of the PDF reader is untouched: for reflowable text a page number is not
 * a position.
 *
 * @param book the latched library snapshot of the tapped book
 *   (see [dev.carlos.ereader.ui.reader.rememberBookSnapshot]).
 * @param onSaveReadingPosition where a position goes when the reader decides to persist it. The
 *   default resolves the app's single repository, so the destination does not have to grow a second
 *   persistence callback per format.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpubReaderScreen(
    book: Book?,
    onBack: () -> Unit,
    onSaveReadingPosition: (EpubReadingPositionUpdate) -> Unit = rememberReadingPositionWriter(),
    modifier: Modifier = Modifier,
) {
    // S3/R17: full-screen reading, shared with the PDF reader. Scoped to this screen, so leaving it
    // (back to the library, or the book failing to open) always restores the system bars.
    ImmersiveReadingEffect()

    // S1: which layout the user is reading in. Saveable, so a rotation does not silently throw the
    // book back into paginated mode; in-memory because persisting preferences per book is T5/M4 (S3)
    // — and because the default (paginated) is the one a paper book implies.
    var mode by rememberSaveable { mutableStateOf(EpubReadingMode.PAGINATED) }

    // S4: the host fills this with the publication's TOC and the live position; the drawer and the
    // slider are readers of it. Remembered at screen level because it must survive the host
    // recomposing when the mode toggles.
    val navigationState = remember { EpubNavigationState() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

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
                // Unlike the PDF reader, this bar does not hide on tap. The rendition already
                // consumes taps itself (Readium routes them to a HyperlinkListener/InputListener we
                // would have to intercept), so a tap-to-hide bar here would fight the engine for the
                // same gesture. Immersive mode still reclaims the system bars, which is the real
                // screen real estate.
                EpubReaderTopBar(
                    title = book?.title ?: stringResource(R.string.reader_unknown_book),
                    mode = mode,
                    onBack = onBack,
                    // S4: only a publication that is actually open has a TOC. Disabling the action
                    // until then keeps the drawer from promising contents while the book is still
                    // parsing — and keeps it from showing an empty sheet when the open failed (S7).
                    tableOfContentsAvailable = navigationState.tableOfContentsLoaded,
                    onOpenTableOfContents = { scope.launch { drawerState.open() } },
                    onToggleMode = { mode = mode.toggled() },
                )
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
                if (current == null || current.uri.isBlank()) {
                    // No file to read (the row vanished between the tap and the open, or the scan
                    // recorded a book without a URI): S7 wants that explained, not a crash and not an
                    // empty page.
                    EpubErrorState(
                        failure = EpubOpenFailure.MISSING_URI,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    // One timestamp for the whole session: a session that runs past midnight should
                    // not keep rewriting "last opened" on every position change.
                    val sessionEpochDay = remember(current.id) { LocalDate.now().toEpochDay() }
                    EpubReaderHost(
                        book = current,
                        mode = mode,
                        navigationState = navigationState,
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

                    // S4: the progress slider appears only once the navigator reports a position — a
                    // thumb at 0% while the book is still parsing would be a guess, not a position.
                    EpubProgress.sliderValue(navigationState.totalProgression)?.let { progression ->
                        EpubProgressSlider(
                            progression = progression,
                            onSeek = { value ->
                                navigationState.seekTo(EpubProgress.progression(value))
                            },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The reading chrome of the EPUB reader: back, the table of contents and the reading-mode toggle.
 *
 * Extracted from [EpubReaderScreen] so the drawer and the rendition cannot push it deeper into the
 * layout, and so T5 (settings) and T6 (search, bookmarks) grow a list of actions in one obvious
 * place. The actions describe what a tap *does* ("switch to scroll mode"), never the current state:
 * an action button that reads "scroll" while the book is already scrolling is the classic way to make
 * a toggle unusable.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpubReaderTopBar(
    title: String,
    mode: EpubReadingMode,
    onBack: () -> Unit,
    tableOfContentsAvailable: Boolean,
    onOpenTableOfContents: () -> Unit,
    onToggleMode: () -> Unit,
) {
    TopAppBar(
        title = { Text(text = title, maxLines = 1) },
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
            IconButton(onClick = onToggleMode) {
                Icon(
                    imageVector = if (mode.isScroll) {
                        Icons.Filled.SwapHoriz
                    } else {
                        Icons.Filled.SwapVert
                    },
                    contentDescription = stringResource(
                        if (mode.isScroll) {
                            R.string.epub_reader_switch_to_paginated
                        } else {
                            R.string.epub_reader_switch_to_scroll
                        },
                    ),
                )
            }
        },
    )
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
    val context = LocalContext.current
    val repository = remember(context.applicationContext) {
        (context.applicationContext as EreaderApplication).appContainer.bookRepository
    }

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
