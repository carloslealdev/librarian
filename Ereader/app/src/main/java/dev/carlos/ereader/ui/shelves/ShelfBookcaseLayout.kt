package dev.carlos.ereader.ui.shelves

import dev.carlos.ereader.model.ShelfBook
import dev.carlos.ereader.model.ShelfDisplayMode

/**
 * The cozy bookcase's geometry (M9/T5, S5), in plain numbers and pure functions.
 *
 * WHY no Compose types here: how wide a spine stands next to a front cover, how books pack onto a
 * board and how tall a spine is are the parts of the bookcase a JVM test can hold down
 * (`ShelfBookcaseLayoutTest`). `ShelfBookcase.kt` only paints what these rules return, so a shelf with
 * a hundred books is arranged by one deterministic pass and a device is needed for looks, not for logic.
 *
 * The reference (`design/bookshelves/code.html`) sets its rows in Tailwind units: spines `w-8`/`w-9`/`w-10`
 * (`32`–`40 dp`) at heights `h-32`–`h-44` (`128`–`176 dp`), covers `w-24 h-36` (`96 x 144 dp`, a 2:3 box)
 * with an `8 dp` gutter and a `12 dp` ledge. The numbers below are those proportions scaled to a phone
 * board so four to six books share a row instead of two.
 */
object ShelfBookcaseMetrics {
    /** Spine width: narrow enough that a shelf reads as a row of spines (`w-8`/`w-9` in the reference). */
    const val SPINE_WIDTH_DP = 38f

    /** Shortest spine on a board; taller tiers come from [spineHeightDp]. */
    const val SPINE_MIN_HEIGHT_DP = 96f

    /** How much a taller spine tier adds (the reference's `h-32` … `h-44` spread, compressed). */
    const val SPINE_HEIGHT_STEP_DP = 10f

    /** How many spine height tiers a book can stand in (the tallest is [SPINE_MAX_HEIGHT_DP]). */
    const val SPINE_HEIGHT_TIERS = 5

    /** The tallest spine a tier can produce. */
    const val SPINE_MAX_HEIGHT_DP = SPINE_MIN_HEIGHT_DP + SPINE_HEIGHT_STEP_DP * (SPINE_HEIGHT_TIERS - 1)

    /**
     * The longest spine title that turns a spine into a taller book (measured horizontally before the
     * label is drawn along the spine). A longer title ellipsizes instead of growing the board forever;
     * it scales with the system font size (see `ShelfBookcase.kt`), so fontScale 2.0 gets more length
     * budget, not clipped text.
     */
    const val SPINE_TEXT_MAX_DP = 176f

    /** Front-cover box width (`w-24` in the reference). */
    const val COVER_WIDTH_DP = 84f

    /** Width:height of a front cover — the library's own 2:3 box (M8/T2, S2), kept identical here. */
    const val COVER_ASPECT_RATIO = 2f / 3f

    /** Gutter between two books standing on the same board (`gap-gutter-xs` = 8 dp). */
    const val BOOK_GAP_DP = 8f

    /** Padding inside a board, left and right of its books (`px-gutter-xs` in the reference). */
    const val ROW_HORIZONTAL_PADDING_DP = 8f

    /** Padding of the alcove plate around the boards. */
    const val PANEL_PADDING_DP = 16f

    /** Minimum height of a board's standing area: a cover (`84 / (2/3)` = 126 dp) must fit whole. */
    const val ROW_MIN_HEIGHT_DP = 136f

    /** Height of the wooden ledge (`h-3` = 12 dp in the reference). */
    const val BOARD_HEIGHT_DP = 12f

    /** Height of the ledge's darker lip (`border-b-4` in the reference). */
    const val BOARD_LIP_DP = 4f

    /** Vertical gap between two boards (`gap-gutter-lg` = 24 dp in the reference, tightened for phones). */
    const val ROW_GAP_DP = 20f
}

/** How wide one book takes on a board, from the link's stored display mode (S6). */
fun ShelfDisplayMode.bookWidthDp(): Float = when (this) {
    ShelfDisplayMode.SPINE -> ShelfBookcaseMetrics.SPINE_WIDTH_DP
    ShelfDisplayMode.COVER -> ShelfBookcaseMetrics.COVER_WIDTH_DP
}

/**
 * The six leathers the reference gives its spines (`spine-olive`, `spine-ochre`, `spine-rust`,
 * `spine-slate`, `spine-plum`, `spine-walnut`), as a tone key rather than a colour: the light/dark
 * colours live in `ShelfPaletteColors.kt` because they follow the app theme (M8).
 */
enum class SpineTone { OLIVE, OCHRE, RUST, SLATE, PLUM, WALNUT }

/**
 * The leather a book stands in, derived from its stable id so a book keeps its look across restarts and
 * devices (the same deterministic idea `ShelfDisplayModeRules.defaultFor` uses for the default mode).
 *
 * WHY `floorMod` and not `%`: a negative `hashCode` would give a negative index and crash the shelf.
 */
fun spineToneFor(bookId: String): SpineTone =
    SpineTone.entries[Math.floorMod(bookId.hashCode(), SpineTone.entries.size)]

/**
 * How tall a spine stands: one of [ShelfBookcaseMetrics.SPINE_HEIGHT_TIERS] tiers from the stable id, so
 * neighbours on a board differ like real books instead of forming a flat wall.
 *
 * WHY a second modulus: the tone already reads the hash, so the height divides by the tone count first
 * to keep the two picks from moving in lock-step (a shelf would otherwise repeat one leather per height).
 */
fun spineHeightDp(bookId: String): Float {
    val tier = Math.floorMod(bookId.hashCode() / SpineTone.entries.size, ShelfBookcaseMetrics.SPINE_HEIGHT_TIERS)
    return ShelfBookcaseMetrics.SPINE_MIN_HEIGHT_DP + tier * ShelfBookcaseMetrics.SPINE_HEIGHT_STEP_DP
}

/**
 * Packs a shelf's books onto boards (S5): greedy left-to-right, keeping the shelf's order and starting a
 * new board when the next book plus its gutter no longer fits in [availableWidthDp].
 *
 * Two rules matter as much as the greedy pass:
 *  - **a book is never dropped or reordered** — the result flattened is [books];
 *  - **a board always holds at least one book**, even when that single cover is wider than the board
 *    (a narrow window or fontScale-squeezed layout), so nothing vanishes off the shelf.
 *
 * An empty shelf packs into no rows: the caller paints its empty state (S5) instead of an empty board.
 */
fun packShelfRows(
    books: List<ShelfBook>,
    availableWidthDp: Float,
    gapDp: Float = ShelfBookcaseMetrics.BOOK_GAP_DP,
): List<List<ShelfBook>> {
    if (books.isEmpty()) return emptyList()
    val budget = availableWidthDp.coerceAtLeast(0f)
    val rows = mutableListOf<List<ShelfBook>>()
    var current = mutableListOf<ShelfBook>()
    var usedDp = 0f

    books.forEach { shelfBook ->
        val widthDp = shelfBook.displayMode.bookWidthDp()
        val neededDp = if (current.isEmpty()) widthDp else usedDp + gapDp + widthDp
        if (current.isNotEmpty() && neededDp > budget) {
            rows += current
            current = mutableListOf(shelfBook)
            usedDp = widthDp
        } else {
            current += shelfBook
            usedDp = neededDp
        }
    }
    if (current.isNotEmpty()) rows += current
    return rows
}
