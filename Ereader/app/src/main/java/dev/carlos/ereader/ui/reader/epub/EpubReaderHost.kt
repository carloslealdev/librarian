// Readium's Compose navigator is still marked experimental upstream (M4/L3-c). Opting in once at
// the file level keeps the annotation noise out of every declaration that touches its types.
@file:OptIn(ExperimentalReadiumApi::class)

package dev.carlos.ereader.ui.reader.epub

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import android.os.Build
import android.util.Log
import android.view.ActionMode
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.carlos.ereader.R
import dev.carlos.ereader.data.ReaderSettings
import dev.carlos.ereader.model.Book
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.navigator.common.Decoration
import org.readium.navigator.common.DecorationListener
import org.readium.navigator.common.defaultInputListener
import org.readium.navigator.web.reflowable.ReflowableWebDecorationLocation
import org.readium.navigator.web.reflowable.ReflowableWebRendition
import org.readium.navigator.web.reflowable.ReflowableWebRenditionController
import org.readium.navigator.web.reflowable.ReflowableWebRenditionFactory
import org.readium.navigator.web.reflowable.ReflowableWebGoLocation
import org.readium.navigator.web.reflowable.ReflowableWebRenditionState
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.isRestricted
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.publication.services.positionsByReadingOrder
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

/**
 * The EPUB reading surface: it owns the Readium publication and swaps between the three states the
 * screen can be in (opening, ready, failed).
 *
 * Split from [EpubReaderScreen] on purpose: this file is the *engine* side (open a file, keep one
 * publication alive, close it exactly once, apply preferences) while the screen file is the *chrome*
 * side (title, back, mode toggle, settings sheet, error layout). The split is what makes the lifecycle
 * rules below readable — and the lifecycle is the fragile part, since the alpha navigator (M4/L3-c) has
 * no `dispose()`: whoever created the [Publication] must close it.
 *
 * @param settings the reading settings (M4/T5, S3): used as the navigator's *initial* preferences and
 *   re-applied whenever they change, so the settings sheet restyles the book without reopening it.
 * @param navigationState the S4 seam: filled here with the publication's table of contents and the
 *   live position, and called back into when the user picks a chapter or drags the slider. Never
 *   null: the screen owns the instance, so the drawer and the slider stay mounted through the loading
 *   and error states — with nothing to show, which is a state they already represent.
 * @param searchState the S5 seam (M4/T6): filled here with "this book is searchable" and the runner that
 *   walks the engine's iterator, because only this file has the open publication.
 * @param bookmarkState the S6 seam (M4/T6): filled here with the live position (for the button's icon
 *   state) and with the capture lambda a tap uses to bookmark exactly where the user is.
 * @param annotationState the S10 seam (M6/T10b): filled here with the selection actions the text-selection
 *   toolbar reports and with the annotation a tapped decoration belongs to. The chrome decides what to
 *   store; this file is the only place with the live navigator that can read a selection.
 * @param annotationEntries the stored highlights and notes of this book (already decoded and ordered by
 *   the screen). Drawn here as Readium decorations, because rebuilding a decoration location from a
 *   stored locator is a Readium operation.
 * @param onLocatorChanged receives the reading position as a Readium [Locator] when it is worth
 *   persisting (M4/T3): debounced while reading (a reflowable text reports a position on every scroll
 *   frame) and always once on exit. The callback decides *where* it goes; this file only decides
 *   *when* — the same split the PDF reader uses.
 * @param onToggleChrome (M6/T1, S1) toggles the reading chrome when Readium reports a tap it did not
 *   consume. Wired here, not in the screen, because only this file owns the [ReflowableWebRendition]
 *   and can install the fallback input listener that receives those taps.
 */
