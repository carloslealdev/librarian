package dev.carlos.ereader.ui.shelves

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints as LayoutConstraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import dev.carlos.ereader.R
import dev.carlos.ereader.model.Book
import dev.carlos.ereader.model.BookFormat
import dev.carlos.ereader.model.ShelfBook
import dev.carlos.ereader.model.ShelfDisplayMode
import dev.carlos.ereader.ui.theme.LocalAppDarkTheme

/**
 * The cozy bookcase of the active shelf (M9/T5, S5): boards of books standing on a ledge of the shelf's
 * palette, some showing their spine and some their front cover (S6's per-link mode).
 *
 * WHAT it translates from the user's Stitch reference (`design/bookshelves/code.html`):
 *  - the alcove plate (`shelf-terracotta-soft` and friends) is `ShelfPanel` in `BookshelvesScreen`, painted
 *    in the active palette's container colour;
 *  - each row is a board: books standing on their bottom edge (`Alignment.Bottom`), a ledge under them
 *    painted in the palette's board colour with a darker lip (the reference's `bg-shelf-ledge` +
 *    `border-b-4 border-shelf-ledge-lip`, but tinted by the shelf's palette as S2/S5 require);
 *  - a spine is a narrow, tall block in one of the reference's six leathers with the title written
 *    bottom-to-top between two bands, leaning at one of several heights;
 *  - a cover is the library's own 2:3 box, whole cover (`ContentScale.Fit`), with the reference's title
 *    strip along its foot;
 *  - a book's leather and height come from its stable id (`spineToneFor`, `spineHeightDp`), so a shelf
 *    looks the same after a restart and two spines rarely match.
 *
 * WHAT it drops from the reference, and why: the reference's hard-coded Spanish sample library and its
 * "favourite" heart, the genre name, the page count and the automatic "quick add a random book" footer —
 * this app has a real library, no favourites model and no page counts, so inventing them would be a lie.
 * The reference's fixed 4-books-per-row slicing is replaced by the pure packing rule (`packShelfRows`),
 * which measures the actual widths and the actual board.
 *
 * WHY lazy: a shelf may hold the whole library. The boards are `LazyColumn` items keyed by their first
 * book, the packing is remembered per `(books, width)` rather than recomputed in composition, and the
 * books on a board are plain children of one `Row` — so one changed link recomposes one row, never the
 * whole shelf, and scrolling never re-measures what is off screen.
 */
@Composable
fun ShelfBookcase(
    shelfBooks: List<ShelfBook>,
    colors: ShelfColors,
    onBookClick: (Book) -> Unit,
    onBookLongClick: (ShelfBook) -> Unit,
    modifier: Modifier = Modifier,
) {
    val darkTheme = LocalAppDarkTheme.current
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // The board's usable width: the plate's padding and each row's own side padding come off the
        // measured width. Remembered on (books, width) so a scroll frame re-uses the same rows.
        val innerWidthDp = (
            maxWidth -
                ShelfBookcaseMetrics.PANEL_PADDING_DP.dp * 2 -
                ShelfBookcaseMetrics.ROW_HORIZONTAL_PADDING_DP.dp * 2
            ).value
        val rows = remember(shelfBooks, maxWidth) {
            packShelfRows(books = shelfBooks, availableWidthDp = innerWidthDp)
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = ShelfBookcaseMetrics.PANEL_PADDING_DP.dp,
                vertical = ShelfBookcaseMetrics.PANEL_PADDING_DP.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(ShelfBookcaseMetrics.ROW_GAP_DP.dp),
        ) {
            items(
                items = rows,
                key = { row -> row.first().book.id },
            ) { row ->
                ShelfBoardRow(
                    row = row,
                    colors = colors,
                    darkTheme = darkTheme,
                    onBookClick = onBookClick,
                    onBookLongClick = onBookLongClick,
                )
            }
        }
    }
}

/** One board: its books standing on a ledge (S5). */
@Composable
private fun ShelfBoardRow(
    row: List<ShelfBook>,
    colors: ShelfColors,
    darkTheme: Boolean,
    onBookClick: (Book) -> Unit,
    onBookLongClick: (ShelfBook) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ShelfBookcaseMetrics.ROW_HORIZONTAL_PADDING_DP.dp)
                .heightIn(min = ShelfBookcaseMetrics.ROW_MIN_HEIGHT_DP.dp),
            horizontalArrangement = Arrangement.spacedBy(ShelfBookcaseMetrics.BOOK_GAP_DP.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            row.forEach { shelfBook ->
                when (shelfBook.displayMode) {
                    ShelfDisplayMode.SPINE -> SpineBook(
                        shelfBook = shelfBook,
                        darkTheme = darkTheme,
                        onClick = { onBookClick(shelfBook.book) },
                        onLongClick = { onBookLongClick(shelfBook) },
                    )

                    ShelfDisplayMode.COVER -> CoverBook(
                        shelfBook = shelfBook,
                        onClick = { onBookClick(shelfBook.book) },
                        onLongClick = { onBookLongClick(shelfBook) },
                    )
                }
            }
        }
        ShelfBoard(color = colors.board, lipColor = colors.boardLip)
    }
}

/**
 * The wooden ledge a board's books stand on. A graphic with no text, so its fixed thickness cannot clip
 * anything at fontScale 2.0 — it is named in `AccessibilityContractTest.allowedFixedHeights` for that
 * reason.
 */
