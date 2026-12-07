package dev.carlos.ereader.ui.reader.pdf

import dev.carlos.ereader.data.local.BookmarkEntity

/**
 * One bookmark as the PDF sheet renders it (M6/T3, S3/R16 "Bookmarks").
 *
 * Mirrors `EpubBookmarkEntry`, with one difference that is the whole point of this file: instead of a
 * decoded Readium position there is a [page], because a PDF has fixed pages. [page] is 1-based — the
 * number the reader prints ("Page 7") and the number the stored locator carries.
 *
 * [progressPercent] is null for every PDF row today: a `{"page":N}` locator has no total progression to
 * turn into a percentage, and the list is built from the database, where the page count of the document
 * is not known. The field exists so the sheet can render both formats the same way and so a future
 * "percent of the document" needs no new row type (see `PdfBookmarksSheet`).
 */
internal data class PdfBookmarkEntry(
    val id: Long,
    val label: String,
    val progressPercent: Int?,
    val createdAtEpochDay: Long,
    val locator: String,
    val page: Int,
)

/**
 * The bookmark rules of the PDF reader (M6/T3, S3 "Bookmarks UI for the PDF reader"; PRD R16, R25).
 *
 * Storage is the EPUB reader's `bookmarks` table, unchanged: the `locator` column is plain `TEXT`, so a
 * PDF bookmark is just a different *shape* inside it — `{"page":N}` instead of a Readium `Locator` blob.
 * That is why this task needs no Room migration, and it is also the reason the codec below is written
 * with plain string handling instead of `org.json`: `org.json` is a stub in a JVM unit test, and a codec
 * nobody can test is exactly how a stored format drifts.
 *
 * Three decisions live here:
 *  - how a page is written into and read back out of that column,
 *  - the order the sheet shows the list in (newest first, ties on the row id), and
 *  - whether the bookmark button should look "already bookmarked" on the page the user is looking at.
 *
 * Nothing here knows about Room, Compose or the pager.
 */
internal object PdfBookmarks {

    /** The only key of the stored object: the 1-based page the bookmark opens. */
    private const val PAGE_KEY = "\"page\""

    /**
     * The stored locator for [page] (1-based): `{"page":N}`.
     *
     * One field, one format, no whitespace: the value is compared and decoded by [decodePage], so the
     * writer and the reader have to agree exactly. [decodePage] is the tolerant side.
     */
    fun encode(page: Int): String = "{$PAGE_KEY:$page}"

    /**
     * The 1-based page [locator] names, or null when it names none.
     *
     * Null is the answer for every row that is not a PDF bookmark: a null/blank column, an EPUB
     * Readium locator (the column is shared), a partially written object, a `page` that is not a plain
     * positive integer, and — deliberately — `page` 0 or negative. A PDF page is 1-based everywhere
     * the user sees it, so zero is a broken row, not "the first page"; the reader clamps real indices
     * itself (`PdfPageRange.clamp`) instead of asking the store to.
     *
     * Surrounding and inner whitespace is tolerated (`{" page" : 12 }` after a hand edit), because the
     * only cost of tolerance here is a few string operations on a list of a few dozen rows.
     */
    fun decodePage(locator: String?): Int? {
        val text = locator?.trim().orEmpty()
        // An object is the whole format: anything that is not wrapped in braces (a bare number, an
        // array, prose) cannot be this bookmark and is rejected before the field is even looked for.
        if (!text.startsWith("{") || !text.endsWith("}")) return null

        val body = text.substring(1, text.length - 1).trim()
        if (!body.startsWith(PAGE_KEY)) return null
        val afterKey = body.substring(PAGE_KEY.length).trimStart()
        if (!afterKey.startsWith(":")) return null

        val number = afterKey.substring(1).trim()
        // `all { isDigit }` is what rejects `"3"` (quoted), `-4` and a trailing field: the stored format
        // is a bare number, and a looser reader would accept a shape the writer never produces.
        if (number.isEmpty() || !number.all { it.isDigit() }) return null
        return number.toIntOrNull()?.takeIf { page -> page >= 1 }
    }

    /**
     * The bookmarks in the order the sheet shows them: newest first.
     *
     * Same rule as `EpubBookmarks.newestFirst`, and for the same reason: the day is a *day*, so two
     * bookmarks made the same afternoon tie, and the row id breaks the tie. Deciding it here instead of
     * in an `ORDER BY` keeps it a display rule a JVM test can pin.
     */
    fun newestFirst(bookmarks: List<PdfBookmarkEntry>): List<PdfBookmarkEntry> =
        bookmarks.sortedWith(
            compareByDescending<PdfBookmarkEntry> { it.createdAtEpochDay }.thenByDescending { it.id },
        )

    /**
     * The id of the bookmark on [page], or null. This is the bookmark button's icon state, and the id
     * is what a second tap removes.
     *
     * WHY the largest id wins instead of "the first entry in the list": PDF pages are exact, so two
     * rows on one page describe the same place and there is nothing to disambiguate. The newest row is
     * the one the user just made, which is the one the toggle promised to remove — and picking it by id
     * keeps that true whatever order the caller passes the list in.
     *
     * A null [page] (a document whose pager has not reported a page yet) is never a match: a bookmark
     * must not look active before the reader knows where the user is.
     */
    fun findAt(bookmarks: List<PdfBookmarkEntry>, page: Int?): Long? {
        if (page == null) return null
        return bookmarks.filter { it.page == page }.maxByOrNull { it.id }?.id
    }
}

/**
 * The stored rows as the sheet draws them (M6/T3, S3).
 *
 * The mapping sits next to the rules it applies ([PdfBookmarks.newestFirst], [PdfBookmarks.decodePage])
 * rather than in the sheet, so the whole read path of a stored bookmark is one file a JVM test can pin
 * without Compose.
 *
 * WHY a row whose locator cannot be decoded is dropped: the locator *is* the bookmark's target, so a
 * corrupt blob can only produce a row that fails to navigate. This cannot happen through the app (the
 * blob is written by [PdfBookmarks.encode]); it is the manual-edit/partial-write case, and hiding an
 * unopenable row is better than offering a tap that does nothing.
 */
internal fun List<BookmarkEntity>.toPdfBookmarkEntries(): List<PdfBookmarkEntry> =
    PdfBookmarks.newestFirst(
        mapNotNull { entity ->
            val page = PdfBookmarks.decodePage(entity.locator) ?: return@mapNotNull null

            PdfBookmarkEntry(
                id = entity.id,
                // Stored as "" by the PDF toggle: the row's visible label is derived from the page at
                // render time, so the table never holds a translated string.
                label = entity.label,
                progressPercent = null,
                createdAtEpochDay = entity.createdAtEpochDay,
                locator = entity.locator,
                page = page,
            )
        },
    )
