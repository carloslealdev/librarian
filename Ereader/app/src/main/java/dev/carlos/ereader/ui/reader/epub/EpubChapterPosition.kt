package dev.carlos.ereader.ui.reader.epub

/**
 * Where the reader is, in the form the EPUB position pill shows it (M6/T2, spec S2: the user's
 * decided format, "capitulo 12 (15/32)" = chapter 12 of the book, page 15 of the 32 that chapter
 * holds).
 *
 * WHY the "pages" are Readium *logical positions* and not visual pages: reflowable text has no fixed
 * pages — the same chapter re-paginates the moment the font size, the margins or the theme change, so
 * a "page 15 of 32" measured from the screen would be wrong after one trip to the settings sheet.
 * Readium's position list is computed once per publication and is independent of layout, which makes
 * it the only unit stable enough to print next to a chapter number. Positions behave like pages
 * (they are whole numbers, 1-based, in reading order) but they are not pages; [EpubProgress] solves
 * the same units problem for the whole-book slider.
 *
 * WHY the numbers can be missing: a publication without a position list (Readium could not compute
 * one) still has chapters, and a position in front matter still has a book range. Each case degrades
 * to what is actually known instead of printing a guess — see [Display], and the PDF reader's
 * "render nothing rather than 0/0" rule ([EpubChapterPosition.Display.NONE]).
 *
 * WHY no Compose and no Readium types: the derivation is the part the app can get wrong on its own
 * (chapter boundaries, spine ranges, off-by-one positions), so it is unit tested on the JVM
 * ([EpubChapterPositionTest]) instead of being inspected on a device.
 *
 * @param chapterNumber 1-based chapter of the book the position sits in, or null for front matter
 *   (a cover, a copyright page) and for a book whose table of contents does not reach the position.
 * @param chapterCount how many chapters the table of contents has; a book without one has none.
 * @param pageInChapter 1-based position inside the chapter, or null when positions are unknown.
 * @param pagesInChapter how many positions the chapter spans across its spine resources.
 * @param pageInBook 1-based position in the whole publication (what the pill prints for front
 *   matter), or null when positions are unknown.
 * @param pagesInBook how many positions the publication has.
 */