@Composable
internal fun EpubReaderHost(
    book: Book,
    settings: ReaderSettings,
    navigationState: EpubNavigationState,
    searchState: EpubSearchState,
    bookmarkState: EpubBookmarkState,
    annotationState: EpubAnnotationState,
    annotationEntries: List<EpubAnnotationEntry>,
    onToggleChrome: () -> Unit,
    onLocatorChanged: (Locator) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // Readium 3.x needs an Application (it serves the publication through a local WebView server),
    // not an Activity — passing the Activity would leak it for as long as the rendition lives.
    val application = context.applicationContext as Application
    val opener = remember(application, context.contentResolver) {
        ReadiumEpubOpener(application, context.contentResolver)
    }

    // Opening parses the OPF, the spine and the position list: it reads and unzips the whole book,
    // so it must never run on the main thread. produceState gives us the cancellation a screen exit
    // needs for free.
    val result by produceState<EpubOpenResult>(initialValue = EpubOpenResult.Loading, book.uri) {
        var opened: EpubOpenResult? = null
        try {
            // S2/R13 restore: the stored locator is handed to the navigator at creation time, so the
            // first laid-out page is already the page the user left. Doing it here (rather than
            // scrolling after the fact) is what makes a resume exact: a reflowable book re-laid out
            // for this screen size has no meaningful "page number" to jump to.
            //
            // M4/T5: the settings travel with the open, so the first frame is already styled with the
            // user's font size and theme. A settings change that happens while the book is still
            // opening is picked up by the live effect in `ReadyRendition` right after, so capturing the
            // value here cannot leave the book permanently out of date.
            opened = opener.open(book.uri, settings = settings, storedLocator = book.locator)
            value = opened
        } finally {
            // Verifier advisory A2 (M4/T1), second cancellation window: if this coroutine is
            // cancelled between `open()` returning and the value reaching the composition, no
            // DisposableEffect will ever run for that publication, so nothing would close it. The
            // identity check tells the two cases apart — a value already handed over is owned by
            // the effect below.
            if (opened != null && value !== opened) {
                (opened as? EpubOpenResult.Ready)?.publication?.close()
            }
        }
    }

    // A Publication owns the ContentResolver streams of the EPUB container. Closing it when this
    // destination leaves the back stack is the only teardown the alpha navigator gives us: the
    // rendition state has no close()/dispose() API of its own (reported in the T1 notes).
    DisposableEffect(result) {
        val publication = (result as? EpubOpenResult.Ready)?.publication
        onDispose { publication?.close() }
    }

    when (val state = result) {
        EpubOpenResult.Loading -> EpubLoadingState(modifier = modifier)

        is EpubOpenResult.Failed -> EpubErrorState(failure = state.failure, modifier = modifier)

        is EpubOpenResult.Ready -> ReadyRendition(
            renditionState = state.renditionState,
            publication = state.publication,
            settings = settings,
            navigationState = navigationState,
            searchState = searchState,
            bookmarkState = bookmarkState,
            annotationState = annotationState,
            annotationEntries = annotationEntries,
            onToggleChrome = onToggleChrome,
            onLocatorChanged = onLocatorChanged,
            modifier = modifier,
        )
    }
}

/**
 * How long the reader waits after a position change before writing it to the database.
 *
 * Matches the PDF reader's window on purpose: both readers persist on the same rhythm, and 500 ms is
 * longer than a scroll settles but far shorter than reading a page — so a normal reader still stores
 * every position they actually stop at.
 */
private const val POSITION_WRITE_DEBOUNCE_MS = 500L

/**
 * How long the search waits after the last keystroke before it asks the engine.
 *
 * WHY a search needs this and the position writer gets by on 500 ms of its own: a full-book search reads
 * and decodes every resource in the spine, so doing it once per keystroke turns typing "sandworm" into
 * eight scans of the book. A search is *restarted* (the previous job is cancelled and its iterator
 * closed) rather than debounced with a timer, so a fast typist starts one scan; the spinner shows during
 * the wait, which is why 300 ms does not read as lag.
 */
private const val SEARCH_DEBOUNCE_MS = 300L

/**
 * The live rendition plus the effects it needs: the reading-mode preference (S1), the position
 * observer with its write policy (S2/T3), and the navigation aids (S4/T4: the table of contents the
 * drawer renders and the two jumps — chapter and progression — it can ask for).
 *
 * Split from its caller so the [DisposableEffect] above cannot be recomposed away by a preference
 * change: the publication's lifetime and the navigator's configuration are different concerns.
 */
