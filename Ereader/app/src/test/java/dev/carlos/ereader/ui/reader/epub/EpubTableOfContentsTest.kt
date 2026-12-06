package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JVM tests for the table-of-contents rules of the EPUB reader (M4/T4, S4/R15 "table of contents
 * navigation").
 *
 * WHY the tree is a pure model ([EpubTocNode]) instead of Readium's `Link`: a `Link` holds a `Url`,
 * which is a wrapper over `android.net.Uri` — a stub in a JVM unit test, so a Readium tree cannot
 * even be built here. The flattening and the "which chapter am I in" decision are exactly the parts
 * this app owns, so they live in plain Kotlin; the Readium-to-[EpubTocNode] conversion is a five-line
 * mapping in the host and is verified on a device in T7.
 */
class EpubTableOfContentsTest {

    @Test
    fun `flatten keeps document order and records the nesting depth`() {
        // A book with parts, chapters and sections: the drawer prints this list top to bottom, so
        // order is the whole feature — a nested TOC that loses its order is an alphabetical mess.
        val tree = listOf(
            node(id = 0, title = "Part I", href = "part1.xhtml"),
            node(
                id = 1,
                title = "Chapter 1",
                href = "ch1.xhtml",
                children = listOf(
                    node(id = 2, title = "Section 1.1", href = "ch1.xhtml#s11"),
                    node(id = 3, title = "Section 1.2", href = "ch1.xhtml#s12"),
                ),
            ),
            node(
                id = 4,
                title = "Chapter 2",
                href = "ch2.xhtml",
                children = listOf(
                    node(
                        id = 5,
                        title = "Section 2.1",
                        href = "ch2.xhtml#s21",
                        children = listOf(node(id = 6, title = "Subsection 2.1.1", href = "ch2.xhtml#s211")),
                    ),
                ),
            ),
        )

        val entries = EpubTableOfContents.flatten(tree)

        assertEquals(
            listOf("Part I", "Chapter 1", "Section 1.1", "Section 1.2", "Chapter 2", "Section 2.1", "Subsection 2.1.1"),
            entries.map { it.title },
        )
        assertEquals(listOf(0, 0, 1, 1, 0, 1, 2), entries.map { it.depth })
        // Ids travel with the entries: the host resolves an id back to the Readium Link it came from,
        // which is how a tap navigates without re-walking the tree or re-parsing hrefs.
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), entries.map { it.id })
    }

    @Test
    fun `an empty table of contents flattens to nothing`() {
        // A book without a nav document is legal EPUB. The drawer has to show its empty message
        // instead of a blank sheet, and a blank sheet must not look like a crash.
        assertEquals(emptyList<EpubTocEntry>(), EpubTableOfContents.flatten(emptyList()))
    }

    @Test
    fun `the current chapter is found even when the hrefs are written differently`() {
        // The TOC comes from the EPUB's nav document, the position comes from Readium's normalized
        // publication-relative URL: `../OEBPS/chapter1.xhtml`, `/OEBPS/chapter1.xhtml` and
        // `chapter1.xhtml` can all describe the same resource. Comparing the raw strings would leave
        // the drawer with nothing highlighted on perfectly valid books.
        val entries = listOf(
            entry(id = 0, title = "Chapter 1", href = "/OEBPS/text/chapter1.xhtml"),
            entry(id = 1, title = "Chapter 2", href = "/OEBPS/text/chapter2.xhtml"),
        )

        assertEquals(1, EpubTableOfContents.currentIndex(entries, currentHref = "OEBPS/text/chapter2.xhtml"))
        assertEquals(0, EpubTableOfContents.currentIndex(entries, currentHref = "/OEBPS/text/chapter1.xhtml#top"))
        assertEquals(0, EpubTableOfContents.currentIndex(entries, currentHref = "./OEBPS/text/chapter1.xhtml"))
        assertEquals(1, EpubTableOfContents.currentIndex(entries, currentHref = "/OEBPS/text/chapter2.xhtml?x=1"))
    }

    @Test
    fun `a bare filename does not match a nested path`() {
        // Two resources can share a filename in different folders (`text/ch1.xhtml`, `notes/ch1.xhtml`).
        // Matching on the filename alone would highlight the wrong chapter on every such book, and a
        // wrong highlight is harder to notice than a missing one, so the comparison stays strict and
        // the drawer simply shows nothing while the user reads that resource.
        val entries = listOf(entry(id = 0, title = "Chapter 1", href = "/OEBPS/text/chapter1.xhtml"))

        assertNull(EpubTableOfContents.currentIndex(entries, currentHref = "chapter1.xhtml"))
    }

    @Test
    fun `a position outside the table of contents highlights nothing`() {
        // Front matter (cover, copyright) is usually absent from the nav document. Guessing "first
        // chapter" there would tell the user they are in chapter 1 while they are reading the title
        // page, so the answer is honestly "no chapter".
        val entries = listOf(entry(id = 0, title = "Chapter 1", href = "ch1.xhtml"))

        assertNull(EpubTableOfContents.currentIndex(entries, currentHref = "cover.xhtml"))
        assertNull(EpubTableOfContents.currentIndex(entries, currentHref = null))
        assertNull(EpubTableOfContents.currentIndex(entries, currentHref = "  "))
        assertNull(EpubTableOfContents.currentIndex(emptyList(), currentHref = "ch1.xhtml"))
    }

    @Test
    fun `a matching fragment wins over the first entry of the same resource`() {
        // Several TOC entries can point into one resource (`ch1.xhtml`, `ch1.xhtml#s11`). When the
        // navigator reports the fragment, the section is the precise answer; without it, the chapter
        // that owns the resource is the honest one.
        val entries = listOf(
            entry(id = 0, title = "Chapter 1", href = "ch1.xhtml"),
            entry(id = 1, title = "Section 1.1", href = "ch1.xhtml#s11"),
            entry(id = 2, title = "Section 1.2", href = "ch1.xhtml#s12"),
            entry(id = 3, title = "Chapter 2", href = "ch2.xhtml"),
        )

        assertEquals(
            2,
            EpubTableOfContents.currentIndex(
                entries,
                currentHref = "ch1.xhtml",
                currentFragment = "s12",
            ),
        )
        assertEquals(
            0,
            EpubTableOfContents.currentIndex(
                entries,
                currentHref = "ch1.xhtml",
                currentFragment = "nowhere",
            ),
        )
        assertEquals(0, EpubTableOfContents.currentIndex(entries, currentHref = "ch1.xhtml"))
    }

    private fun node(id: Int, title: String, href: String, children: List<EpubTocNode> = emptyList()) =
        EpubTocNode(id = id, title = title, href = href, children = children)

    private fun entry(id: Int, title: String, href: String, depth: Int = 0) =
        EpubTocEntry(id = id, title = title, href = href, depth = depth)
}