internal data class EpubChapterPosition(
    val chapterNumber: Int? = null,
    val chapterCount: Int = 0,
    val pageInChapter: Int? = null,
    val pagesInChapter: Int? = null,
    val pageInBook: Int? = null,
    val pagesInBook: Int? = null,
) {

    /** Which of the four shapes the pill has to render, decided once instead of by the UI. */
    enum class Display {
        /** "Chapter 12 (15/32)": a chapter and its page range. */
        CHAPTER_AND_PAGES,

        /** "Chapter 12": the chapter is known, the positions are not. */
        CHAPTER_ONLY,

        /** "15/32": front matter (or a book without a table of contents), book range only. */
        BOOK_ONLY,

        /** Nothing is known yet: render nothing rather than "0/0". */
        NONE,
    }

    /**
     * The shape to render. A chapter with no page numbers is still worth showing (it answers "where
     * am I" in a book Readium could not paginate), and so is a book range without a chapter.
     */
    val display: Display
        get() = when {
            chapterNumber != null && pageInChapter != null && pagesInChapter != null ->
                Display.CHAPTER_AND_PAGES

            chapterNumber != null -> Display.CHAPTER_ONLY
            pageInBook != null && pagesInBook != null -> Display.BOOK_ONLY
            else -> Display.NONE
        }

    companion object {

        /** Nothing known yet — the state of the first frame, before any locator arrives. */
        val None = EpubChapterPosition()

        /**
         * Derives the pill contents from the three lists Readium hands us plus the live locator.
         *
         * The rules, and why each one exists:
         *  - **Chapters are the top-level table-of-contents entries** (`depth == 0`). A section
         *    nested under a chapter is not a chapter: it does not change the chapter number, it does
         *    not count in [chapterCount], and it does not split the chapter's page range.
         *  - **A chapter spans from its own spine resource to the next chapter's**, so
         *    [pagesInChapter] is the sum of the position counts of every spine item in that range. A
         *    chapter is usually several XHTML files long, and counting only the file the locator
         *    points at would report "page 3 of 4" for a chapter of 40 positions.
         *  - **An entry that is not in the reading order is skipped as a boundary.** Nav documents
         *    routinely link to a cover, a copyright page or a resource this rendition does not serve;
         *    letting such an entry start a chapter would give it an empty range and shift every
         *    later chapter number.
         *  - **Two chapters starting at the same resource**: the earlier one owns it (its range takes
         *    the next *greater* start as its end), which is why a range never collapses to zero pages
         *    and why the earlier chapter is the one reported while the user is on that resource.
         *  - **Positions are matched by [EpubTableOfContents.hrefKey]**, because the locator href and
         *    the spine href are written by different parts of the stack (see that function).
         *
         * @param chapters the flattened table of contents, as the drawer renders it.
         * @param spineHrefs the publication's reading order, in spine order.
         * @param positionCountsPerSpineItem how many positions each spine item holds, in the same
         *   order (`Publication.positionsByReadingOrder()` mapped to its sizes). Empty when the
         *   publication has no position list, which turns every page number into null.
         * @param currentHref the live locator's href, or null before the navigator reports one.
         * @param currentPosition the live locator's `locations.position`, or null when unknown.
         */
        fun derive(
            chapters: List<EpubTocEntry>,
            spineHrefs: List<String>,
            positionCountsPerSpineItem: List<Int>,
            currentHref: String?,
            currentPosition: Int?,
        ): EpubChapterPosition {
            val spineIndexByKey = HashMap<String, Int>(spineHrefs.size)
            spineHrefs.forEachIndexed { index, href ->
                val key = EpubTableOfContents.hrefKey(href)
                // putIfAbsent: a duplicated resource keeps its first index, so a chapter can never
                // be numbered against a later copy of the same file.
                if (key.isNotEmpty()) spineIndexByKey.putIfAbsent(key, index)
            }

            // The spine item each chapter starts at, in table-of-contents order.
            val chapterStarts = ArrayList<Int>(chapters.size)
            for (entry in chapters) {
                if (entry.depth != 0) continue
                val index = spineIndexByKey[EpubTableOfContents.hrefKey(entry.href)] ?: continue
                chapterStarts += index
            }

            val currentSpineIndex = currentHref?.let { href ->
                spineIndexByKey[EpubTableOfContents.hrefKey(href)]
            }

            var chapterNumber: Int? = null
            var chapterStart = 0
            var chapterEnd = 0
            if (currentSpineIndex != null) {
                for (i in chapterStarts.indices) {
                    val start = chapterStarts[i]
                    val end = nextChapterStart(chapterStarts, start, spineHrefs.size)
                    // First range that owns the resource: with two chapters on the same spine item
                    // the earlier one wins, which is what "the earlier one owns the resource" means.
                    if (currentSpineIndex < start || currentSpineIndex >= end) continue
                    chapterNumber = i + 1
                    chapterStart = start
                    chapterEnd = end
                    break
                }
            }

            var pageInChapter: Int? = null
            var pagesInChapter: Int? = null
            var pageInBook: Int? = null
            var pagesInBook: Int? = null

            // Positions are only usable as a pair: a per-resource count without a current position
            // (or the other way round) cannot produce a page number, and half a range is a lie.
            if (positionCountsPerSpineItem.isNotEmpty() && currentPosition != null) {
                val total = positionCountsPerSpineItem.sum()
                if (total > 0) {
                    pagesInBook = total
                    // Clamped because the position list is measured by Readium while the position is
                    // reported by the navigator: the two can disagree by a hair at the last page, and
                    // "33/32" is a bug the user can see.
                    pageInBook = currentPosition.coerceIn(1, total)

                    if (chapterNumber != null) {
                        var pages = 0
                        for (index in chapterStart until chapterEnd) {
                            pages += positionCountsPerSpineItem.getOrElse(index) { 0 }
                        }
                        // A chapter whose spine range holds no positions is shown without numbers
                        // rather than as "1/0".
                        if (pages > 0) {
                            var before = 0
                            for (index in 0 until minOf(chapterStart, positionCountsPerSpineItem.size)) {
                                before += positionCountsPerSpineItem[index]
                            }
                            pagesInChapter = pages
                            pageInChapter = (currentPosition - before).coerceIn(1, pages)
                        }
                    }
                }
            }

            return EpubChapterPosition(
                chapterNumber = chapterNumber,
                chapterCount = chapterStarts.size,
                pageInChapter = pageInChapter,
                pagesInChapter = pagesInChapter,
                pageInBook = pageInBook,
                pagesInBook = pagesInBook,
            )
        }

        /**
         * Where the chapter that starts at [start] ends: the next *greater* chapter start, or the end
         * of the spine for the last chapter.
         *
         * Every chapter's range is at least [start] until `start + 1`, so a chapter always owns its
         * own resource even when another chapter starts there too.
         */
        private fun nextChapterStart(starts: List<Int>, start: Int, spineSize: Int): Int {
            var end = spineSize
            for (other in starts) {
                if (other > start && other < end) end = other
            }
            return end
        }
    }
}
