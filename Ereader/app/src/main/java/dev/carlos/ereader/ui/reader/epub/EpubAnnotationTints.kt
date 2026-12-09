package dev.carlos.ereader.ui.reader.epub

/**
 * The decoration palette of the EPUB reader (M6/T10b, S10/R19).
 *
 * S10 stores one shape with two looks: a highlight (`note = null`) and a highlight *with a note*. The
 * tint is the only signal that a highlight carries text — otherwise the reader has to tap every
 * highlight to find the one they wrote something on — so "which of the two looks is this row" is a rule
 * with its own file and its own test, not a colour literal inside the composable that draws it.
 *
 * WHY plain ARGB ints and not `Color`/`R.color`: Readium's `Decoration.Style.Highlight` takes an `Int`
 * tint, and keeping the values here means the decision is JVM-testable ([EpubAnnotationTintsTest])
 * without an Android resource pipeline or a rendered screen. The values are deliberately *translucent*:
 * an opaque decoration would hide the sentence it marks, in all three page themes (day, sepia, night).
 *
 * Both tints are chosen to stay distinguishable over a white and a dark page: amber for a highlight
 * (the near-universal "marked text" colour) and a light blue for a note, so the two differ in hue and not
 * only in alpha — two shades of one colour would be indistinguishable over the sepia theme.
 */
internal object EpubAnnotationTints {

    /** Amber at ~40% alpha: the classic highlight. */
    const val HIGHLIGHT: Int = 0x66FFC107

    /** Light blue at ~40% alpha: a highlight the user also wrote a note on. */
    const val NOTE: Int = 0x664FC3F7

    /**
     * The tint a stored row is drawn with.
     *
     * A blank note is treated as no note: the repository normalises "" to NULL, but the column is free
     * text, and a row written by anything else must not paint a note tint with no note behind it (the
     * same rule the list label applies, see [EpubAnnotations.label]).
     */
    fun of(note: String?): Int = if (note.isNullOrBlank()) HIGHLIGHT else NOTE
}
