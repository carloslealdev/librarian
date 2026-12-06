package dev.carlos.ereader.ui.reader.epub

/**
 * How the reflowable EPUB is laid out on screen (M4/T2, spec S1: "paginated mode and scroll mode").
 *
 * Both modes are the *same* text, re-flowed by Readium into either a two-axis pager (one column per
 * screen) or one continuous scroller. Only the `scroll` flag of the navigator's preferences changes,
 * which is why this is an enum and not a second reader implementation.
 *
 * WHY plain Kotlin with no Readium types: the mapping onto
 * [org.readium.navigator.web.reflowable.preferences.ReflowableWebPreferences] happens in the
 * Android-side host, so the rule ("toggling always lands on the other mode") stays unit testable on
 * the JVM ([EpubReadingModeTest]). Constructing Readium objects here would drag a WebView-based
 * library into a test that only needs a boolean.
 *
 * In-memory on purpose: the choice survives rotation (the screen keeps it in `rememberSaveable`)
 * but not an app restart. Persisting reading preferences per book is M4/T5 (S3), which will read
 * this enum's `isScroll` out of DataStore/Room instead of a Compose state.
 */
enum class EpubReadingMode(val isScroll: Boolean) {
    /** One screenful of text per "page"; turning a page is a horizontal swipe (Readium's default). */
    PAGINATED(isScroll = false),

    /** One continuous column scrolled vertically, like a web page. */
    SCROLL(isScroll = true);

    /** The other mode: what the chrome action shows and produces. */
    fun toggled(): EpubReadingMode = if (isScroll) PAGINATED else SCROLL
}
