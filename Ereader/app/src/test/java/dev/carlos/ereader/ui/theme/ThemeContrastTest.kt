package dev.carlos.ereader.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import dev.carlos.ereader.ui.reader.epub.EpubAnnotationTints
import dev.carlos.ereader.ui.reader.spoiler.AntiSpoilerPalette
import dev.carlos.ereader.ui.reader.spoiler.AntiSpoilerPreset
import java.io.File
import java.util.Locale
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WCAG AA contrast for every colour pair the app paints (M6/T13, spec S12/R28 "contrast in both
 * themes").
 *
 * WHAT is measured: the ratio between a foreground the app paints and the background it paints that
 * foreground *on*, computed the WCAG 2.x way — relative luminance over linearised sRGB channels, ratio
 * `(L1 + 0.05) / (L2 + 0.05)` with `L1` the lighter of the two. Each pair carries a [Role], and the role
 * decides the bar: **text needs 4.5:1**, **large text and UI components need 3:1**.
 *
 * WHY a JVM test and not an eyeball: "both themes" is a matrix (light/dark app themes × day/sepia/night
 * page themes × annotation tints × badge chips × the spoiler pill), and a person comparing forty pairs
 * by hand will pass the one that is 4.3:1. The arithmetic cannot. The palettes are read from the **real**
 * scheme objects ([LightColorScheme], [DarkColorScheme]) and the **real** tint/palette values
 * ([EpubAnnotationTints], [AntiSpoilerPalette]), so a future colour change is measured rather than copied
 * into a test that quietly keeps asserting the old numbers.
 *
 * WHAT it deliberately does not measure, and why:
 *  - **Material3's own defaults are not re-derived.** The pairs below are the ones this app's composables
 *    actually combine; the rest of the scheme is Material's contract, and its dynamic-colour variant
 *    (Android 12+) is the wallpaper's, not ours.
 *  - **Decorative separators.** `outlineVariant` paints the dividers and the *unselected* thumbnail
 *    border, where the page number underneath already names the cell; WCAG 1.4.11 exempts elements that
 *    carry no information. The *selected* thumbnail border is `primary` and is measured
 *    ([appThemePairs]).
 *  - **The anti-spoiler mask against the text it hides.** That pair is *meant* to be low: hiding the last
 *    lines is the feature, and requiring 4.5:1 there would ask the mask not to mask. What must be legible
 *    is the drag pill over the mask, and that is measured ([spoilerPairs]).
 *
 * HOW to read a failure: the assertion message names the pair (`<scheme> / <what>`), the ratio it
 * measured and the bar it missed, e.g.
 * `reader chrome / epub position pill over the day page: 4.12:1 < 4.5 (TEXT)`. Every measured ratio is
 * also printed, so `./gradlew test --tests '*ThemeContrastTest*' --info` doubles as the evidence table.
 */
class ThemeContrastTest {

    private val sourceRoot = File("src/main/java/dev/carlos/ereader")

    // ---------------------------------------------------------------- the two app themes

    /**
     * The pairs the app's own composables combine out of the scheme, per theme.
     *
     * Named after the *surface* the colour is painted on rather than after the token, so a failure reads
     * as a place on screen: "reading status badge", not "onSecondaryContainer/secondaryContainer".
     */
    private fun appThemePairs(label: String, s: ColorScheme): List<ColorPair> = listOf(
        ColorPair("$label / body text", s.onSurface, s.surface, Role.TEXT),
        ColorPair("$label / secondary text and icons", s.onSurfaceVariant, s.surface, Role.TEXT),
        ColorPair("$label / secondary text on a variant surface", s.onSurfaceVariant, s.surfaceVariant, Role.TEXT),
        // Sheets and dialogs (sort & filter, bookmarks, annotations, backup, note editor) paint their
        // body on the high container, not on `surface`.
        ColorPair("$label / sheet and dialog text", s.onSurface, s.surfaceContainerHigh, Role.TEXT),
        ColorPair("$label / filled button label", s.onPrimary, s.primary, Role.TEXT),
        ColorPair("$label / secondary button label", s.onSecondary, s.secondary, Role.TEXT),
        ColorPair("$label / tertiary button label", s.onTertiary, s.tertiary, Role.TEXT),
        // FormatBadge (EPUB/PDF) is `primary` text on a `surfaceVariant` chip.
        ColorPair("$label / format badge", s.primary, s.surfaceVariant, Role.TEXT),
        // ReadingStatusBadge (S9) is `onSecondaryContainer` on `secondaryContainer`.
        ColorPair("$label / reading status badge", s.onSecondaryContainer, s.secondaryContainer, Role.TEXT),
        // BookCover's fallback letter when no cover JPEG exists (EPUB uses the primary containers, PDF
        // the tertiary ones).
        ColorPair("$label / epub cover letter", s.onPrimaryContainer, s.primaryContainer, Role.TEXT),
        ColorPair("$label / pdf cover letter", s.onTertiaryContainer, s.tertiaryContainer, Role.TEXT),
        // The "unsupported file" glyph on that same fallback cover is an icon, so it is a UI component.
        ColorPair(
            "$label / unsupported book glyph on the epub cover",
            s.error,
            s.primaryContainer,
            Role.UI_COMPONENT,
        ),
        ColorPair(
            "$label / unsupported book glyph on the pdf cover",
            s.error,
            s.tertiaryContainer,
            Role.UI_COMPONENT,
        ),
        ColorPair("$label / scan warning banner", s.onErrorContainer, s.errorContainer, Role.TEXT),
        // Toolbar/action icons tint with `primary` directly on the page (library bar, TOC/back actions,
        // the "continue reading" glyph, a selected TOC cell's number).
        ColorPair("$label / action icon on the page", s.primary, s.surface, Role.UI_COMPONENT),
        // LinearProgressIndicator: `primary` ink on its `secondaryContainer` track.
        ColorPair("$label / library progress bar", s.primary, s.secondaryContainer, Role.UI_COMPONENT),
    )

    @Test
    fun `the light app theme clears WCAG AA`() {
        assertPairs(appThemePairs("light theme", LightColorScheme))
    }

    @Test
    fun `the dark app theme clears WCAG AA`() {
        assertPairs(appThemePairs("dark theme", DarkColorScheme))
    }

    // ---------------------------------------------------------------- the reader page themes

    /**
     * The three R14 page themes (day / sepia / night).
     *
     * They are **not** the app's colours: `EpubReadiumPreferences` hands the choice to Readium's own
     * palettes (`ReflowableWebPreferences.LightTheme` / `SepiaTheme` / `DarkTheme`), and those cannot be
     * constructed here (their static initialiser calls `android.graphics.Color.parseColor`, a stub in
     * unit tests). So the values are transcribed from readium-navigator-web-reflowable 3.4.0 and pinned
     * against the mapping by [the page themes still come from Readium's palettes] — if the app ever
     * paints its own page colours, that test fails and these numbers get re-derived from the new source
     * instead of going stale.
     */
    private data class PageTheme(
        val name: String,
        val background: Color,
        val text: Color,
        val link: Color,
        val visited: Color,
    )

    private val pageThemes = listOf(
        // ReflowableWebPreferences.LightTheme: #121212 on #FFFFFF.
        PageTheme(
            name = "day page",
            background = Color(0xFFFFFFFF),
            text = Color(0xFF121212),
            link = Color(0xFF0000EE),
            visited = Color(0xFF551A8B),
        ),
        // ReflowableWebPreferences.SepiaTheme: the same ink on #faf4e8.
        PageTheme(
            name = "sepia page",
            background = Color(0xFFFAF4E8),
            text = Color(0xFF121212),
            link = Color(0xFF0000EE),
            visited = Color(0xFF551A8B),
        ),
        // ReflowableWebPreferences.DarkTheme: #FEFEFE on #000000, with the night link colours.
        PageTheme(
            name = "night page",
            background = Color(0xFF000000),
            text = Color(0xFFFEFEFE),
            link = Color(0xFF63CAFF),
            visited = Color(0xFF0099E5),
        ),
    )

    @Test
    fun `the reader page themes clear WCAG AA`() {
        val pairs = pageThemes.flatMap { page ->
            listOf(
                ColorPair("${page.name} / body text", page.text, page.background, Role.TEXT),
                ColorPair("${page.name} / link", page.link, page.background, Role.TEXT),
                ColorPair("${page.name} / visited link", page.visited, page.background, Role.TEXT),
            )
        }
        assertPairs(pairs)
    }

    @Test
    fun `the page themes still come from Readium's palettes`() {
        val mapping = text("ui/reader/epub/EpubReadiumPreferences.kt")

        // The transcription above is only true while the app keeps handing R14's three themes to the
        // engine's own palettes. Overriding a colour here (the shape a "fix the reading colours" change
        // would take) moves the page colours into our code, and then they have to be measured from our
        // code.
        listOf(
            "ReflowableWebPreferences.LightTheme",
            "ReflowableWebPreferences.SepiaTheme",
            "ReflowableWebPreferences.DarkTheme",
        ).forEach { palette ->
            assertTrue("the reader still maps a page theme to Readium's $palette", mapping.contains(palette))
        }
        listOf("backgroundColor =", "textColor =", "linkColor =", "visitedColor =").forEach { override ->
            assertTrue(
                "no page colour is overridden inline (found `$override`); if the app starts painting the " +
                    "page itself, re-derive the page pairs in ThemeContrastTest from that source",
                !mapping.contains(override),
            )
        }
    }

    // ---------------------------------------------------------------- the reader chrome over those pages

    /**
     * The two floating reading controls, which are app-themed but painted *over* a page the app does not
     * paint: the "Chapter 12 (15/32)" / "3 / 120" pill and the slider card.
     *
     * Both are translucent `surfaceVariant` over whatever theme the book is set to, so the worst case is
     * the app theme and the page theme disagreeing — a dark app theme over a day page, a light app theme
     * over a night page. That cross-layer composite is what is measured here; it is also the reason the
     * label text (inherited `onBackground`) is the foreground.
     */
    private fun readerChromePairs(label: String, s: ColorScheme): List<ColorPair> =
        pageThemes.flatMap { page ->
            listOf(
                ColorPair(
                    "$label / position pill over the ${page.name}",
                    s.onBackground,
                    over(s.surfaceVariant, PILL_ALPHA, page.background),
                    Role.TEXT,
                ),
                ColorPair(
                    "$label / slider card label over the ${page.name}",
                    s.onBackground,
                    over(s.surfaceVariant, SLIDER_CARD_ALPHA, page.background),
                    Role.TEXT,
                ),
            )
        }

    @Test
    fun `the reader chrome clears WCAG AA over every page theme`() {
        assertPairs(
            readerChromePairs("light theme", LightColorScheme) +
                readerChromePairs("dark theme", DarkColorScheme),
        )
    }

    // ---------------------------------------------------------------- annotation tints (S10)

    /**
     * Highlights and notes are translucent decorations drawn *behind* the book's own text, so the pair
     * that matters is "the page's ink over the tinted page" — a tint that swallows the sentence it marks
     * would be worse than no highlight at all. Measured for both tints over all three page themes.
     */
    @Test
    fun `annotation tints keep the marked text legible`() {
        val tints = listOf(
            "highlight" to EpubAnnotationTints.HIGHLIGHT,
            "note" to EpubAnnotationTints.NOTE,
        )
        val pairs = pageThemes.flatMap { page ->
            tints.map { (tintName, argb) ->
                val tint = Color(argb)
                ColorPair(
                    "${tintName} tint on the ${page.name}",
                    page.text,
                    over(tint, tint.alpha, page.background),
                    Role.TEXT,
                )
            }
        }
        assertPairs(pairs)
    }

    // ---------------------------------------------------------------- the anti-spoiler overlay (R21/R24)

    /**
     * The drag pill over the mask, at every preset opacity and over every page theme.
     *
     * The pill is lifted above the readers' bottom slider card, which puts it inside the bottom band of
     * the mask where the gradient has already reached its configured opacity — so "what is behind the
     * pill" is the page, darkened by the mask at that opacity. The LIGHT preset is the demanding case: the
     * less the mask hides, the brighter the surface the white pill has to stand out from.
     */
    @Test
    fun `the anti-spoiler drag pill stays visible over the mask`() {
        val pairs = pageThemes.flatMap { page ->
            AntiSpoilerPreset.entries.map { preset ->
                val maskedPage = over(AntiSpoilerPalette.mask, preset.style.opacity, page.background)
                ColorPair(
                    "anti-spoiler pill over the ${preset.name.lowercase()} mask on the ${page.name}",
                    over(AntiSpoilerPalette.handle, AntiSpoilerPalette.handleAlpha, maskedPage),
                    maskedPage,
                    Role.UI_COMPONENT,
                )
            }
        }
        assertPairs(pairs)
    }

    @Test
    fun `the anti-spoiler overlay paints the measured palette`() {
        val overlay = text("ui/reader/spoiler/AntiSpoilerOverlay.kt")

        assertTrue(
            "the mask paints AntiSpoilerPalette.mask",
            overlay.contains("val mask = AntiSpoilerPalette.mask"),
        )
        assertTrue(
            "the pill paints AntiSpoilerPalette.handle at handleAlpha",
            overlay.contains(
                ".background(AntiSpoilerPalette.handle.copy(alpha = AntiSpoilerPalette.handleAlpha))",
            ),
        )
        // A literal here would bypass the pair this suite just measured.
        listOf("Color.Black", "Color.White").forEach { literal ->
            assertTrue(
                "the overlay paints no colour literal of its own (found `$literal`)",
                !overlay.contains(literal),
            )
        }
    }

    // ---------------------------------------------------------------- hardcoded colours

    /**
     * The PDF reader paints its reading surface white in every app theme — the page is paper, not a
     * surface (`PdfPageSlot`) — so anything drawn *on* that plate needs ink that is dark in both themes.
     * The rendering spinner used to inherit the theme's `primary`, which is lavender in the dark scheme.
     */
    /**
     * The PDF reader paints its reading surface white in every app theme — the page is paper, not a
     * surface (`PdfPageSlot`) — so anything drawn *on* that plate needs ink that is dark in both themes.
     * The rendering spinner used to inherit the theme's `primary`, which measured **1.70:1** on white in
     * the dark scheme (lavender ink on paper) before this pass gave the plate its own [PaperInk].
     */
    @Test
    fun `the pdf paper plate keeps its spinner visible in both themes`() {
        assertPairs(
            listOf(
                ColorPair("pdf paper plate / rendering spinner", PaperInk, Color.White, Role.UI_COMPONENT),
            ),
        )
    }

    @Test
    fun `the pdf plate spinner paints the measured ink`() {
        val screen = text("ui/reader/PdfReaderScreen.kt")

        // The pair above is only true while the spinner actually paints that colour: inheriting the
        // theme again would restore the 1.70:1 pairing the dark scheme had.
        assertTrue(
            "the page-rendering spinner paints PaperInk over the white plate",
            screen.contains("CircularProgressIndicator(color = PaperInk)"),
        )
    }

    // ---------------------------------------------------------------- the machinery

    /** What a pair is, which decides the bar it has to clear. */
    private enum class Role(val minimum: Double) {
        /** Body/label text: WCAG AA 1.4.3, normal size (4.5:1). */
        TEXT(4.5),

        /** WCAG AA 1.4.3's large-text allowance: >= 18pt, or >= 14pt bold (3:1). */
        LARGE_TEXT(3.0),

        /** WCAG AA 1.4.11, non-text contrast for icons, glyphs, borders and indicators (3:1). */
        UI_COMPONENT(3.0),
    }

    private data class ColorPair(
        val name: String,
        val foreground: Color,
        val background: Color,
        val role: Role,
    )

    /**
     * Asserts every pair, collecting *all* shortfalls before failing.
     *
     * WHY collect: one failing pair aborts nothing else, so a run reports the whole contrast debt in one
     * pass instead of one colour per run. The table is printed so `--info` shows the measured ratios of
     * the pairs that pass too — S12 asks for the numbers, not just the verdict.
     */
    private fun assertPairs(pairs: List<ColorPair>) {
        val shortfalls = pairs.mapNotNull { pair ->
            val ratio = contrastRatio(pair.foreground, pair.background)
            println(
                "contrast ${ratio.format()}:1 (needs ${pair.role.minimum}:1, ${pair.role.name}) ${pair.name}",
            )
            if (ratio < pair.role.minimum) {
                "${pair.name}: ${ratio.format()}:1 < ${pair.role.minimum}:1 (${pair.role.name})"
            } else {
                null
            }
        }

        assertTrue(
            "WCAG contrast shortfalls:\n" + shortfalls.joinToString("\n"),
            shortfalls.isEmpty(),
        )
    }

    /**
     * Two decimals, with a dot — not the JVM's default locale, which would print `2,28` on a machine set
     * to a comma-decimal language and make a failure message harder to compare with the WCAG spec.
     */
    private fun Double.format(): String = String.format(Locale.ROOT, "%.2f", this)

    /**
     * WCAG 2.x contrast ratio between two opaque colours.
     *
     * The channels are linearised first (`c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ^ 2.4`), then
     * weighted into relative luminance (0.2126 R + 0.7152 G + 0.0722 B), and the ratio is
     * `(lighter + 0.05) / (darker + 0.05)`.
     */
    private fun contrastRatio(first: Color, second: Color): Double {
        val a = relativeLuminance(first)
        val b = relativeLuminance(second)
        val lighter = maxOf(a, b)
        val darker = minOf(a, b)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Color): Double =
        0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)

    private fun channel(value: Float): Double {
        val v = value.toDouble()
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    /**
     * What a translucent colour looks like once it is painted over [background].
     *
     * Needed because half of this app's surfaces are translucent on purpose (the pills, the slider cards,
     * the annotation tints, the spoiler mask): the colour the user sees — and therefore the colour a
     * contrast ratio is about — is the composite, not the literal.
     */
    private fun over(top: Color, alpha: Float, background: Color): Color {
        val a = alpha.coerceIn(0f, 1f)
        return Color(
            red = top.red * a + background.red * (1f - a),
            green = top.green * a + background.green * (1f - a),
            blue = top.blue * a + background.blue * (1f - a),
        )
    }

    private fun text(relativePath: String): String {
        val file = File(sourceRoot, relativePath)
        assertTrue("source not found at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    private companion object {
        /** The position pill's `surfaceVariant.copy(alpha = 0.9f)`. */
        const val PILL_ALPHA = 0.9f

        /** The slider cards' `surfaceVariant.copy(alpha = 0.92f)`. */
        const val SLIDER_CARD_ALPHA = 0.92f
    }
}