@Composable
private fun ReadyRendition(
    renditionState: ReflowableWebRenditionState,
    settings: ReaderSettings,
    publication: Publication,
    navigationState: EpubNavigationState,
    searchState: EpubSearchState,
    bookmarkState: EpubBookmarkState,
    annotationState: EpubAnnotationState,
    annotationEntries: List<EpubAnnotationEntry>,
    onToggleChrome: () -> Unit,
    onLocatorChanged: (Locator) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Readium creates the navigator's controller only once the rendition has a viewport (it is the
    // object that knows what a "page" means at the current screen size), so `controller` is null for
    // the first frames and everything that talks to the navigator has to wait for it instead of
    // assuming it is there. Both reads below are Compose state reads, which is why snapshotFlow can
    // observe them at all.
    val controller by produceState<ReflowableWebRenditionController?>(null, renditionState) {
        snapshotFlow { renditionState.controller }.collect { value = it }
    }

    // S1 + S3: the reading settings — mode included, because the paginated/scroll flag is a navigator
    // preference like the font size and the theme (see EpubReadiumPreferences).
    //
    // WHY one effect for all of them: Readium resolves the preferences into the CSS and the layout it
    // serves, so every change is the same operation: hand the navigator a complete snapshot. Assigning
    // it is what switches a live book between a pager and a scroller, or between two font sizes, with no
    // reopen and without losing the position (the locator is untouched by a restyle).
    //
    // The equality check keeps an unrelated recomposition from re-styling the book: Readium re-lays out
    // the text on every assignment, so writing an identical value would be a visible flicker on a large
    // book.
    LaunchedEffect(controller, settings) {
        val navigator = controller ?: return@LaunchedEffect
        val target = settings.toReadiumPreferences()
        if (navigator.preferences != target) {
            navigator.preferences = target
        }
    }

    // T3 persistence policy (S2/R13), part 1: debounce while reading. Readium reports a location on
    // every layout/scroll update, so writing each one would mean dozens of UPDATEs per second and a
    // re-emission of the whole `books` table each time. Keying the effect on the locator *value* also
    // de-duplicates: a data class that did not change does not restart the effect, so an idle book
    // writes nothing.
    //
    // Part 2: flush on exit. Leaving the reader cancels the debounce above, so without this the last
    // half second of reading would be lost — exactly the position the user expects to resume at.
    // The callback is non-suspending for that reason: it hands the write to a repository-owned scope
    // that outlives this composition.
    val latestLocator = remember(renditionState) { mutableStateOf<Locator?>(null) }
    val savedLocator = remember(renditionState) { mutableStateOf<Locator?>(null) }

    val currentOnLocatorChanged = rememberUpdatedState(onLocatorChanged)
    LaunchedEffect(controller) {
        val navigator = controller ?: return@LaunchedEffect
        snapshotFlow { navigator.location }
            .collect { location ->
                val locator = location.toLocator()
                latestLocator.value = locator
                // S4: the same emission drives the slider and the TOC highlight. Reading the live
                // navigator location (rather than our own writes) is what makes the controls follow
                // the text in both directions — a page turn, a scroll, a TOC tap and a slider jump
                // all end up here, so there is one source of truth and no second position model.
                navigationState.updatePosition(
                    href = locator.href.toString(),
                    fragment = locator.locations.fragments.firstOrNull(),
                    totalProgression = locator.locations.totalProgression,
                    // M6/T2: the same emission feeds the chapter-position pill. `locations.position`
                    // is Readium's logical position (1-based, stable across font/size/margins),
                    // which is the only "page" a reflowable book has.
                    position = locator.locations.position,
                )
                // S6: the same emission keeps the bookmark button honest. It is the *live* position (not
                // the debounced one handed to the writer below), because the button has to answer "is
                // this page bookmarked" for the page the user is looking at right now.
                bookmarkState.updatePosition(
                    EpubBookmarkPosition(
                        href = locator.href.toString(),
                        progression = locator.locations.progression,
                        position = locator.locations.position,
                    ),
                )
            }
    }

    // S4: the table of contents is read once per publication (it is static) but only *after* the
    // publication is open, which is why this lives here and not in the screen: the screen outlives a
    // failed open and must show "no contents" only for a book that really has none.
    val tableOfContents = remember(publication) { publication.epubTableOfContents() }
    LaunchedEffect(tableOfContents) {
        navigationState.updateTableOfContents(tableOfContents.entries)
    }

    // M6/T2 (S2): the position list, as one count per spine item. `positionsByReadingOrder()` is the
    // only page-like unit Readium offers for reflowable text (see EpubChapterPosition): it walks and
    // measures the whole book, so it runs off the main thread — the same Dispatchers.IO boundary the
    // open path uses — and it is read once per publication, since positions do not depend on the
    // user's font size, margins or theme.
    //
    // WHY the hrefs travel with the counts: the pill counts positions *inside a chapter*, so it needs
    // to know which spine item each count belongs to. A publication without a positions service
    // returns an empty list, which the state reports as "no page numbers" instead of hiding the
    // chapter.
    LaunchedEffect(publication) {
        val byReadingOrder = withContext(Dispatchers.IO) { publication.positionsByReadingOrder() }
        navigationState.updatePositions(
            spineHrefs = publication.readingOrder.map { it.url().toString() },
            positionCountsPerSpineItem = byReadingOrder.map { it.size },
        )
    }

    // S4: the two navigation actions the chrome can trigger. They are installed only while a live
    // controller exists, and removed when this composition (and with it the publication) goes away,
    // so a tap can never reach a closed navigator. `goTo` is suspend, so the jump runs in this
    // composition's scope: leaving the reader cancels a jump in flight, which is the right answer
    // (the navigator it was aiming at is being torn down).
    //
    // M4/T6 adds two more actions to the same block (S5 search, S6 bookmark capture) because they need
    // exactly the same thing: an open publication plus this composition's scope, and they must be torn
    // down with it — a search running against a closed publication would be reading from a container
    // whose streams are gone.
    val scope = rememberCoroutineScope()
    DisposableEffect(controller, publication, tableOfContents) {
        val navigator = controller
        if (navigator == null) {
            onDispose { }
        } else {
            navigationState.jumpToProgression = { progression ->
                scope.launch { navigator.jumpToProgression(publication, progression) }
            }
            navigationState.jumpToEntry = { entry ->
                val link = tableOfContents.link(entry.id)
                if (link != null) {
                    // The normalized link URL is what the navigator keys its resources by; going
                    // through `locatorFromLink` is unnecessary here because a TOC row points at the
                    // start of a resource (plus an anchor), not at a text position.
                    scope.launch { navigator.goTo(link.url()) }
                }
            }
            // S5/S6: both the search panel and the bookmark list carry a serialized locator, because
            // that is what the engine produced and the database stores. Decoding it is this file's job
            // — it is the only one allowed to name Readium types — and a blob that cannot be decoded
            // (a partial write, an older format) leaves the reader where it is instead of crashing.
            navigationState.jumpToLocator = { json ->
                EpubLocatorJson.decode(json)?.let { locator ->
                    scope.launch { navigator.goTo(ReflowableWebGoLocation(locator)) }
                }
            }

            // S5: the search engine, installed as one runner over the open publication. A new query
            // cancels the previous job — that cancellation is also what closes the previous
            // SearchIterator (see EpubTextSearch), so retyping a word cannot leave an iterator walking
            // the book in the background.
            val textSearch = EpubTextSearch(publication) { href -> tableOfContents.title(href) }
            searchState.available = textSearch.isAvailable
            var searchJob: Job? = null
            searchState.runSearch = { query ->
                searchJob?.cancel()
                searchJob = scope.launch {
                    try {
                        // Give a fast typist a moment to finish (
                        // see SEARCH_DEBOUNCE_MS). Cancelling this job cancels this delay.
                        delay(SEARCH_DEBOUNCE_MS)

                        // Collected on the main dispatcher (the flow's work happens on Default), so the
                        // state writes below are ordinary main-thread state updates.
                        textSearch.search(query).collect { batch -> searchState.onBatch(batch) }
                        searchState.onFinished()
                    } catch (cancellation: CancellationException) {
                        // Cancelled by a newer query, by closing the panel, or by leaving the reader:
                        // not a failure to report, and swallowing it here would keep the job alive.
                        throw cancellation
                    } catch (error: Exception) {
                        searchState.onFailed()
                    }
                }
            }
            searchState.cancelSearch = {
                searchJob?.cancel()
                searchJob = null
            }

            // S6: capture the place the user is at *now*. It reads the live locator rather than the
            // debounced one (up to half a second old, or a whole page away right after a page turn),
            // and labels it like a search row: chapter, then text, then file name.
            bookmarkState.captureCurrent = {
                val locator = latestLocator.value
                if (locator == null) {
                    null
                } else {
                    val href = locator.href.toString()
                    EpubBookmarkCandidate(
                        locator = EpubLocatorJson.encode(locator),
                        label = EpubBookmarks.label(
                            chapterTitle = tableOfContents.title(href),
                            snippet = locator.text.highlight,
                            href = href,
                        ),
                    )
                }
            }

            onDispose {
                navigationState.clearJumpHandlers()
                searchJob?.cancel()
                searchJob = null
                searchState.clearHandlers()
                bookmarkState.clearHandlers()
                // S10 (M6/T10b): a request left over would be handled by a screen whose book is closing,
                // and an "activated" id would open a detail sheet over an empty reader.
                annotationState.clearHandlers()
            }
        }
    }

    LaunchedEffect(latestLocator.value) {
        val locator = latestLocator.value ?: return@LaunchedEffect
        delay(POSITION_WRITE_DEBOUNCE_MS)
        if (locator != savedLocator.value) {
            savedLocator.value = locator
            currentOnLocatorChanged.value(locator)
        }
    }

    DisposableEffect(renditionState) {
        onDispose {
            val locator = latestLocator.value
            if (locator != null && locator != savedLocator.value) {
                savedLocator.value = locator
                currentOnLocatorChanged.value(locator)
            }
        }
    }

    // M6/T1 (S1): tap-to-toggle chrome, mirroring the PDF reader. The hook is Readium's *fallback*
    // input listener: the engine's default listener keeps every gesture it handles (edge taps turn
    // pages, links navigate) and forwards only the taps it drops — exactly the taps the PDF reader
    // uses to hide its chrome. A Compose overlay cannot do this: a `pointerInput` node intercepts its
    // whole area even when it consumes nothing (the M5/L3 lesson), so it would steal the pager's
    // swipes. Remembered per rendition and wired through `rememberUpdatedState` so a recomposition
    // during the toggle cannot install a stale callback.
    val currentOnToggleChrome = rememberUpdatedState(onToggleChrome)
    val chromeTapListener = remember(renditionState) {
        EpubChromeTapListener { currentOnToggleChrome.value() }
    }

    // M6/T10b (S10): the stored highlights and notes, drawn as Readium decorations. Keyed on the decoded
    // entries, so it runs when the rows change (a new highlight, a deleted one, an edited note) and never
    // per frame; the tint carries the shape (plain highlight vs note, see EpubAnnotationTints) and the id
    // is the Room row id, which is what a tap resolves back to.
    LaunchedEffect(controller, annotationEntries) {
        val navigator = controller ?: return@LaunchedEffect
        navigator.decorations = annotationEntries.toDecorations()
    }

    // M6/T10b (S10): a tapped highlight opens its row. The event carries the rect and the offset of the
    // tap (Readium 3.4, M6/L22) and this reader deliberately ignores them: the sheet is a modal surface
    // (see EpubAnnotationDetailsSheet), and a popup anchored to a rect that can sit under the top bar, the
    // slider or the anti-spoiler mask would be clamped away from the text it describes.
    val decorationListener = remember(renditionState, annotationState) {
        object : DecorationListener<ReflowableWebDecorationLocation> {
            override fun onDecorationActivated(
                event: DecorationListener.OnActivatedEvent<ReflowableWebDecorationLocation>,
            ) {
                // The id is the annotation row id (set where the decorations are built); anything that is
                // not a number is not ours, so it is ignored instead of crashing.
                event.decoration.id.value.toLongOrNull()?.let(annotationState::onDecorationActivated)
            }
        }
    }

    // M6/T10b (S10): the text-selection toolbar. Readium installs this callback on the WebView and
    // delegates *every* text-selection callback to it (verified in the 3.4.0 bytecode, M6/L22), so the
    // platform's own items are replaced rather than extended: EpubSelectionMenu is the whole menu, and
    // Copy is reimplemented there rather than assumed.
    //
    // WHY the tap is handled here and not in the callback: reading the selection is a suspending call, and
    // finishing the action mode makes Chromium unselect — so the selection is read first, and only then
    // is the mode closed. The callback therefore reports the tap with the mode in hand.
    val selectionContext = LocalContext.current.applicationContext
    val onSelectionAction: (EpubSelectionAction, ActionMode) -> Unit = { action, mode ->
        val navigator = controller
        if (navigator == null) {
            // The book is still opening (or already closing): there is no selection to read.
            mode.finish()
        } else {
            scope.launch {
                val selection = try {
                    navigator.currentSelection()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    // A page that went away mid-selection reports nothing rather than failing the
                    // reader — but it must leave a trace: L39 hid in this swallow until the device
                    // smoke caught it, and "the button does nothing" is all a user could see.
                    Log.w("EpubReaderHost", "text selection read failed", error)
                    null
                }
                mode.finish()

                val text = selection?.text
                if (selection == null || text.isNullOrBlank()) {
                    Log.w("EpubReaderHost", "selection action $action captured nothing to act on")
                }

                if (selection != null && !text.isNullOrBlank()) {
                    when (action) {
                        // The platform's Copy, reimplemented: the custom callback replaced it.
                        EpubSelectionAction.COPY -> copySelection(selectionContext, text)

                        EpubSelectionAction.HIGHLIGHT, EpubSelectionAction.NOTE -> {
                            val locator = selection.location.toLocator()
                            val captured = EpubAnnotationSelection(
                                locator = EpubLocatorJson.encode(locator),
                                selectedText = text,
                            )
                            if (action == EpubSelectionAction.HIGHLIGHT) {
                                annotationState.onSelectionAction(EpubAnnotationIntent.HIGHLIGHT, captured)
                            } else {
                                annotationState.onSelectionAction(EpubAnnotationIntent.NOTE, captured)
                            }
                            // S10: the selection has been captured, so the live one can go — the API
                            // allows it (M6/L22) and leaving the page selected under the sheet that is
                            // about to open would be two competing selections.
                            navigator.clearSelection()
                        }
                    }
                }
            }
        }
    }
    // `rememberUpdatedState` for the same reason as the chrome tap hook: the callback is remembered per
    // rendition, and a recomposition must not leave it calling a stale lambda (a stale one could reach a
    // navigator that has since been replaced).
    val currentOnSelectionAction = rememberUpdatedState(onSelectionAction)
    val textSelectionActionModeCallback = remember(renditionState, selectionContext) {
        EpubTextSelectionActionModeCallback(selectionContext) { action, mode ->
            currentOnSelectionAction.value(action, mode)
        }
    }

    ReflowableWebRendition(
        state = renditionState,
        modifier = modifier.fillMaxSize(),
        inputListener = defaultInputListener(
            renditionState.controller,
            fallbackListener = chromeTapListener,
        ),
        decorationListener = decorationListener,
        textSelectionActionModeCallback = textSelectionActionModeCallback,
    )
}

