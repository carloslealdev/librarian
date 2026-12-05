package dev.carlos.ereader.ui.reader.pdf

/**
 * Bounded, in-memory cache of rasterized PDF pages (M3 decision L3b).
 *
 * Why cache at all: every [android.graphics.pdf.PdfRenderer.Page.render] call rasterizes natively,
 * which costs tens of milliseconds per page. Without a cache, swiping back to the page just read
 * re-does that work and the swipe stutters (PRD R26 wants a reader that stays smooth with big
 * books).
 *
 * Why generic instead of `Bitmap`-typed: the interesting part is the eviction policy, and with a
 * generic value type it can be unit tested on the JVM without Android. The reader instantiates it
 * as `PdfPageCache<Int, Bitmap>`.
 *
 * Not thread-safe on purpose: the reader touches it from the main thread only (Compose state).
 */
class PdfPageCache<K : Any, V : Any>(
    val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {

    init {
        require(maxEntries > 0) { "maxEntries must be positive, was $maxEntries" }
    }

    // accessOrder = true makes iteration order == recency order: reading an entry moves it to the
    // end, so the first entry of the iteration is always the least recently used one, i.e. the one
    // to evict. That keeps the eviction rule correct without any manual bookkeeping.
    private val entries = LinkedHashMap<K, V>(maxEntries, 0.75f, true)

    /** Number of pages currently held. */
    val size: Int get() = entries.size

    /** The cached page for [key], or null when it still has to be rendered. */
    fun get(key: K): V? = entries[key]

    /**
     * Stores [value] for [key] and evicts the least recently used page when the bound is exceeded.
     *
     * Evicted bitmaps are deliberately NOT recycled: during a fast fling Compose may still be
     * drawing the page that just left the cache, and drawing a recycled bitmap crashes. Letting
     * the garbage collector reclaim them is the safe trade (they are freed on the next GC anyway).
     */
    fun put(key: K, value: V) {
        entries[key] = value
        while (entries.size > maxEntries) {
            val eldest = entries.entries.iterator()
            eldest.next()
            eldest.remove()
        }
    }

    /** Drops every cached page; used when the document is closed (the bitmaps become GC garbage). */
    fun clear() = entries.clear()

    companion object {
        /**
         * Small on purpose: the pager keeps at most a couple of pages alive, and full-screen
         * bitmaps are large (a 1080x1920 ARGB_8888 page is ~8 MB). Caching more would risk
         * an OutOfMemoryError on low-end devices long before it helps.
         */
        const val DEFAULT_MAX_ENTRIES = 4
    }
}
