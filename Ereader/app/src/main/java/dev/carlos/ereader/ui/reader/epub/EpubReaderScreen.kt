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
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.ui.reader.ImmersiveReadingEffect

/**
 * Reflowable EPUB reader (M4/T2): the screen the library opens for an `.epub` file.
 *
 * Two specs meet here:
 * - **S1** — "EPUB (reflowable) rendering: paginated mode and scroll mode". The rendition itself is
 *   Readium's Compose navigator ([EpubReaderHost]); this screen adds the chrome action that switches
 *   between its two layouts.
 * - **S7** — a file we cannot read says *why*. The messages live in `strings.xml` and are mapped by
 *   [EpubOpenFailure], one case per situation.
 *
 * WHAT is deliberately missing (other M4 tasks own it, so the seams stay visible):
 * - T3 persists the reading position — [EpubReaderHost] already exposes `onLocatorChanged` for it.
 * - T4 adds the TOC and the progress slider; both hang off the same navigator controller, which
 *   [EpubReaderHost] keeps alive.
 * - T5 replaces the in-memory [EpubReadingMode] with persisted reading settings (S3) and will use
 *   the same `LaunchedEffect` that applies the mode today.
 *
 * @param book the latched library snapshot of the tapped book
 *   (see [dev.carlos.ereader.ui.reader.rememberBookSnapshot]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpubReaderScreen(
    book: Book?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // S3/R17: full-screen reading, shared with the PDF reader. Scoped to this screen, so leaving it
    // (back to the library, or the book failing to open) always restores the system bars.
    ImmersiveReadingEffect()

    // S1: which layout the user is reading in. Saveable, so a rotation does not silently throw the
    // book back into paginated mode; in-memory because persisting preferences per book is T5/M4 (S3)
    // — and because the default (paginated) is the one a paper book implies.
    var mode by rememberSaveable { mutableStateOf(EpubReadingMode.PAGINATED) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            // Unlike the PDF reader, this bar does not hide on tap. The rendition already consumes
            // taps itself (Readium routes them to a HyperlinkListener/InputListener we would have to
            // intercept), so a tap-to-hide bar here would fight the engine for the same gesture.
            // Immersive mode still reclaims the system bars, which is the real screen real estate.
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
                actions = {
                    // The icon and the label describe what the tap *does* (switch to the other
                    // mode), not the current state: an action button that reads "scroll" while the
                    // book is already scrolling is the classic way to make a toggle unusable.
                    IconButton(onClick = { mode = mode.toggled() }) {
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
        },
    ) { innerPadding ->
        val contentModifier = Modifier
            .padding(innerPadding)
            .fillMaxSize()
        val current = book
        if (current == null || current.uri.isBlank()) {
            // No file to read (the row vanished between the tap and the open, or the scan recorded a
            // book without a URI): S7 wants that explained, not a crash and not an empty page.
            EpubErrorState(failure = EpubOpenFailure.MISSING_URI, modifier = contentModifier)
        } else {
            EpubReaderHost(
                book = current,
                mode = mode,
                // T3 will pass its persistence callback here. T2 only wires the seam.
                onLocatorChanged = {},
                modifier = contentModifier,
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