/**
 * The decoded annotations as Readium decorations, keyed by resource href (which is how the 3.4 decoration
 * controller groups them, M6/L22).
 *
 * WHY a stored locator is decoded again here instead of travelling as a `Locator`: the rows come from Room
 * as JSON — that is the whole persistence model — and the only value that survives a font, margin or screen
 * change is the one Readium itself serialized. `ReflowableWebDecorationLocation(locator)` rebuilds the range
 * from exactly that blob.
 *
 * A row whose locator no longer decodes is skipped: the list already dropped it (see
 * [EpubAnnotations.entries]), and a decoration that cannot be built must not take the whole set down.
 */
private fun List<EpubAnnotationEntry>.toDecorations():
    PersistentMap<String, PersistentList<Decoration<ReflowableWebDecorationLocation>>> {
    val byHref = mutableMapOf<String, MutableList<Decoration<ReflowableWebDecorationLocation>>>()

    for (entry in this) {
        val locator = EpubLocatorJson.decode(entry.locator) ?: continue
        // nullable: Readium rebuilds a range only from a locator that carries what it needs (the text
        // quote of the selection), so an older or foreign blob can decode and still not be drawable.
        val location = ReflowableWebDecorationLocation(locator) ?: continue
        val decoration = Decoration<ReflowableWebDecorationLocation>(
            // The row id as the decoration id: a tap arrives as this string, and it is what the detail
            // sheet resolves against the list the screen already observes.
            id = Decoration.Id(entry.id.toString()),
            location = location,
            style = Decoration.Style.Highlight(
                tint = EpubAnnotationTints.of(entry.note),
                // An inactive decoration is drawn but never reported as tapped, so every annotation has
                // to be activatable — that tap is the only way to read a note or delete a highlight.
                isActive = true,
            ),
        )
        byHref.getOrPut(locator.href.toString()) { mutableListOf() }.add(decoration)
    }

    return byHref.mapValues { (_, decorations) -> decorations.toPersistentList() }.toPersistentMap()
}

