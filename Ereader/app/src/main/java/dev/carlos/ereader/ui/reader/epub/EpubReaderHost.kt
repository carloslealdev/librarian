// Readium's Compose navigator is still marked experimental upstream (M4/L3-c). Opting in once at
// the file level keeps the annotation noise out of every declaration that touches its types.
@file:OptIn(ExperimentalReadiumApi::class)

package dev.carlos.ereader.ui.reader.epub

import android.app.Application
import android.content.ContentResolver
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.model.Book
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.readium.navigator.web.reflowable.ReflowableWebRendition
import org.readium.navigator.web.reflowable.ReflowableWebRenditionFactory
import org.readium.navigator.web.reflowable.ReflowableWebRenditionState
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.isRestricted
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

/**
 * M4/T1 SPIKE — the smallest proof that Readium 3.4.0 renders a reflowable EPUB here.
 *
 * The real screen (S1 paginated/scroll toggle, S3 settings, S4 TOC, S7 DRM message) is M4/T2.
 * This host does exactly two things: open the book from its SAF `content://` URI and display the
 * Readium Compose rendition of it. Everything else is intentionally absent so the spike proves the
 * toolchain and the engine, not a UI.
 *
 * @param book the latched library snapshot of the tapped book (see [dev.carlos.ereader.ui.reader.rememberBookSnapshot]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpubReaderHost(
    book: Book,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // Readium 3.x needs an Application (it serves the publication through a local WebView server),
    // not an Activity — passing the Activity would leak it for as long as the rendition lives.
    val application = context.applicationContext as Application
    val opener = remember(application, context.contentResolver) {
        ReadiumEpubOpener(application, context.contentResolver)
    }

    // Opening a publication parses the OPF, the spine and the position list: it reads and unzips
    // the whole book, so it must never run on the main thread. produceState gives us the
    // cancellation that a screen exit needs for free.
    val result by produceState<EpubOpenResult>(initialValue = EpubOpenResult.Loading, book.uri) {
        value = opener.open(book.uri)
    }

    // A Publication owns the ContentResolver streams of the EPUB container. Closing it when this
    // destination leaves the back stack is the only teardown the alpha navigator gives us: the
    // rendition state has no close()/dispose() API of its own (reported in the T1 notes).
    DisposableEffect(result) {
        val publication = (result as? EpubOpenResult.Ready)?.publication
        onDispose { publication?.close() }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(text = book.title, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            // TODO(M4/T2): use R.string.back once the real screen owns the app bar.
                            contentDescription = "Back",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize(),
        ) {
            when (val state = result) {
                EpubOpenResult.Loading ->
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))

                is EpubOpenResult.Ready ->
                    RenderReflowableRendition(state = state.renditionState)

                is EpubOpenResult.Failed ->
                    Text(
                        text = state.reason.userMessage,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                    )
            }
        }
    }
}

/**
 * The actual S1 proof: Readium's Compose reflowable rendition, filling the available space.
 *
 * Split into its own composable so the T2 screen can reuse it once it owns the surrounding UI.
 */
@Composable
private fun RenderReflowableRendition(
    state: ReflowableWebRenditionState,
    modifier: Modifier = Modifier,
) {
    ReflowableWebRendition(
        state = state,
        modifier = modifier.fillMaxSize(),
    )
}

/** State of the spike screen: a three-way switch, not a boolean, so errors stay explainable. */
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

    class Failed(val reason: Reason) : EpubOpenResult {

        /** Why the book could not be shown. Mapped to a user message here, to S7 UX in T2. */
        enum class Reason(val userMessage: String) {
            // TODO(M4/T2): move these messages into strings.xml (the S7 wording lives in T2).
            MissingUri("This book has no file yet."),
            Unreadable("The file could not be read."),
            Unsupported("This file is not a supported EPUB."),
            Restricted("This book is protected by DRM and cannot be opened."),
            RenditionUnavailable("This EPUB cannot be rendered by the reader."),
            Cancelled("Opening was cancelled."),
        }
    }
}

/**
 * Opens Readium publications from SAF URIs for the EPUB reader.
 *
 * Why a plain class instead of hiding this inside the composable: the open sequence (asset →
 * publication → rendition state) is the part the spike is proving, so it stays readable in one
 * place, and T2 can reuse it unchanged.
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

    suspend fun open(uri: String): EpubOpenResult = withContext(Dispatchers.IO) {
        if (uri.isBlank()) return@withContext EpubOpenResult.Failed(EpubOpenResult.Failed.Reason.MissingUri)

        // SAF hands us the URI as a string in the Book row; Readium wants an absolute,
        // hierarchical URL. A content:// URI is both, so this is a validation step.
        val url = AbsoluteUrl(uri)
            ?: return@withContext EpubOpenResult.Failed(EpubOpenResult.Failed.Reason.MissingUri)

        val asset = assetRetriever.retrieve(url).getOrNull()
            ?: return@withContext EpubOpenResult.Failed(EpubOpenResult.Failed.Reason.Unreadable)

        val publication = publicationOpener
            .open(asset, allowUserInteraction = false)
            .getOrNull()
            ?: return@withContext EpubOpenResult.Failed(EpubOpenResult.Failed.Reason.Unsupported)

        // S7: Readium does not throw on LCP-protected files, it just flags the publication as
        // restricted. Checking it here keeps the DRM decision where the publication is created.
        if (publication.isRestricted) {
            publication.close()
            return@withContext EpubOpenResult.Failed(EpubOpenResult.Failed.Reason.Restricted)
        }

        // Null means "not a reflowable EPUB": fixed layout, empty spine, or a missing positions
        // service. The factory validates all of that for us, so we do not duplicate the rules.
        val factory = ReflowableWebRenditionFactory(application, publication)
            ?: run {
                publication.close()
                return@withContext EpubOpenResult.Failed(EpubOpenResult.Failed.Reason.RenditionUnavailable)
            }

        val renditionState = factory.createRenditionState().getOrNull()
            ?: run {
                publication.close()
                return@withContext EpubOpenResult.Failed(EpubOpenResult.Failed.Reason.RenditionUnavailable)
            }

        // The screen may have been closed while the book was parsing (produceState cancels us).
        // Nothing downstream would ever close this publication, so the cancellation is handled
        // here instead of leaking an open container per abandoned open.
        if (!currentCoroutineContext().isActive) {
            publication.close()
            return@withContext EpubOpenResult.Failed(EpubOpenResult.Failed.Reason.Cancelled)
        }

        EpubOpenResult.Ready(publication, renditionState)
    }
}