@Composable
private fun ShelfBoard(color: Color, lipColor: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ShelfBookcaseMetrics.ROW_HORIZONTAL_PADDING_DP.dp)
            .height(ShelfBookcaseMetrics.BOARD_HEIGHT_DP.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(color)
            .drawWithContent {
                drawContent()
                val lipPx = ShelfBookcaseMetrics.BOARD_LIP_DP.dp.toPx()
                drawRect(
                    color = lipColor,
                    topLeft = Offset(0f, size.height - lipPx),
                    size = Size(size.width, lipPx),
                )
            },
    )
}

/**
 * One book standing as a spine: a narrow leather block with the title along it.
 *
 * The title is real text (not a picture): it is drawn bottom-to-top by [verticalSpineText], grows the
 * spine's height with its own length up to a font-scale-aware budget, and is ellipsized beyond that —
 * so nothing is clipped at fontScale 2.0 and TalkBack reads the title the spine shows.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpineBook(
    shelfBook: ShelfBook,
    darkTheme: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val spine = SpinePaletteColors.of(spineToneFor(shelfBook.book.id), darkTheme)
    // The length budget grows with the system font size: a bigger font needs more room for the same
    // title, not a clipped one.
    val titleBudgetPx = with(LocalDensity.current) {
        (ShelfBookcaseMetrics.SPINE_TEXT_MAX_DP * fontScale).dp.roundToPx()
    }
    Column(
        modifier = Modifier
            .width(ShelfBookcaseMetrics.SPINE_WIDTH_DP.dp)
            .heightIn(min = spineHeightDp(shelfBook.book.id).dp)
            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
            .background(spine.plate)
            .combinedClickable(
                onLongClickLabel = stringResource(R.string.shelves_book_options),
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Spacer(modifier = Modifier.fillMaxWidth().height(2.dp).background(spine.band))
        Text(
            text = shelfBook.book.title,
            style = MaterialTheme.typography.labelMedium,
            color = spine.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .graphicsLayer { rotationZ = -90f }
                .verticalSpineText(titleBudgetPx),
        )
        Spacer(modifier = Modifier.fillMaxWidth().height(2.dp).background(spine.band))
    }
}

/**
 * One book standing front-facing: the library's own 2:3 cover box, the whole cover inside it
 * (`ContentScale.Fit`), with the reference's title strip along the foot so a cover still says what it is.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CoverBook(
    shelfBook: ShelfBook,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(ShelfBookcaseMetrics.COVER_WIDTH_DP.dp)
            .aspectRatio(ShelfBookcaseMetrics.COVER_ASPECT_RATIO)
            .clip(RoundedCornerShape(6.dp))
            .combinedClickable(
                onLongClickLabel = stringResource(R.string.shelves_book_options),
                onLongClick = onLongClick,
                onClick = onClick,
            ),
    ) {
        ShelfCover(
            book = shelfBook.book,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.88f))
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            Text(
                text = shelfBook.book.title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.inverseOnSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * A book's cover image, decoded from the cached cover file the library grid also reads (M2, S4).
 *
 * WHY it mirrors `LibraryScreen.BookCover` instead of sharing it: `ui/library` is out of T5's edit
 * surface and its cover is private; the approach is kept identical — the cached file decoded once per
 * path, and the library's own format-coloured placeholder with the title's initial when there is no
 * cover yet — so a cover looks the same in both sections without editing the library.
 */
@Composable
internal fun ShelfCover(
    book: Book,
    modifier: Modifier = Modifier,
) {
    val cover = book.coverPath?.let { path ->
        remember(path) { runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
    }
    if (cover != null) {
        Image(
            bitmap = cover.asImageBitmap(),
            // Decorative: the title strip below the cover (and the spine reader's own text) names the book.
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier.clip(RoundedCornerShape(6.dp)),
        )
        return
    }
    val container = when (book.format) {
        BookFormat.EPUB -> MaterialTheme.colorScheme.primaryContainer
        BookFormat.PDF -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val onContainer = when (book.format) {
        BookFormat.EPUB -> MaterialTheme.colorScheme.onPrimaryContainer
        BookFormat.PDF -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(container),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = book.title.take(1),
            style = MaterialTheme.typography.headlineSmall,
            color = onContainer,
        )
    }
}

/**
 * Lays the spine's title out across the spine by swapping the measured axes: the label is measured as a
 * horizontal line as long as the spine can offer vertically, and the parent is told to reserve the text's
 * line height across and its length along the spine.
 *
 * WHY a custom layout instead of `Modifier.rotate`: a rotation does not change the box Compose reserves,
 * so the spine would stay one text line tall and the title would spill over its neighbours. Here the
 * spine's *height* follows the title (up to [maxLengthPx]), which is also why a rotated label can never
 * be clipped at fontScale 2.0 — the caller rotates the resulting box about its centre, where the text
 * sits centred by the offsets below.
 */
private fun Modifier.verticalSpineText(maxLengthPx: Int): Modifier = layout { measurable, constraints ->
    val text = measurable.measure(
        LayoutConstraints(
            minWidth = 0,
            maxWidth = minOf(constraints.maxHeight, maxLengthPx).coerceAtLeast(0),
            minHeight = 0,
            maxHeight = LayoutConstraints.Infinity,
        ),
    )
    val width = constraints.constrainWidth(text.height)
    val height = constraints.constrainHeight(text.width)
    layout(width, height) {
        text.place(
            x = (width - text.width) / 2,
            y = (height - text.height) / 2,
        )
    }
}