/**
 * S10's Copy, reimplemented because the custom selection callback replaces the platform's items.
 *
 * The feedback matters: from API 33 the system shows its own "copied" toast, and below that a Copy that
 * answers nothing reads as a button that did not work.
 */
private fun copySelection(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.app_name), text))

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, R.string.epub_reader_selection_copied, Toast.LENGTH_SHORT).show()
    }
}

/**
 * The publication's table of contents in the two forms the reader needs.
 *
 * [entries] is what the drawer renders (flat, with depth). [links] maps an entry's id back to the
 * Readium `Link` it came from, which is what a tap navigates to: the tree is converted once, at open
 * time, instead of re-walking and re-resolving hrefs on every tap.
 */
private class EpubToc(
    val entries: List<EpubTocEntry>,
    private val links: Map<Int, Link>,
) {
    fun link(id: Int): Link? = links[id]

    /**
     * The title of the TOC entry that owns [href], or null when the table of contents has none.
     *
     * Used to label search results and bookmarks (M4/T6): both describe a *place*, and the chapter is
     * what a reader recognises it by. Reuses [EpubTableOfContents.currentIndex], so the three href
     * notations that comparison already reconciles are reconciled here too.
     */
    fun title(href: String): String? {
        val index = EpubTableOfContents.currentIndex(entries, href) ?: return null
        return entries.getOrNull(index)?.title
    }
}

