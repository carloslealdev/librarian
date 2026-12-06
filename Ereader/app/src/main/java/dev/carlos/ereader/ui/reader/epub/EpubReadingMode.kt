package dev.carlos.ereader.ui.reader.epub

/**
 * How the reflowable EPUB is laid out on screen (M4/T2, spec S1: "paginated mode and scroll mode").
 *
 * Both modes are the *same* text, re-flowed by Readium into either a two-axis pager (one column per
 * screen) or one continuous scroller. Only the `scroll` flag of the navigator's preferences changes,
 * which is why this is an enum and not a second reader implementation.
 *
 * WHY plain Kotlin with no Readium types: the mapping onto
 * [org.readium.navigator.web.reflowable.preferences.ReflowableWebPreferences] happens in the Android-side
 * host, so the rule ("toggling always lands on the other mode") stays unit testable on the JVM
 * ([EpubReadingModeTest]). Constructing Readium objects here would drag a WebView-based library into a
 * test that only needs a boolean.
 *
 * Persisted since M4/T5 in [dev.carlos.ereader.data.ReaderSettings.isScroll] (S3): the mode is a reading
 * preference that survives a cold start, and [fromScroll] is the seam a reopened book goes through.
 */
enum class EpubReadingMode(val isScroll: Boolean) {
    /** One screenful of text per "page"; turning a page is a horizontal swipe (Readium's default). */
    PAGINATED(isScroll = false),

    /** One continuous column scrolled vertically, like a web page. */
    SCROLL(isScroll = true);

    /** The other mode: what the chrome action shows and produces. */
    fun toggled(): EpubReadingMode = if (isScroll) PAGINATED else SCROLL

    companion object {
        /**
         * The mode a persisted `scroll` flag describes.
         *
         * WHY the persisted value is the flag and not the enum name: the flag is what Readium is
         * configured with, so this is the only conversion in the whole path — and it lives next to
         * [isScroll], where a reversed boolean would be visible.
         */
        fun fromScroll(isScroll: Boolean): EpubReadingMode = if (isScroll) SCROLL else PAGINATED
    }
}
