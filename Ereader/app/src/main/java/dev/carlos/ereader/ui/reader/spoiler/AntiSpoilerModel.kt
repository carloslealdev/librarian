package dev.carlos.ereader.ui.reader.spoiler

/**
 * Pure rules for the anti-spoiler overlay (M5/T1, PRD R21).
 *
 * The overlay is a mask anchored to the bottom of the screen that hides the last lines of the
 * page while reading. Two numbers describe it: how much of the viewport it covers
 * ([AntiSpoilerConfig.heightFraction]) and how it paints — a fade from transparent at its top edge
 * to opaque at its bottom edge, where [AntiSpoilerConfig.softness] is the fraction of the overlay
 * height used by that fade and [AntiSpoilerConfig.opacity] is the alpha reached at the bottom.
 *
 * Keeping this arithmetic here (instead of inside composable code) means both readers share one
 * verified mapping and the masking math runs as plain JVM tests.
 */
data class AntiSpoilerConfig(
    /** Fraction of the viewport height covered by the overlay, 0..1. */
    val heightFraction: Float,
    /** Alpha at the bottom edge of the overlay, 0..1. */
    val opacity: Float,
    /** Fraction of the overlay height used by the gradient fade, 0..1. */
    val softness: Float,
) {
    companion object {
        /**
         * Product default: cover the last quarter of the screen with a fully hiding mask whose top
         * third fades in, so the boundary is a gradient instead of a hard line.
         */
        val Default = AntiSpoilerConfig(
            heightFraction = 0.25f,
            opacity = 1f,
            softness = 0.35f,
        )
    }
}

/**
 * How the anti-spoiler mask paints, independent of how tall it is (M5/T4, PRD R24 "configurable
 * opacity, gradient softness, and quick presets").
 *
 * WHY this is a model of its own instead of two more fields on [dev.carlos.ereader.data.ReaderSettings]:
 * the mask style belongs to the anti-spoiler feature (it is the feature's own look, not a property of
 * the text), and keeping it out of [dev.carlos.ereader.data.ReaderSettings] leaves the EPUB settings
 * contract exactly as M4 verified it. It is still *global* rather than per book — R23's per-book rule
 * is about the height, which is a property of the book's layout; how hard the filter hides is a habit
 * of the reader (same reasoning as [dev.carlos.ereader.data.ReaderSettings]).
 *
 * The two numbers mean exactly what [AntiSpoilerConfig.opacity] and [AntiSpoilerConfig.softness] mean;
 * they are a config's paint half without the height.
 */
data class AntiSpoilerStyle(
    /** Alpha at the bottom edge of the mask, 0..1. */
    val opacity: Float,
    /** Fraction of the mask height used by the gradient fade, 0..1. */
    val softness: Float,
) {

    /**
     * Applies a quick preset: its pair *replaces* both numbers at once.
     *
     * WHY wholesale and not "set opacity only": the presets are three answers to one question
     * ("how much do I want hidden?"), so "Full" on a hand-softened style must not keep the old
     * gradient — a preset that only moved one number would not be the look its label promises.
     */
    fun withPreset(preset: AntiSpoilerPreset): AntiSpoilerStyle = preset.style

    companion object {
        /** The paint settings a reader who never opened the sheet gets: today's hard-coded look. */
        val Default = AntiSpoilerStyle(
            opacity = AntiSpoilerConfig.Default.opacity,
            softness = AntiSpoilerConfig.Default.softness,
        )

        /**
         * Style resolved from the two stored preferences.
         *
         * `null` means "never stored": that field falls back to [Default] so an upgrade paints the
         * mask exactly as it looked before the setting existed. Numbers outside 0..1 (an older
         * build, a hand-edited row) clamp here for the same reason
         * [AntiSpoilerGeometry.initialHeightFraction] clamps the height: a mask with an alpha above
         * 1 or a gradient beyond its own box is a bug the user cannot fix from the UI.
         */
        fun fromStored(opacity: Float?, softness: Float?): AntiSpoilerStyle = AntiSpoilerStyle(
            opacity = opacity?.coerceIn(0f, 1f) ?: Default.opacity,
            softness = softness?.coerceIn(0f, 1f) ?: Default.softness,
        )
    }
}

