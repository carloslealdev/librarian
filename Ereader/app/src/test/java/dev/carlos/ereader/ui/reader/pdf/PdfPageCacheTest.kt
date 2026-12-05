package dev.carlos.ereader.ui.reader.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JVM tests for the page cache used by the reader (M3/T2).
 *
 * The cache is generic instead of `Bitmap`-typed on purpose: the interesting behaviour is the
 * eviction policy, and with `String` values it can be verified here without Android. The screen
 * instantiates it as `PdfPageCache<Int, Bitmap>`.
 */
class PdfPageCacheTest {

    @Test
    fun `get returns null for a page that was never rendered`() {
        val cache = PdfPageCache<Int, String>(maxEntries = 2)

        assertNull(cache.get(7))
        assertEquals(0, cache.size)
    }

    @Test
    fun `put then get returns the stored page`() {
        val cache = PdfPageCache<Int, String>(maxEntries = 2)

        cache.put(3, "page-3")

        assertEquals("page-3", cache.get(3))
        assertEquals(1, cache.size)
    }

    @Test
    fun `the cache never grows past its bound`() {
        val cache = PdfPageCache<Int, String>(maxEntries = 2)

        cache.put(1, "page-1")
        cache.put(2, "page-2")
        cache.put(3, "page-3")

        assertEquals(2, cache.size)
    }

    @Test
    fun `the least recently used page is evicted first`() {
        val cache = PdfPageCache<Int, String>(maxEntries = 2)
        cache.put(1, "page-1")
        cache.put(2, "page-2")

        // Page 1 is the oldest entry, so it is the one a third page pushes out.
        cache.put(3, "page-3")

        assertNull(cache.get(1))
        assertEquals("page-2", cache.get(2))
        assertEquals("page-3", cache.get(3))
    }

    @Test
    fun `reading a page protects it from eviction`() {
        val cache = PdfPageCache<Int, String>(maxEntries = 2)
        cache.put(1, "page-1")
        cache.put(2, "page-2")

        // Swiping back to page 1 must make it the most recently used page again (R26: no
        // re-rasterizing a page the user just looked at).
        assertEquals("page-1", cache.get(1))
        cache.put(3, "page-3")

        assertEquals("page-1", cache.get(1))
        assertNull(cache.get(2))
    }

    @Test
    fun `overwriting a page replaces the value without growing the cache`() {
        val cache = PdfPageCache<Int, String>(maxEntries = 2)
        cache.put(1, "old-1")
        cache.put(2, "page-2")

        cache.put(1, "new-1")

        assertEquals(2, cache.size)
        assertEquals("new-1", cache.get(1))
        assertEquals("page-2", cache.get(2))
    }

    @Test
    fun `clear drops every cached page`() {
        val cache = PdfPageCache<Int, String>(maxEntries = 2)
        cache.put(1, "page-1")
        cache.put(2, "page-2")

        cache.clear()

        assertEquals(0, cache.size)
        assertNull(cache.get(1))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a non positive bound is rejected`() {
        PdfPageCache<Int, String>(maxEntries = 0)
    }
}
