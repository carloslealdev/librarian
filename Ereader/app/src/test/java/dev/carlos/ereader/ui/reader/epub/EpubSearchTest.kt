package dev.carlos.ereader.ui.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the in-book search rules of the EPUB reader (M4/T6, S5/R18 "Text search inside the
 * book").
 *
 * WHY the model is plain Kotlin instead of Readium's search types: a `SearchIterator` needs a real
 * publication (and `org.json` for the locator blobs), so it can only be exercised on a device. What
 * this app actually owns — what a result row *says*, how many results are collected before the list
 * is capped, and how a blank query is distinguished from a real one — is decided here, where it can
 * be pinned without an emulator.
 */
class EpubSearchTest {

    // --- the query ---------------------------------------------------------------------------

    @Test
    fun `whitespace is not a query`() {
        // Readium would happily search for "   " and return every space in the book.
        assertNull(EpubSearch.normalizeQuery(""))
        assertNull(EpubSearch.normalizeQuery("   "))
        assertNull(EpubSearch.normalizeQuery("\n\t "))
    }

    @Test
    fun `a query is trimmed but not otherwise rewritten`() {
        // Inner spacing and case stay as typed: the engine's own options decide case sensitivity, and
        // rewriting the user's text would make the highlighted match disagree with the query field.
        assertEquals("the sandworm", EpubSearch.normalizeQuery("  the sandworm  "))
        assertEquals("The Sandworm", EpubSearch.normalizeQuery("The Sandworm"))
    }

    // --- the snippet -------------------------------------------------------------------------

    @Test
    fun `a snippet shows the match with its surrounding text`() {
        assertEquals(
            "the sand sandworm rose",
            EpubSearch.snippet(before = "the sand", highlight = "sandworm", after = "rose"),
        )
    }

    @Test
    fun `a missing highlight still yields the context`() {
        // Some engines report a match without the highlighted text. Dropping the row would hide a
        // real result, so the context is what the row has to show.
        assertEquals("before after", EpubSearch.snippet(before = "before", highlight = null, after = "after"))
    }

    @Test
    fun `nothing at all is an empty snippet, not a blank line of punctuation`() {
        assertEquals("", EpubSearch.snippet(before = null, highlight = null, after = null))
        assertEquals("", EpubSearch.snippet(before = "   ", highlight = "\n", after = "\t"))
    }

    @Test
    fun `line breaks inside the book are collapsed into one line`() {
        // EPUB text is HTML: raw text carries the document's indentation and line breaks. Printed as
        // received, one result row would be a dozen blank lines tall.
        assertEquals(
            "line one line two hit line three line four",
            EpubSearch.snippet(
                before = "line one\n\n   line two",
                highlight = "hit",
                after = "line three\n\tline four",
            ),
        )
    }

    @Test
    fun `long context is cut with an ellipsis on the side that was cut`() {
        val before = "a".repeat(200)
        val after = "b".repeat(200)

        val snippet = EpubSearch.snippet(before = before, highlight = "hit", after = after)

        assertTrue("the cut before-side must announce itself: $snippet", snippet.startsWith("…"))
        assertTrue("the cut after-side must announce itself: $snippet", snippet.endsWith("…"))
        assertTrue("the match itself must survive: $snippet", snippet.contains("hit"))
    }

    @Test
    fun `a snippet never grows past its limit, whatever the engine sends`() {
        // One result row is two lines of text; an unbounded snippet would let a single match push the
        // rest of the list off the sheet. This is the clamp the renderer relies on.
        val inputs = listOf(
            Triple("a".repeat(500), "hit", "b".repeat(500)),
            Triple("", "x".repeat(500), ""),
            Triple("short", "hit", "short"),
            Triple(null, null, "c".repeat(300)),
        )

        inputs.forEach { (before, highlight, after) ->
            val snippet = EpubSearch.snippet(before, highlight, after, maxLength = 60)
            assertTrue(
                "snippet longer than its limit: ${snippet.length} > 60",
                snippet.length <= 60,
            )
        }
    }

    @Test
    fun `the match survives when the context is enormous`() {
        // The whole point of a search result is the highlighted word: if cutting the context could
        // push it out of the string, every row would show text that does not contain the query.
        val snippet = EpubSearch.snippet(
            before = "a".repeat(5_000),
            highlight = "sandworm",
            after = "b".repeat(5_000),
        )

        assertTrue("the match was cut away: $snippet", snippet.contains("sandworm"))
    }

    // --- the row title -----------------------------------------------------------------------

    @Test
    fun `the result title prefers the title the engine bundled with the match`() {
        assertEquals(
            "Chapter 3",
            EpubSearch.chapterTitle(
                locatorTitle = "Chapter 3",
                tocTitle = "Chapter Three",
                href = "OEBPS/ch3.xhtml",
            ),
        )
    }

    @Test
    fun `the result title falls back to the table of contents`() {
        assertEquals(
            "Chapter Three",
            EpubSearch.chapterTitle(locatorTitle = "  ", tocTitle = "Chapter Three", href = "OEBPS/ch3.xhtml"),
        )
    }

    @Test
    fun `the result title falls back to the file name, then to the href`() {
        // A book with no nav document still has to produce an identifiable row: a breadcrumb from the
        // href is worse than a chapter title and far better than an empty line.
        assertEquals("ch3.xhtml", EpubSearch.chapterTitle(locatorTitle = null, tocTitle = null, href = "OEBPS/ch3.xhtml"))
        assertEquals("ch3.xhtml", EpubSearch.chapterTitle(locatorTitle = null, tocTitle = null, href = "/ch3.xhtml"))
        assertEquals("", EpubSearch.chapterTitle(locatorTitle = null, tocTitle = null, href = ""))
    }

    // --- how the list grows ------------------------------------------------------------------

    @Test
    fun `batches arrive in order and are appended, never re-sorted`() {
        // Readium streams the matches in document order, one collection per resource. Re-sorting them
        // would move a match away from the chapter it belongs to.
        val matches = EpubSearchMatches()
            .plus(batch("a" to "first"), reportedCount = null)
            .plus(batch("b" to "second"), reportedCount = null)

        assertEquals(listOf("first", "second"), matches.results.map { it.locator })
    }

    @Test
    fun `the engine's count wins over the number of rows collected so far`() {
        // The row list grows batch by batch; the count is known earlier (and can be larger than
        // anything collected). Showing "3 results" because only three arrived yet would be a lie.
        val matches = EpubSearchMatches().plus(batch("a" to "first"), reportedCount = 42)

        assertEquals(42, matches.totalCount)
        assertTrue("the sheet must be able to say there are more", matches.hasMore)
    }

    @Test
    fun `the count never drops and never undercounts what is held`() {
        val matches = EpubSearchMatches()
            .plus(batch("a" to "first"), reportedCount = 10)
            // An engine that reports a smaller count later must not make results disappear from the
            // header of the list it is still filling.
            .plus(batch("b" to "second"), reportedCount = 2)

        assertEquals(10, matches.totalCount)
        assertEquals(2, matches.results.size)
    }

    @Test
    fun `a batch that alone exceeds the cap keeps the first matches`() {
        // Readium can return a whole resource's matches at once. Appending the batch blindly would
        // blow past the cap in a single step.
        val huge = (0 until EpubSearch.MAX_RESULTS + 50).map { index ->
            EpubSearchResult(title = "t", snippet = "s", locator = "index:$index")
        }

        val matches = EpubSearchMatches().plus(huge, reportedCount = huge.size)

        assertEquals(EpubSearch.MAX_RESULTS, matches.results.size)
        assertEquals("index:0", matches.results.first().locator)
        assertEquals("dropped from the tail, not the head", "index:${EpubSearch.MAX_RESULTS - 1}", matches.results.last().locator)
        assertEquals(huge.size, matches.totalCount)
        assertTrue(matches.hasMore)
    }

    @Test
    fun `matches beyond the cap are not appended`() {
        var matches = EpubSearchMatches()
        repeat(EpubSearch.MAX_RESULTS + 10) { index ->
            matches = matches.plus(listOf(result("index:$index")), reportedCount = null)
        }

        assertEquals(EpubSearch.MAX_RESULTS, matches.results.size)
    }

    @Test
    fun `an empty result set is not 'more results'`() {
        val matches = EpubSearchMatches()

        assertTrue(matches.isEmpty)
        assertFalse(matches.hasMore)
        assertEquals(0, matches.totalCount)
    }

    private fun batch(vararg entries: Pair<String, String>): List<EpubSearchResult> = entries.map { (title, locator) ->
        EpubSearchResult(title = title, snippet = "", locator = locator)
    }

    private fun result(locator: String): EpubSearchResult =
        EpubSearchResult(title = "t", snippet = "", locator = locator)
}