/**
 * The three quick presets of the anti-spoiler sheet (M5/T4, PRD R24 "quick presets").
 *
 * Deliberately three and not a free-form "save my style": the setting answers "how much of the page
 * am I willing to lose?" — light fades gently, balanced is slightly stronger than the old default,
 * full is a hard opaque block for the last lines. Each preset carries a complete [AntiSpoilerStyle],
 * which is what makes a chip a one-tap look instead of two slider moves.
 */
enum class AntiSpoilerPreset(val style: AntiSpoilerStyle) {
    /** A long, gentle fade: use when the text is dense and every line counts. */
    LIGHT(AntiSpoilerStyle(opacity = 0.6f, softness = 0.6f)),

    /** The middle ground: most of the last lines hidden, with a visible gradient at the boundary. */
    BALANCED(AntiSpoilerStyle(opacity = 0.85f, softness = 0.35f)),

    /** Nothing shows through and the boundary is a hard edge: the strongest anti-spoiler. */
    FULL(AntiSpoilerStyle(opacity = 1f, softness = 0f)),
}

/**
 * Geometry of the anti-spoiler mask. `positionFraction` runs from 0 at the TOP edge of the overlay
 * to 1 at its BOTTOM edge (the bottom edge of the screen).
 */
object AntiSpoilerGeometry {

    /** Overlay height in pixels for a viewport: the fraction clamped to the viewport itself. */
    fun overlayHeightPx(viewportHeightPx: Int, heightFraction: Float): Int {
        val viewport = viewportHeightPx.coerceAtLeast(0)
        val clamped = heightFraction.coerceIn(0f, 1f)
        return (viewport * clamped).toInt().coerceIn(0, viewport)
    }

    /** Alpha of the mask at [positionFraction]: linear fade over the softness zone, opaque below. */
    fun alphaAt(opacity: Float, softness: Float, positionFraction: Float): Float {
        val maxAlpha = opacity.coerceIn(0f, 1f)
        val fade = softness.coerceIn(0f, 1f)
        val position = positionFraction.coerceIn(0f, 1f)
        if (fade <= 0f) return maxAlpha
        return if (position >= fade) maxAlpha else maxAlpha * (position / fade)
    }

    /**
     * Height fraction a book opens with (M5/T3, PRD R23 "height persisted per book").
     *
     * A book the user has adjusted remembers its own mask height; a book they never touched has
     * nothing stored and opens with [AntiSpoilerConfig.Default]. The stored number is clamped here
     * for the same reason [drag][AntiSpoilerDrag.drag] clamps its result: it may come from an older
     * build or a hand-edited row, and a mask taller than the viewport (or negative) would be a bug
     * the user cannot fix from the UI.
     */
    fun initialHeightFraction(stored: Float?): Float =
        stored?.coerceIn(0f, 1f) ?: AntiSpoilerConfig.Default.heightFraction

    /**
     * Height (dp) of the readers' floating bottom slider card.
     *
     * Both [dev.carlos.ereader.ui.reader.ReaderPageSlider] and its EPUB counterpart build one
     * Material3 `Surface` whose height adds up to 12 (Surface vertical padding) + 6 (Row vertical
     * padding) + 48 (the Slider's minimum interactive size) + 6 + 12 = 84 dp. The drag pill has to
     * clear this whole footprint, not just the visible slider bar.
     *
     * Since M8/T3 this is also the *pre-measurement* fallback of [pillPlacement]: the readers pass
     * the height of the chrome they actually compose (slider card or page-counter pill), and before
     * the first layout has measured it the pill starts here — where it sat before M8/T3.
     */
    const val SLIDER_CARD_HEIGHT_DP = 84

    /** Height (dp) of the anti-spoiler drag pill (see [AntiSpoilerDragHandle]). */
    const val PILL_HEIGHT_DP = 28

    /** Breathing room (dp) between the top of the lifted pill and the top of the edge zone. */
    const val EDGE_ZONE_MARGIN_DP = 8

    /**
     * Where the drag pill has to sit above the bottom edge, and how much of that edge the filter
     * may claim as a drag start. Both numbers come from [pillPlacement] so they cannot disagree.
     */
    data class PillPlacement(
        /** Distance (dp) between the bottom edge of the viewport and the pill's bottom edge. */
        val liftDp: Int,
        /** Height (dp) of the bottom edge zone a drag may start in. */
        val edgeZoneDp: Int,
    )

