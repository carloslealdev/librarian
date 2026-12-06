package dev.carlos.ereader.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import dev.carlos.ereader.ui.reader.pdf.PdfPageRange
import dev.carlos.ereader.ui.reader.pdf.PdfReadingPosition

/**
 * Page slider of the PDF reader (M3/T4, the PDF flavor of PRD R15's progress slider).
 *
 * WHY a slider over the pager's range instead of a percentage slider: the user is choosing a page,
 * not an amount of book. One slider unit is one page ([PdfReadingPosition.sliderValue]), so the
 * label, the thumb and the jump target all speak the same language.
 *
 * Synchronisation is two-way and deliberately asymmetric:
 * - pager -> slider happens on every recomposition, so a swipe or a fling moves the thumb;
 * - slider -> pager only fires when the finger is released. Dragging a slider while the pager
 *   simultaneously scrolls to every intermediate page would re-rasterize pages under the thumb and
 *   fight the gesture; committing once on release is both smoother and enough to "jump to any page".
 *
 * Callers must pass `pageCount > 1`: a single-page document has nowhere to jump, and a slider with a
 * zero-width range divides by zero inside Compose. The reader hides the slider in that case.
 */
@Composable
fun ReaderPageSlider(
    pageCount: Int,
    currentPage: Int,
    onPageSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // The finger owns the value while it is down (`NaN` = not dragging). Syncing from the pager
    // mid-drag would snap the thumb back under the finger.
    var dragValue by remember { mutableStateOf(Float.NaN) }
    // The page the finger picked, kept until the pager reports it: without this the thumb would jump
    // back to the old page for one frame, because `scrollToPage` is asynchronous.
    var pendingPage by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(currentPage, pendingPage) {
        if (pendingPage != null && pendingPage == currentPage) pendingPage = null
    }

    val value = if (dragValue.isNaN()) {
        PdfReadingPosition.sliderValue(pendingPage ?: currentPage, pageCount)
    } else {
        dragValue
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        shape = RoundedCornerShape(16.dp),
        // Translucent: the page stays visible behind the slider, the way an overlay should behave.
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val sliderDescription = stringResource(R.string.pdf_reader_page_slider)
            Slider(
                value = value,
                onValueChange = { dragValue = it },
                onValueChangeFinished = {
                    val target = PdfReadingPosition.pageFromSlider(dragValue, pageCount)
                    dragValue = Float.NaN
                    pendingPage = target
                    onPageSelected(target)
                },
                // Exactly one step per page: the slider cannot land between two pages.
                valueRange = 0f..(pageCount - 1).toFloat(),
                modifier = Modifier
                    .weight(1f)
                    // TalkBack reads a slider as a bare percentage range, which is meaningless for a
                    // paged book; the description comes from strings.xml so translations stay in one
                    // place (S5: every user-facing string is externalised).
                    .semantics { contentDescription = sliderDescription },
            )
            Text(
                text = PdfPageRange.label(
                    currentPage = PdfReadingPosition.pageFromSlider(value, pageCount),
                    pageCount = pageCount,
                ),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.End,
                // Fixed width floor: the label changes from "1 / 9" to "120 / 120" while dragging, and
                // a label that grows would resize the slider under the thumb.
                modifier = Modifier.widthIn(min = 76.dp),
            )
        }
    }
}
