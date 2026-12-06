package dev.carlos.ereader.ui.reader.epub

/**
 * One node of a publication's table of contents, in a form that needs neither Android nor Readium.
 *
 * WHY the indirection instead of Readium's `Link`: a `Link` carries a `Url`, which wraps
 * `android.net.Uri` — a stub in a JVM unit test, so a Readium tree cannot be built (or asserted on)
 * off-device. The tree below is what the drawer renders, and it is plain Kotlin. The host maps
 * `Publication.tableOfContents` into these nodes in one recursive call; [id] is handed out there and
 * is the host's handle back to the original `Link`, so a tap can navigate without re-resolving hrefs.
 */
internal data class EpubTocNode(
    val id: Int,
    val title: String,
    val href: String,
    val children: List<EpubTocNode> = emptyList(),
)

/**
 * A table-of-contents row as the drawer draws it: the tree flattened back into one scrollable list.
 *
 * A `LazyColumn` needs a flat list, and nesting is then expressed by [depth] (0 = top-level chapter,
 * 1 = its sections, …). Keeping the depth next to the entry — instead of rebuilding the hierarchy in
 * the UI — is what lets the drawer be a handful of lines and lets the nesting be unit tested.
 */
internal data class EpubTocEntry(
    val id: Int,
    val title: String,
    val href: String,
    val depth: Int,
)

/**
 * The table-of-contents rules of the EPUB reader (M4/T4, S4/R15 "table of contents navigation").
 *
 * Two decisions live here, and both are the kind a screenshot test cannot catch:
 *  - the order and indentation of the flattened tree (a nested TOC must stay in document order), and
 *  - which row is *the chapter I am reading*, which means comparing hrefs written in three
 *    different notations by three different parts of the EPUB/navigation stack.
 */
internal object EpubTableOfContents {

    /**
     * The tree as one list in document order, depth-first (a parent immediately followed by its
     * children), with each row remembering how deep it sits.
     */
    fun flatten(nodes: List<EpubTocNode>): List<EpubTocEntry> {
        val entries = mutableListOf<EpubTocEntry>()

        fun visit(level: List<EpubTocNode>, depth: Int) {
            for (node in level) {
                entries += EpubTocEntry(
                    id = node.id,
                    title = node.title,
                    href = node.href,
                    depth = depth,
                )
                // Depth-first, so a chapter stays next to its own sections while reading the drawer
                // top to bottom.
                visit(node.children, depth + 1)
            }
        }

        visit(nodes, depth = 0)
        return entries
    }

    /**
     * Index of the row that describes [currentHref], or null when the position is not in the TOC.
     *
     * Why null instead of "the first entry": front matter (cover, copyright page) is usually missing
     * from a book's nav document. Highlighting chapter 1 while the user reads the title page would
     * be a lie, and an unhighlighted list is a correct answer.
     *
     * Why comparing [hrefKey] instead of the raw strings: the TOC hrefs come from the EPUB's nav
     * document while the locator comes from Readium's normalized publication-relative URL, so the
     * same resource can appear as `chapter1.xhtml`, `/OEBPS/chapter1.xhtml` or `OEBPS/chapter1.xhtml`
     * — and a locator carries no `#fragment` at all (fragments travel separately in
     * `Locator.locations.fragments`).
     *
     * @param currentFragment the locator's first fragment, when it has one. A resource can hold
     *   several TOC entries (`ch1.xhtml`, `ch1.xhtml#s11`); with a fragment the exact section wins,
     *   without one the first entry for that resource — the chapter that owns it — is the answer.
     */
    fun currentIndex(
        entries: List<EpubTocEntry>,
        currentHref: String?,
        currentFragment: String? = null,
    ): Int? {
        val currentKey = hrefKey(currentHref.orEmpty())
        if (currentKey.isEmpty()) return null

        val candidates = entries.indices.filter { hrefKey(entries[it].href) == currentKey }
        if (candidates.isEmpty()) return null

        if (!currentFragment.isNullOrEmpty()) {
            val exactSection = candidates.firstOrNull { fragmentOf(entries[it].href) == currentFragment }
            if (exactSection != null) return exactSection
        }

        return candidates.first()
    }

    /**
     * The comparable part of an href: the resource path, without query, fragment, a leading `./`
     * sequence or a leading slash.
     *
     * Deliberately not a URL parser: both sides are already publication-relative paths produced by
     * Readium, so the decoding and case-folding rules of a full parser would only add failure modes.
     *
     * A *bare filename* is not treated as equal to a nested path (`chapter1.xhtml` vs
     * `OEBPS/text/chapter1.xhtml`): that match would be plausible for the correct book and wrong for
     * every book with two resources of the same name in different folders, and a wrong chapter
     * highlight is harder to notice than a missing one.
     */
    fun hrefKey(href: String): String = href
        .substringBefore('#')
        .substringBefore('?')
        .trim()
        .trimStart('/')
        .removePrefix("./")
        .trimStart('/')

    private fun fragmentOf(href: String): String = href.substringAfter('#', missingDelimiterValue = "")
}
