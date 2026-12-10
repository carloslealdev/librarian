package dev.carlos.ereader.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import dev.carlos.ereader.ui.reader.epub.EpubAnnotationTints
import dev.carlos.ereader.ui.reader.spoiler.AntiSpoilerGeometry
import dev.carlos.ereader.ui.reader.spoiler.AntiSpoilerPalette
import dev.carlos.ereader.ui.reader.spoiler.AntiSpoilerPreset
import dev.carlos.ereader.ui.reader.spoiler.AntiSpoilerStyle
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
        // body on the high container, not on `surface`, and their supporting lines use the secondary ink
        // there — two pairs, not one (the T13 verification measured the second one independently).
        ColorPair("$label / sheet and dialog text", s.onSurface, s.surfaceContainerHigh, Role.TEXT),
        ColorPair(
            "$label / sheet secondary text on the sheet container",
            s.onSurfaceVariant,
            s.surfaceContainerHigh,
            Role.TEXT,
        ),
        ColorPair("$label / filled button label", s.onPrimary, s.primary, Role.TEXT),
        ColorPair("$label / secondary button label", s.onSecondary, s.secondary, Role.TEXT),
        ColorPair("$label / tertiary button label", s.onTertiary, s.tertiary, Role.TEXT),
        // FormatBadge (EPUB/PDF) is `primary` text on a `surfaceVariant` chip.
        ColorPair("$label / format badge", s.primary, s.surfaceVariant, Role.TEXT),
        // ReadingStatusBadge (S9) is `onSecondaryContainer` on `secondaryContainer`.
        ColorPair("$label / reading status badge", s.onSecondaryContainer, s.secondaryContainer, Role.TEXT),
        // BookCover's fallback letter when no cover JPEG exists (EPUB uses the primary containers, PDF
        // a tertiary one). The letter itself is painted `onPrimaryContainer` on BOTH formats — see the
        // dedicated probe below, which measures that pair and pins the source.
        ColorPair("$label / epub cover letter", s.onPrimaryContainer, s.primaryContainer, Role.TEXT),
        // Kept measured although nothing paints it today: it is the pairing the PDF letter would switch to
        // if the cover used its own container's ink, and the scheme offers no guarantee about it.
        ColorPair(
            "$label / pdf cover letter in its container's ink",
            s.onTertiaryContainer,
            s.tertiaryContainer,
            Role.TEXT,
        ),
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

    /**
     * The PDF fallback cover's letter: `onPrimaryContainer` ink on a `tertiaryContainer` plate.
     *
     * WHY it needs its own probe rather than a row in [appThemePairs]: the cover is the one place where the
     * app pairs ink and plate from *different* container families. The plate is tertiary (it is the PDF's
     * colour) while the letter — see `BookCover` — paints the primary container's ink for both formats, so
     * `onTertiaryContainer` on `tertiaryContainer` was a pair the app never draws while the pair it does
     * draw went unmeasured (found by the T13 verification). Its ratios are comfortable, which is exactly
     * why nobody had looked: a pair that is never painted can never fail.
     */
    @Test
    fun `the pdf cover letter paints onPrimaryContainer on the tertiaryContainer`() {
        assertPairs(
            listOf("light theme" to LightColorScheme, "dark theme" to DarkColorScheme).map { (label, s) ->
                ColorPair(
                    "$label / pdf fallback cover letter",
                    s.onPrimaryContainer,
                    s.tertiaryContainer,
                    Role.TEXT,
                )
            },
        )

        // The pair above is only the rendered one while the cover keeps pairing those two tokens.
        val library = text("ui/library/LibraryScreen.kt")
        assertTrue(
            "the PDF fallback cover still paints a tertiaryContainer plate",
            library.contains("BookFormat.PDF -> MaterialTheme.colorScheme.tertiaryContainer"),
        )
        assertTrue(
            "the fallback cover letter still paints onPrimaryContainer (the measured ink)",
            library.contains("color = MaterialTheme.colorScheme.onPrimaryContainer"),
        )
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
     * The drag pill over a *fully masked* page, at every preset opacity and over every page theme.
     *
     * This is the strongest-mask bound only, not the real backdrop: it composites the mask at the preset's
     * full opacity, which is true nowhere the pill actually sits on a phone — see
     * [the light-preset pill background comes from the gradient at the pill's real position], which
     * computes the gradient at the pill's real position and is the pair S12 is judged on. Keeping this one
     * too is cheap: it pins the pill's two tones against the darkest backdrop the mask can produce.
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
        // The tone that identifies the pill when its body cannot (see the geometry-aware probe below):
        // painting the body alone was the 1.00:1 pill on a faded mask.
        assertTrue(
            "the pill rings itself with AntiSpoilerPalette.handleBorder",
            overlay.contains("color = AntiSpoilerPalette.handleBorder"),
        )
        // A literal here would bypass the pair this suite just measured.
        listOf("Color.Black", "Color.White").forEach { literal ->
            assertTrue(
                "the overlay paints no colour literal of its own (found `$literal`)",
                !overlay.contains(literal),
            )
        }
    }

    // ---------------------------------------------------------------- the pill at its REAL position

    /**
     * Viewport heights (dp) the probe walks, smallest phone first.
     *
     * WHY the viewport is an input at all: the mask's height is a *fraction* of the viewport
     * ([dev.carlos.ereader.ui.reader.spoiler.AntiSpoilerConfig.heightFraction]) while the pill's lift is a
     * fixed 84 dp ([AntiSpoilerGeometry.SLIDER_CARD_HEIGHT_DP]) — so the smaller the screen, the closer
     * the pill sits to the mask's soft top edge, and the brighter the surface behind it. 568 dp is a
     * small 16:9 phone, 915 dp a large one.
     */
    private val pillViewportsDp = listOf(568, 640, 740, 850, 915)

    /**
     * Mask heights walked: the product default, the mask dragged low (off the pill entirely), and dragged
     * up to half and to the whole viewport — 1.0 is the most the drag allows, so the mask can sit over the
     * pill's band at any alpha in between.
     */
    private val pillHeightFractions = listOf(0.25f, 0.10f, 0.50f, 1f)

    /** The three presets plus the extremes a style-sheet slider reaches. */
    private val pillStyles: List<Pair<String, AntiSpoilerStyle>> =
        AntiSpoilerPreset.entries.map { it.name.lowercase() to it.style } + listOf(
            "opacity 0.30 / softness 1.0" to AntiSpoilerStyle(opacity = 0.3f, softness = 1f),
            "opacity 0 (mask off)" to AntiSpoilerStyle(opacity = 0f, softness = 1f),
        )

    /**
     * Where the pill sits on the screen, in dp above the bottom edge: its real `84..112` band.
     *
     * Read from the production geometry instead of hard-coded, so a change to the pill's lift or height
     * re-derives this probe rather than silently measuring a band the pill no longer occupies.
     */
    private data class PillBand(val bottomDp: Float, val topDp: Float)

    private fun pillBand(): PillBand {
        val placement = AntiSpoilerGeometry.pillPlacement(
            sliderCardDp = AntiSpoilerGeometry.SLIDER_CARD_HEIGHT_DP,
            pillHeightDp = AntiSpoilerGeometry.PILL_HEIGHT_DP,
        )
        return PillBand(
            bottomDp = placement.liftDp.toFloat(),
            topDp = (placement.liftDp + AntiSpoilerGeometry.PILL_HEIGHT_DP).toFloat(),
        )
    }

    /**
     * What is behind the pill at [yAboveBottomDp]: the page, darkened by the mask's *actual* alpha there.
     *
     * This is the whole correction. The mask's alpha is not its configured opacity over the pill's band —
     * it is [AntiSpoilerGeometry.alphaAt] at the pill's position *inside the mask's own box*, and that box
     * is `heightFraction × viewport` tall. On a 568 dp screen the default mask is 142 dp tall and the pill
     * sits 84..112 dp above the bottom edge, i.e. at 0.211..0.408 of the box: inside the fade, where the
     * gradient has reached barely a third of its opacity. A pill a couple of dp above the mask's top edge
     * (a mask dragged down to 0.10) is not over the mask at all.
     *
     * A sample above the mask's top edge clamps to alpha 0 through [AntiSpoilerGeometry.alphaAt] itself, so
     * "the pill is off the mask" needs no special case here — it is the same arithmetic.
     */
    private fun pillBackdrop(
        page: PageTheme,
        style: AntiSpoilerStyle,
        heightFraction: Float,
        viewportDp: Int,
        yAboveBottomDp: Float,
    ): Color {
        val maskHeightDp = heightFraction.coerceIn(0f, 1f) * viewportDp
        val position = if (maskHeightDp <= 0f) 0f else (maskHeightDp - yAboveBottomDp) / maskHeightDp
        val alpha = AntiSpoilerGeometry.alphaAt(style.opacity, style.softness, position)
        return over(AntiSpoilerPalette.mask, alpha, page.background)
    }

    /**
     * THE pair S12 is judged on: the anti-spoiler pill against the backdrop it is actually drawn over.
     *
     * WHY the previous model passed while the control was invisible: `the anti-spoiler drag pill stays
     * visible over the mask` composites the mask at the preset's **full opacity**, which is what the mask
     * paints at its *bottom* edge — 84 dp and more *below* the pill. Recomputed at the pill's real position
     * the same white pill measured 1.36:1 on a 568 dp screen with the LIGHT preset (2.54:1 at 915 dp),
     * 2.57:1 with BALANCED at 568 dp, 1.00:1 with the mask dragged down to a 0.10 height fraction or faded
     * to opacity 0, and 1.09–1.32:1 with the style sheet's opacity at 0.30 and softness at 1.0 — S12(3)'s
     * 3:1 bar for a UI component, missed on every realistic input while the old probe printed 3.22:1 PASS.
     *
     * WHAT it walks: the three presets, the two slider extremes, four mask heights and five viewports, on
     * all three page themes, at both ends of the pill's band (its top edge is the brighter backdrop).
     *
     * HOW the pill clears it: a white body cannot — an opaque white pill measures 1.00:1 on a white page,
     * and the mask may be faded away entirely — so the pill carries a ring of its own
     * ([AntiSpoilerPalette.handleBorder]) and this probe takes the pill's **best-contrasting own tone** as
     * its identifying contrast. That is the WCAG 1.4.11 question as painted: if the ring's contrast with
     * the page falls below 3:1 the ring is indistinguishable from it and the white body is the adjacent
     * colour; if the body's does (a bright page), the ring is the silhouette. Black clears 3:1 above 10 %
     * backdrop luminance, the translucent white body up to about 15 %, and the ranges overlap — so one of the
     * pill's own tones identifies it on every backdrop, which is what "self-contained" means here.
     */
    @Test
    fun `the light-preset pill background comes from the gradient at the pill's real position`() {
        val band = pillBand()
        val shortfalls = mutableListOf<String>()

        pageThemes.forEach { page ->
            pillStyles.forEach { (styleName, style) ->
                pillHeightFractions.forEach { heightFraction ->
                    pillViewportsDp.forEach { viewportDp ->
                        val samples = listOf("top" to band.topDp, "bottom" to band.bottomDp).map { (end, y) ->
                            val backdrop = pillBackdrop(page, style, heightFraction, viewportDp, y)
                            val body = over(AntiSpoilerPalette.handle, AntiSpoilerPalette.handleAlpha, backdrop)
                            PillSample(
                                end = end,
                                body = contrastRatio(body, backdrop),
                                ring = contrastRatio(AntiSpoilerPalette.handleBorder, backdrop),
                            )
                        }
                        val worst = samples.minByOrNull { it.identifying } ?: error("no samples")
                        println(
                            "pill ${page.name} / $styleName / mask $heightFraction / ${viewportDp}dp: " +
                                samples.joinToString(" | ") {
                                    "${it.end} body ${it.body.format()}:1, ring ${it.ring.format()}:1"
                                } +
                                " -> ${worst.identifying.format()}:1 (needs ${Role.UI_COMPONENT.minimum}:1)",
                        )
                        if (worst.identifying < Role.UI_COMPONENT.minimum) {
                            shortfalls += "pill ${page.name} / $styleName / mask $heightFraction / " +
                                "${viewportDp}dp (${worst.end} edge): ${worst.identifying.format()}:1 < " +
                                "${Role.UI_COMPONENT.minimum}:1 (${Role.UI_COMPONENT.name})"
                        }
                    }
                }
            }
        }

        assertTrue(
            "WCAG contrast shortfalls for the anti-spoiler drag pill at its real position:\n" +
                shortfalls.joinToString("\n"),
            shortfalls.isEmpty(),
        )
    }

    /** One end of the pill's band: its body and its ring measured against the same backdrop. */
    private data class PillSample(val end: String, val body: Double, val ring: Double) {
        /** Whichever of the pill's own tones the backdrop fails to hide: the control's contrast. */
        val identifying: Double get() = maxOf(body, ring)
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
