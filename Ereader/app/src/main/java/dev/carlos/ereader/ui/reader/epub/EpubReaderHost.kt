// Readium's Compose navigator is still marked experimental upstream (M4/L3-c). Opting in once at
// the file level keeps the annotation noise out of every declaration that touches its types.
@file:OptIn(ExperimentalReadiumApi::class)

package dev.carlos.ereader.ui.reader.epub

import android.app.Application
import android.content.ContentResolver
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.carlos.ereader.model.Book
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.readium.navigator.web.reflowable.ReflowableWebRendition
import org.readium.navigator.web.reflowable.ReflowableWebRenditionController
import org.readium.navigator.web.reflowable.ReflowableWebRenditionFactory
import org.readium.navigator.web.reflowable.ReflowableWebRenditionState
import org.readium.navigator.web.reflowable.preferences.ReflowableWebPreferences
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.isRestricted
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
 * side (title, back, mode toggle, error layout). The split is what makes the lifecycle rules below
 * readable — and the lifecycle is the fragile part, since the alpha navigator (M4/L3-c) has no
 * `dispose()`: whoever created the [Publication] must close it.
 *
 * @param mode the layout the user is reading in (S1); changes are applied to the live navigator.
 * @param onLocatorChanged T3 seam: receives the reading position as a Readium [Locator] whenever it
 *   changes (a reflowable position is text-relative, so it survives font/size changes; T3 persists
 *   it, T4/T5 reuse it). Unused in T2 — wired but not persisted, see the seams note in the screen.
 */
@Composable
internal fun EpubReaderHost(
    book: Book,
    mode: EpubReadingMode,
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
            opened = opener.open(book.uri, mode)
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
            mode = mode,
            onLocatorChanged = onLocatorChanged,
            modifier = modifier,
        )
    }
}

/**
 * The live rendition plus the two observation effects it needs.
 *
 * Split from its caller so the [DisposableEffect] above cannot be recomposed away by a preference
 * change: the publication's lifetime and the navigator's configuration are different concerns.
 */
@Composable
private fun ReadyRendition(
    renditionState: ReflowableWebRenditionState,
    mode: EpubReadingMode,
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

    // S1: the reading mode is a navigator preference, not a second navigator. Readium resolves the
    // preferences into the CSS/layout it serves, so writing the flag is what switches a live book
    // between a pager and a scroller — no reopen, and the reading position is preserved.
    LaunchedEffect(controller, mode) {
        val navigator = controller ?: return@LaunchedEffect
        // Assigning an identical value would be a no-op state write, but skipping it keeps the
        // "only the user's own toggle reflows the text" property visible in the debugger.
        if (navigator.preferences.scroll != mode.isScroll) {
            navigator.preferences = navigator.preferences.copy(scroll = mode.isScroll)
        }
    }

    // T3 seam: the position the user is reading, re-emitted whenever Readium updates it. Nothing is
    // persisted in T2 (T3 owns the Room column and the save/restore policy); the hook exists so T3
    // does not have to reach into the navigator from the navigation graph.
    //
    // The callback is read through a holder because the collector outlives a recomposition: keying
    // the effect on the lambda would restart the flow every time the caller passed a new instance.
    val currentOnLocatorChanged = rememberUpdatedState(onLocatorChanged)
    LaunchedEffect(controller) {
        val navigator = controller ?: return@LaunchedEffect
        snapshotFlow { navigator.location }
            .collect { location -> currentOnLocatorChanged.value(location.toLocator()) }
    }

    ReflowableWebRendition(
        state = renditionState,
        modifier = modifier.fillMaxSize(),
    )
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
     * @param mode initial reading mode (S1): it is baked into the navigator's first preferences so
     *   the book never flashes in the other layout before the screen's effect catches up.
     */
    suspend fun open(uri: String, mode: EpubReadingMode): EpubOpenResult = withContext(Dispatchers.IO) {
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
            val renditionState = factory
                .createRenditionState(
                    initialPreferences = ReflowableWebPreferences(scroll = mode.isScroll),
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
