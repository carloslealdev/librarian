package dev.carlos.ereader.data

/**
 * The reading-settings model: every value the reader accepts, and every rule about what is legal
 * (M4/T5, spec S3/R14: "Reading settings: font family/size, line spacing, margins, theme (day / sepia /
 * night), brightness").
 *
 * WHY the model lives apart from the store (`ReaderPreferences`): the store knows *where* a setting is
 * persisted, this file knows *what* a setting may be. The sheet, the Readium preferences and DataStore
 * all agree because they agree with this file — clamping in three places would drift.
 *
 * Everything here is pure Kotlin on purpose: the rules that are easy to get subtly wrong (an absent key,
 * an unknown enum name, a slider end, a stored 0 brightness) are covered by [ReaderSettingsTest] on the
 * JVM instead of by opening a book on a phone.
 */

/** Which page colour scheme the reader paints (S3/R14: "day / sepia / night"). */
enum class ReaderTheme {
    DAY,
    SEPIA,
    NIGHT,
}

/**
 * The body faces the settings sheet offers (S3/R14 "font family").
 *
 * WHY this short list and not a font picker: Readium's reflowable navigator can only render a family it
 * has declared to the WebView. It ships one font (OpenDyslexic) and exposes the CSS generic families for
 * everything else, so these five are the choices that are *guaranteed* to render on any device. An
 * arbitrary font name would silently fall back to the system default — a setting that looks applied and
 * is not.
 *
 * [PUBLISHER] means "no override": the book keeps the fonts its designer chose, which is why it is the
 * default.
 */
enum class ReaderFontFamily {
    PUBLISHER,
    SERIF,
    SANS_SERIF,
    MONOSPACE,
    OPEN_DYSLEXIC,
}

/**
 * The brightness setting's stored-value semantics (S3/R14 "brightness").
 *
 * Two facts live here because both the model (what is a valid stored value) and the UI (how the slider
 * and the window use it) depend on them, and duplicating either would let them drift apart.
 */
object ReaderBrightness {

    /**
     * "Follow the system brightness" as a stored Float.
     *
     * WHY -1 and not a nullable column: `-1` is exactly `WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE`,
     * the value Android itself uses for "no override", so the stored setting travels to the window
     * unchanged — no translation table, nothing to get backwards.
     */
    const val FOLLOW_SYSTEM: Float = -1f

    /**
     * The darkest brightness the app will set itself.
     *
     * A screen at 0 is unreadable, and a slider that can be dragged there looks broken rather than dim.
     * Anyone who wants a darker screen than this is asking the *system* for it, which is what the
     * follow-system position is for.
     */
    const val MIN_OVERRIDE: Float = 0.1f

    /** True for the follow-system sentinel (and for NaN, which no valid brightness ever is). */
    fun isFollowSystem(brightness: Float): Boolean = brightness.isNaN() || brightness < 0f

    /**
     * Turns whatever is stored (or what a slider produced) into a value the reader can use: either the
     * sentinel, or a brightness inside [MIN_OVERRIDE]..1.
     */
    fun sanitize(brightness: Float?): Float = when {
        brightness == null || brightness.isNaN() -> FOLLOW_SYSTEM
        brightness < 0f -> FOLLOW_SYSTEM
        else -> brightness.coerceIn(MIN_OVERRIDE, 1f)
    }
}

/**
 * One numeric reading setting expressed as a range with a step (M4/T5).
 *
 * WHY the range and not just a bare `Float`: the sheet's sliders, the +/- boundaries, the value the
 * label prints and the value that is persisted all have to agree on the same set of legal values.
 * Keeping that set in the model is what makes "the slider cannot produce a font size of 15.7" a property
 * of the code instead of a hope.
 */
data class ReaderSettingRange(val min: Float, val max: Float, val step: Float) {

    /** Clamps into the range without snapping onto a step. */
    fun clamp(value: Float): Float = if (value.isNaN()) min else value.coerceIn(min, max)

    /**
     * Snaps [value] onto the nearest step after clamping.
     *
     * Snapping is what keeps a value stable across a DataStore round trip: a raw `1.5000001` stored by an
     * older build would otherwise print as "1.5" but never equal 1.5 in a comparison.
     */
    fun snap(value: Float): Float {
        val clamped = clamp(value)
        val index = Math.round((clamped - min) / step)
        return (min + step * index).coerceIn(min, max)
    }

