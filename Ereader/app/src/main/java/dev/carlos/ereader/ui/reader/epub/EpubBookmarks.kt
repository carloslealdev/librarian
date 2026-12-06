package dev.carlos.ereader.ui.reader.epub

import kotlin.math.abs

/**
 * A position in the book, reduced to the three values that can be compared (M4/T6, S6/R16
 * "Bookmarks").
 *
 * WHY this exists next to the stored locator blob: the bookmark button has to answer "am I already
 * bookmarked *here*?" on every position change, and the stored answer is a `Locator` JSON blob whose
 * decoding needs `org.json` (a stub in a JVM unit test). The comparison rules live here as plain
 * values, so they can be pinned by [EpubBookmarksTest] instead of by eye on a device.
 */
internal data class EpubBookmarkPosition(
    /** The publication-relative resource, in whichever notation the source used (see `hrefKey`). */
    val href: String,
    /** Position inside the resource (0..1). Null when the navigator could not measure one. */
    val progression: Double? = null,
    /** Whole-publication position index. Null for a book without a positions list. */
    val position: Int? = null,
)

/**
 * One bookmark as the sheet renders it (S6).
 *
 * [locator] is the stored Readium `Locator` JSON: a tap navigates with it, exactly like a search row,
 * so the sheet never re-derives a position from the label or the percentage. [progressPercent] is
 * null when the stored locator carries no total progression (a book without a positions list) — the
 * row then hides the percentage instead of printing a 0% that is not true.
 */
internal data class EpubBookmarkEntry(
    val id: Long,
    val label: String,
    val progressPercent: Int?,
    val createdAtEpochDay: Long,
    val locator: String,
    val position: EpubBookmarkPosition,
)

/**
 * The bookmark rules of the EPUB reader (M4/T6, S6/R16 "Bookmarks", PRD R25 "backed by Room").
 *
 * Three decisions live here, and each is one a screenshot cannot catch:
 *  - what a bookmark is called (the chapter, the text at that place, or the file name),
 *  - the order the list is shown in (newest first, ties on the row id), and
 *  - whether the bookmark button should look "already bookmarked" at the reader's current position,
 *    which is a comparison between two positions produced by different parts of Readium and by two
 *    different layouts of the same book.
 *
 * Storage is the `bookmarks` table (see `BookmarkEntity`); nothing here knows about Room.
 */
internal object EpubBookmarks {

    /** How much of a title or snippet a bookmark row shows. */
    const val MAX_LABEL_LENGTH = 80

    /**
     * How far apart two progressions can be and still describe the same place.
     *
     * A bookmark stores the position from a layout that no longer exists after a font-size change: the
     * same sentence lands a small fraction later. Half a percent of a resource is far below what a
     * reader perceives as a different place and far above the drift a reflow produces, so the button
     * does not offer to bookmark the same sentence twice.
     */
    const val SAME_POSITION_TOLERANCE = 0.005

    /**
     * What to call a bookmark made at this place.
     *
     * Chapter title, then the text at that place, then the file name: the same three-step fallback as
     * a search row ([EpubSearch.chapterTitle]), because a reader identifies a place by the same cues
     * whether they found it by searching or by marking it.
     *
     * Returns an empty string when there is nothing at all to name the place (a blank href *and* no
     * title): the pure layer cannot reach `strings.xml`, so the UI substitutes its own "Bookmark"
     * fallback there. Clipping to [MAX_LABEL_LENGTH] keeps the column bounded — a bookmark label is
     * not a place to store a chapter.
     */
    fun label(chapterTitle: String?, snippet: String?, href: String): String {
        EpubSearch.collapseWhitespace(chapterTitle).takeIf { it.isNotEmpty() }?.let {
            return EpubSearch.clip(it, MAX_LABEL_LENGTH)
        }
        EpubSearch.collapseWhitespace(snippet).takeIf { it.isNotEmpty() }?.let {
            return EpubSearch.clip(it, MAX_LABEL_LENGTH)
        }
        val file = EpubTableOfContents.hrefKey(href).substringAfterLast('/').trim()
        return EpubSearch.clip(file, MAX_LABEL_LENGTH)
    }

    /**
     * The bookmarks in the order the sheet shows them: newest first.
     *
     * WHY the order is decided here and not by an `ORDER BY` in the DAO: it is a display rule, and
     * keeping it in one place means a JVM test pins it. The day is a *day*, so two bookmarks made the
     * same afternoon tie — the row id breaks the tie, which keeps the order stable across
     * recompositions instead of following whatever order SQLite happens to return.
     */
    fun newestFirst(bookmarks: List<EpubBookmarkEntry>): List<EpubBookmarkEntry> =
        bookmarks.sortedWith(
            compareByDescending<EpubBookmarkEntry> { it.createdAtEpochDay }.thenByDescending { it.id },
        )

    /**
     * The id of the bookmark at [position], or null. This is the bookmark button's icon state, and the
     * id is what a second tap removes.
     *
     * The first match wins, and [bookmarks] is newest-first, so a place bookmarked twice (a tolerant
     * match can allow it after several reflows) removes the bookmark the user just made.
     */
    fun findAt(bookmarks: List<EpubBookmarkEntry>, position: EpubBookmarkPosition?): Long? =
        bookmarks.firstOrNull { samePosition(it.position, position) }?.id

    /**
     * Whether two positions describe the same place in the book.
     *
     * The rules, in the order they are applied:
     *  1. the resource must match, compared with the TOC's `hrefKey` because the live locator and the
     *     stored one can disagree on a leading slash, a `./` or a `#fragment`;
     *  2. if both sides carry a whole-publication `position` index, that decides — it survives a
     *     reflow better than anything else Readium reports;
     *  3. otherwise the in-resource progressions decide, within [SAME_POSITION_TOLERANCE];
     *  4. if neither side can measure, the same resource counts as the same place (the start of it).
     *
     * A null on either side means "unknown position", which is never a match: a bookmark must not look
     * active before the navigator has reported where the user is.
     */
    fun samePosition(first: EpubBookmarkPosition?, second: EpubBookmarkPosition?): Boolean {
        if (first == null || second == null) return false
        if (EpubTableOfContents.hrefKey(first.href) != EpubTableOfContents.hrefKey(second.href)) return false

        val firstIndex = first.position
        val secondIndex = second.position
        if (firstIndex != null && secondIndex != null) return firstIndex == secondIndex

        val firstProgression = first.progression
        val secondProgression = second.progression
        if (firstProgression != null && secondProgression != null) {
            // NaN would make every comparison false; two unmeasurable progressions are the "no
            // measure" case, which the same-resource rule below answers.
            if (firstProgression.isNaN() || secondProgression.isNaN()) return true
            return abs(firstProgression - secondProgression) <= SAME_POSITION_TOLERANCE
        }

        return true
    }
}