/**
 * Maps Readium's `tableOfContents` tree onto the pure [EpubTocNode] model (M4/T4, S4).
 *
 * The mapping is deliberately trivial and lives here rather than in the pure helpers: it is the only
 * place that touches Readium types, so everything else about the TOC (order, depth, which row is
 * current) stays testable on the JVM.
 */
private fun Publication.epubTableOfContents(): EpubToc {
    val links = mutableMapOf<Int, Link>()
    var nextId = 0

    fun nodes(level: List<Link>): List<EpubTocNode> = level.map { link ->
        val id = nextId++
        links[id] = link
        val href = link.url().toString()
        EpubTocNode(
            id = id,
            // A nav entry without a title is legal but unreadable. Falling back to the file name keeps
            // the row identifiable and tappable instead of printing an empty line.
            title = link.title?.trim()?.takeIf { it.isNotEmpty() }
                ?: href.substringAfterLast('/'),
            href = href,
            children = nodes(link.children),
        )
    }

    return EpubToc(
        entries = EpubTableOfContents.flatten(nodes(tableOfContents)),
        links = links,
    )
}

/**
 * Jumps to [progression] (0..1 of the whole book), the S4 slider action.
 *
 * Primary path: `Publication.locateProgression` (the `LocatorService`, which walks the position list
 * Readium computed when the book was opened). It returns a real text position, so the jump lands where
 * the user pointed at instead of at the nearest chapter start — and, being a `Locator`, it can be fed
 * straight into the navigator.
 *
 * Fallback (a publication without a positions service, where `locateProgression` returns null): the
 * spine resource that starts at or before the requested point, chosen by [EpubProgress.readingOrderIndex].
 * It is an approximation — resources have very different lengths — but it always lands inside the
 * book, which is the property that matters when the exact position is unknowable.
 */