    /** The slider position (0..1) that shows [value]. */
    fun fraction(value: Float): Float = (snap(value) - min) / (max - min)

    /** The setting value at slider position [fraction], snapped and clamped. */
    fun valueAt(fraction: Float): Float = snap(min + (max - min) * clampFraction(fraction))

    /** One step up, stopping at [max] (what a "+" button does). */
    fun increase(value: Float): Float = snap(snap(value) + step)

    /** One step down, stopping at [min]. */
    fun decrease(value: Float): Float = snap(snap(value) - step)

    /**
     * How many steps fit in the range.
     *
     * Exposed because Compose's `Slider(steps = …)` wants the number of *intermediate* positions, which
     * is this minus one: the sheet uses it so the thumb visibly lands on the values it actually stores.
     */
    val stepCount: Int get() = Math.round((max - min) / step)

    private fun clampFraction(fraction: Float): Float =
        if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
}

/**
 * Every reading setting the readers apply, as one immutable snapshot.
 *
 * WHY one value instead of seven independent flows: the rendition is re-styled as a whole — a theme
 * change and a font size change produce the *same* recomputation of Readium's CSS, so the host applies
 * one snapshot, once. Seven flows would mean seven partial updates fighting each other.
 *
 * WHY the reading mode lives here too: it is a reading preference the user chose, and M4/T2 left it in
 * memory with the note that persisting it belongs to T5. It is stored as the plain `scroll` flag Readium
 * itself uses (see [isScroll]) rather than as the UI enum name, because that is the value the navigator is
 * actually configured with — one less translation to get wrong.
 *
 * WHY the model is not EPUB-only even though most of it is: [isKeepScreenOn] (M6/T5, S5/R17) is a
 * preference of *the reader surface*, and both readers rasterize their pages the same way — a reader who
 * asked not to have the screen dimmed mid-page asked it of the app, not of one file format. Keeping the
 * flag in the one settings snapshot is also what keeps ONE DataStore key behind both entry points.
 */