    /**
     * Placement of the drag pill relative to the bottom chrome it has to clear (M5/T3 fix; M8/T3
     * generalizes *which* chrome, spec S3).
     *
     * WHY this is a rule and not two constants: the pill used to be lifted by 48 dp while the
     * readers' slider card is 84 dp tall, so with the slider visible the pill sat *behind* the card
     * and the slider's own ~64 dp gesture band stole its lower half — the mask gesture was
     * unreachable instead of merely low. Expressing the placement from the chrome it clears keeps
     * the two numbers consistent:
     *  - `liftDp` == the chrome height: the pill's bottom edge is at the chrome's top edge, never
     *    inside its hit area.
     *  - `edgeZoneDp` >= `liftDp` + [pillHeightDp] + [EDGE_ZONE_MARGIN_DP]: the zone
     *    [AntiSpoilerDrag.isEdgeStart] compares against reaches above the pill's top edge (plus one
     *    margin), so a drag that starts on the pill is always claimed.
     *
     * M8/T3 (S3): "la pill del filtro anti spoiler actualmente tapa las ultimas lineas de la
     * paguina". The bottom chrome is not always the 84 dp slider card: with the chrome hidden the
     * readers fall back to their page-counter pill ("justo encima de la pill del contador de
     * paginas", ~40 dp of text and padding), and the old fixed lift left the drag pill floating over
     * the page's last lines. The reader measures the chrome that is actually on screen and passes it
     * here; `null` means "not measured yet" (the first composition, before layout) and falls back to
     * [SLIDER_CARD_HEIGHT_DP], so the pill settles one frame later instead of flashing at the edge.
     *
     * Negative inputs clamp to 0: a negative lift would push the pill out of the box, a negative
     * zone would make every gesture fail the edge check.
     */
    fun pillPlacement(bottomChromeDp: Int?, pillHeightDp: Int): PillPlacement {
        val lift = (bottomChromeDp ?: SLIDER_CARD_HEIGHT_DP).coerceAtLeast(0)
        val pill = pillHeightDp.coerceAtLeast(0)
        return PillPlacement(
            liftDp = lift,
            edgeZoneDp = lift + pill + EDGE_ZONE_MARGIN_DP.coerceAtLeast(0),
        )
    }
}

/**
 * The height this book's mask is at, plus the memory of which height is already on disk
 * (M5/T3, PRD R23 "height persisted per book").
 *
 * This is the seed/dedupe/flush policy extracted out of the composable so it can be verified as
 * plain JVM tests: "does opening this book need a write?". Two rules:
 *  - **Seed:** [height] starts from the stored value *resolved* through
 *    [AntiSpoilerGeometry.initialHeightFraction] (clamped, or the product default when nothing is
 *    stored), and `saved` is seeded from that same resolved value. Seeding `saved` from the raw row
 *    instead made a never-adjusted book (stored `null`, opening at 0.25) look dirty, so the first
 *    debounce pinned "never adjusted" to 0.25 forever.
 *  - **Dedupe:** [changedSinceSave] is true only while the mask differs from what is on disk, so a
 *    book that is merely opened — or dragged and dragged back — writes nothing. [markSaved] is
 *    called by the writer when it hands the value to the repository, and only then.
 *
 * Deliberately not thread-safe and not a Compose state holder: one instance per open book, mutated
 * only from the UI thread / composition, so the composable can mirror it into `mutableStateOf` for
 * recomposition without the policy knowing about Compose.
 */
internal class SpoilerHeightStore(stored: Float?) {

    /** Mask height fraction, already clamped to 0..1. */
    var height: Float = AntiSpoilerGeometry.initialHeightFraction(stored)
        private set

    /** The height last handed to the writer, resolved the same way [height] was seeded. */
    private var saved: Float = height

    /** Applies a vertical finger delta, exactly as the overlay's gesture reports it. */
    fun drag(dragDeltaYPx: Float, viewportHeightPx: Int) {
        height = AntiSpoilerDrag.drag(height, dragDeltaYPx, viewportHeightPx)
    }

    /** Whether the current [height] still needs to be written. */
    fun changedSinceSave(): Boolean = height != saved

    /** Records that [height] is on disk now. */
    fun markSaved() {
        saved = height
    }
}