private suspend fun ReflowableWebRenditionController.jumpToProgression(
    publication: Publication,
    progression: Double,
) {
    val locator = publication.locateProgression(progression)
    if (locator != null) {
        goTo(ReflowableWebGoLocation(locator))
        return
    }

    val readingOrder = publication.readingOrder
    val index = EpubProgress.readingOrderIndex(progression, readingOrder.size)
    readingOrder.getOrNull(index)?.let { link -> goTo(link.url()) }
}

/**
 * State of the EPUB reader: a three-way switch, not a boolean, so errors stay explainable (S7).
 */
internal sealed interface EpubOpenResult {

    data object Loading : EpubOpenResult

    /**
     * The publication is kept so the screen can close it: [ReflowableWebRenditionState] holds
     * references into the publication's container but does not own its lifecycle.
     */
    class Ready(
        val publication: Publication,
        val renditionState: ReflowableWebRenditionState,
    ) : EpubOpenResult

    class Failed(val failure: EpubOpenFailure) : EpubOpenResult
}

/**
 * Opens Readium publications from SAF URIs for the EPUB reader.
 *
 * Why a plain class instead of hiding this inside the composable: the open sequence (asset →
 * publication → rendition state) is the part T1 was proving, so it stays readable in one place and
 * independently reviewable.
 *
 * The pipeline is fixed by Readium 3.x:
 *  1. [AssetRetriever] turns a URL into an [org.readium.r2.shared.util.asset.Asset]. Its default
 *     resource factory already understands the `content://` scheme, so a SAF URI needs no
 *     FileDescriptor juggling — this is the 3.x API for opening from a ContentResolver.
 *  2. [PublicationOpener] parses that asset into a [Publication] (EPUB parser included).
 *  3. [ReflowableWebRenditionFactory] turns the publication into a Compose rendition state.
 */