data class ReaderSettings(
    /**
     * Body text size in sp, as the settings sheet prints it: [REFERENCE_FONT_SIZE_SP] (16 sp) means
     * "the size the book's designer chose" and every other value is a scale around it.
     *
     * WHY a readable size and not the multiplier the engine consumes: a person judges "16 sp" on
     * screen, while Readium only understands "1.0 = leave the book alone" (see EpubReadiumPreferences).
     * The stored number keeps the meaning the sheet gave it, so the conversion happens once, at the
     * Readium boundary — and values written by an older build are not reinterpreted (the first build
     * forwarded this number *as* the multiplier, which rendered books one letter at a time).
     */
    val fontSizeSp: Float = DEFAULT_FONT_SIZE,
    val fontFamily: ReaderFontFamily = ReaderFontFamily.PUBLISHER,
    /** Multiplier over the font size (1.5 = one and a half line): the same unit Readium's `lineHeight` takes. */
    val lineHeight: Float = DEFAULT_LINE_HEIGHT,
    /**
     * Minimum page gutter, in dp — a real distance on screen, not the factor Readium takes.
     *
     * Readium's `minMargins` multiplies its own 30 dp base gutter, so the mapping divides by that base
     * (see EpubReadiumPreferences). Stored in dp for the same reason the font size is stored in sp: it
     * is what the sheet prints and what the user chose, and it keeps the "dp" label honest.
     */
    val marginsDp: Float = DEFAULT_MARGINS,
    val theme: ReaderTheme = ReaderTheme.DAY,
    /** A brightness in 0.1..1, or [ReaderBrightness.FOLLOW_SYSTEM]. */
    val brightness: Float = ReaderBrightness.FOLLOW_SYSTEM,
    /** Paginated (false, the default) or scroll (true): Readium's `scroll` preference (S1). */
    val isScroll: Boolean = false,
    /**
     * Keep the screen awake while reading (M6/T5, S5/R17 "option keep screen on").
     *
     * WHY it defaults to false and why it is stored as the raw flag the window takes: an app that pins
     * the screen on without being asked spends the battery of someone who never chose it, and the value
     * the window effect needs is exactly this boolean — no translation table between the setting and
     * `WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON`.
     */
    val isKeepScreenOn: Boolean = false,
) {

    companion object {
        /**
         * The font size that means "unchanged": 100% in Readium's terms, and the size a book is
         * designed around (the platform body size).
         *
         * WHY this constant and not a bare 16 next to the slider: the sheet's sp labels, the slider's
         * ends and the engine multiplier are three views of one scale, and the reference point is what
         * they all hang from. [FONT_SIZE]'s 12..32 sp is 0.75x..2x of it — a range a reader can feel and
         * an engine can render.
         */
        const val REFERENCE_FONT_SIZE_SP: Float = 16f

        /** The default sits on the neutral point: a fresh install reads the book as its designer set it. */
        const val DEFAULT_FONT_SIZE: Float = REFERENCE_FONT_SIZE_SP
        const val DEFAULT_LINE_HEIGHT: Float = 1.5f
        const val DEFAULT_MARGINS: Float = 16f

        /** 12 is small print (0.75x the reference), 32 is large print (2x); both are readable on a phone. */
        val FONT_SIZE = ReaderSettingRange(min = 12f, max = 32f, step = 1f)

        /** Below 1.0 the lines of a proportional font collide; above 2.2 a page holds a single paragraph. */
        val LINE_HEIGHT = ReaderSettingRange(min = 1f, max = 2.2f, step = 0.1f)

        /**
         * 0 is an edge-to-edge page; 48 dp is a comfortable gutter even on a tablet.
         *
         * The top of the range is what keeps a paginated column possible: 48 dp per side is a quarter of
         * a 411 dp phone's width, leaving the rest for text. A *factor* of 16 (the old reading of this
         * setting) left nothing at all.
         */
        val MARGINS = ReaderSettingRange(min = 0f, max = 48f, step = 4f)

        /**
         * Builds settings from raw stored values, keeping every rule about what is legal here.
         *
         * WHY nullable raw values instead of an `androidx.datastore` `Preferences` object: this is the
         * boundary the JVM tests exercise, and "a key that was never written" and "a key holding rubbish"
         * must behave identically (fall back / clamp) whether the caller is DataStore or a test. Every
         * parameter is optional so a partially written store reads as "those defaults".
         */
        fun fromStored(
            fontSizeSp: Float? = null,
            fontFamily: String? = null,
            lineHeight: Float? = null,
            marginsDp: Float? = null,
            theme: String? = null,
            brightness: Float? = null,
            isScroll: Boolean? = null,
            isKeepScreenOn: Boolean? = null,
        ): ReaderSettings = ReaderSettings(
            fontSizeSp = FONT_SIZE.snap(fontSizeSp.orDefault(DEFAULT_FONT_SIZE)),
            fontFamily = fontFamily.toEnumOr(ReaderFontFamily.PUBLISHER),
            lineHeight = LINE_HEIGHT.snap(lineHeight.orDefault(DEFAULT_LINE_HEIGHT)),
            marginsDp = MARGINS.snap(marginsDp.orDefault(DEFAULT_MARGINS)),
            theme = theme.toEnumOr(ReaderTheme.DAY),
            brightness = ReaderBrightness.sanitize(brightness),
            isScroll = isScroll ?: false,
            isKeepScreenOn = isKeepScreenOn ?: false,
        )

        /**
         * A stored number the reader cannot use falls back to [default] *before* clamping.
         *
         * WHY this is separate from [ReaderSettingRange.clamp]: NaN and infinity have no "nearest legal
         * value", so clamping them would silently pick the minimum (or the maximum) and tell the user
         * they chose it. Falling back to the default reads as "nobody chose anything", which is the truth.
         */
        private fun Float?.orDefault(default: Float): Float =
            if (this == null || !this.isFinite()) default else this

        /**
         * Reads a persisted enum name, falling back to [default] for anything this build does not know.
         *
         * A downgrade (or a renamed case) must not crash the reader: an unknown theme is a cosmetic loss,
         * and `valueOf` throwing here would make the book unopenable.
         */
        private inline fun <reified T : Enum<T>> String?.toEnumOr(default: T): T =
            this?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: default
    }
}