internal class ReadiumEpubOpener(
    private val application: Application,
    contentResolver: ContentResolver,
) {

    /**
     * Readium only uses HTTP for remote publications and remote fonts/images. We open local
     * files, so the default client is never exercised — but the API requires one.
     */
    private val httpClient = DefaultHttpClient()

    private val assetRetriever = AssetRetriever(contentResolver, httpClient)

    private val publicationOpener = PublicationOpener(
        DefaultPublicationParser(
            context = application,
            httpClient = httpClient,
            assetRetriever = assetRetriever,
            // PDF stays on PdfRenderer (PRD decision D3): no readium-adapter-pdfium, and
            // readium-lcp is never added (S7: private binary + account).
            pdfFactory = null,
        ),
    )

    /**
     * Opens [uri] and, on success, hands back a publication the caller owns.
     *
     * @param settings the reading settings (M4/T5, S3): they are baked into the navigator's *first*
     *   preferences, so the book never flashes in the publisher's styling before the screen's effect
     *   catches up. This includes the reading mode (S1) — paginated is not a special case, it is just
     *   `scroll = false`.
     * @param storedLocator the `books.locator` blob (S2/R13): the position the book resumes at. Null
     *   (never opened, or an unreadable blob) means "start at the beginning".
     */
    suspend fun open(
        uri: String,
        settings: ReaderSettings,
        storedLocator: String? = null,
    ): EpubOpenResult = withContext(Dispatchers.IO) {
        if (uri.isBlank()) return@withContext EpubOpenResult.Failed(EpubOpenFailure.MISSING_URI)

        // SAF hands us the URI as a string in the Book row; Readium wants an absolute,
        // hierarchical URL. A content:// URI is both, so this is a validation step.
        val url = AbsoluteUrl(uri)
            ?: return@withContext EpubOpenResult.Failed(EpubOpenFailure.MISSING_URI)

        val asset = assetRetriever.retrieve(url).getOrNull()
            ?: return@withContext EpubOpenResult.Failed(EpubOpenFailure.UNREADABLE)

        val publication = publicationOpener
            .open(asset, allowUserInteraction = false)
            .getOrNull()
            ?: return@withContext EpubOpenResult.Failed(EpubOpenFailure.UNSUPPORTED)

        // From here the Publication is ours, and *every* way out of the block below — an S7
        // rejection, a rendition that cannot be built, a cancellation thrown by the coroutine while
        // positions are computed — must close it. Verifier advisory A2 (M4/T1): the spike checked
        // `isActive` once, which left a window where a cancellation between creation and hand-off
        // leaked an open container (and its file descriptors) per abandoned open. A try/finally with
        // a single hand-off flag closes that window structurally instead of by inspection.
        var handedOff = false
        try {
            // S7: Readium does not throw on LCP-protected files, it just flags the publication as
            // restricted. Checking it here keeps the DRM decision where the publication is created.
            if (publication.isRestricted) {
                return@withContext EpubOpenResult.Failed(EpubOpenFailure.DRM_RESTRICTED)
            }

            // Null means "not a reflowable EPUB": fixed layout, empty spine, or a missing positions
            // service. The factory validates all of that for us, so we do not duplicate the rules.
            val factory = ReflowableWebRenditionFactory(application, publication)
                ?: return@withContext EpubOpenResult.Failed(EpubOpenFailure.RENDITION_UNAVAILABLE)

            // Positions are computed here (I/O heavy: it walks the whole book), which is why this
            // whole function runs on Dispatchers.IO.
            //
            // `initialLocation` is the resume (S2/R13): the navigator is created *at* the stored
            // position instead of being told to go there afterwards, which is what keeps a resume
            // exact — a reflowable position has no page to scroll to.
            val renditionState = factory
                .createRenditionState(
                    initialPreferences = settings.toReadiumPreferences(),
                    initialLocation = EpubLocatorJson.decode(storedLocator)
                        ?.let(::ReflowableWebGoLocation),
                )
                .getOrNull()
                ?: return@withContext EpubOpenResult.Failed(EpubOpenFailure.RENDITION_UNAVAILABLE)

            // The screen may have been closed while the book was parsing (produceState cancels us).
            // The caller cannot receive a value from a cancelled coroutine, so report it instead of
            // pretending the open succeeded.
            if (!currentCoroutineContext().isActive) {
                return@withContext EpubOpenResult.Failed(EpubOpenFailure.CANCELLED)
            }

            handedOff = true
            return@withContext EpubOpenResult.Ready(publication, renditionState)
        } finally {
            if (!handedOff) publication.close()
        }
    }
}
