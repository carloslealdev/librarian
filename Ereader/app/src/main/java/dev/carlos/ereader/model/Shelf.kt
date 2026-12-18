package dev.carlos.ereader.model

/**
 * One user-created bookshelf (M9/T1, S1/S2/S3).
 *
 * WHY [palette] is a preset enum and not a colour: S2 decided the user picks from a fixed, code-defined
 * palette list (no picker). The enum's [ShelfPalette.key] is the persisted string, so the colours can
 * change with the theme (light/dark, M8) without touching a stored row; the colour mapping lives with the
 * UI that draws it (M9/T4).
 */
data class Shelf(
    /** Stable primary key from `shelves.id`; survives renames. */
    val id: Long,
    /** The user-given name, already trimmed and validated non-blank (S2). */
    val name: String,
    /** The resolved preset palette; an unknown stored key falls back to [ShelfPalette.DEFAULT]. */
    val palette: ShelfPalette,
    /** Epoch day the shelf was created; the list order is creation order then id. */
    val createdAtEpochDay: Long,
)

/**
 * The fixed, code-defined shelf palettes (M9/T1, S2), aligned with the user's reference (M9/T4) and
 * grown to 15+ (M9/T7, S2 addendum).
 *
 * The first five presets are the user's Stitch reference's five (`design/bookshelves/code.html`:
 * Terracota, Bosque, Miel, Ciruela, Cedro) in the order the user approved; the rest are the T7 growth,
 * appended so no existing preset moved. [key] is the first five's `data-palette` value (and a fresh
 * descriptive token for the added ones) and the stable stored value (`shelves.paletteKey` and the backup
 * JSON, M9/T2) — never a colour — so the palette follows the light/dark app theme (M8) without touching
 * a stored row. The English labels live in `res/values/strings.xml` (`shelf_palette_*`) and the
 * light/dark colours in `ui/shelves/ShelfPaletteColors.kt`, because both are presentation the model does
 * not own.
 *
 * WHY the added keys are fresh (`ocean`, `indigo`, ...) and none is `oak`/`walnut`/`slate`/`rose`: those
 * four retired T1 keys stay unknown so `ShelfPaletteRules.fromStored` keeps falling back to the default
 * for any row still carrying one (S2 addendum, pinned by [dev.carlos.ereader.data.ShelfRulesTest]).
 *
 * Pinned by [dev.carlos.ereader.data.ShelfRulesTest] so renaming an entry cannot silently change
 * every stored shelf's colour.
 */
enum class ShelfPalette(val key: String) {
    // The user's reference's five (M9/T4): keys, labels and colours unchanged by T7.
    TERRACOTTA("terracotta"),
    SAGE("sage"),
    AMBER("amber"),
    PLUM("plum"),
    CEDAR("cedar"),

    // M9/T7 (S2 addendum): ten more presets to reach the 15 the user asked for, appended in order.
    OCEAN("ocean"),
    INDIGO("indigo"),
    MOSS("moss"),
    ROSEWOOD("rosewood"),
    SAND("sand"),
    EMBER("ember"),
    TEAL("teal"),
    LAVENDER("lavender"),
    GRAPHITE("graphite"),
    OCHRE("ochre"),
    ;

    companion object {
        /**
         * The palette an unknown or missing stored key resolves to (S2): an older/newer build's key or
         * a value edited by hand must render as a real shelf instead of crashing the screen.
         */
        val DEFAULT: ShelfPalette = TERRACOTTA
    }
}

/**
 * Pure parsing/normalising rules for [ShelfPalette] keys (M9/T1, S2).
 *
 * WHY `firstOrNull` on the key instead of `valueOf`: the persisted value is the stable lowercase key,
 * not the enum name, and `valueOf` would throw on a key from another build or a hand-edited row. A
 * fallback keeps the shelf visible and usable.
 */
object ShelfPaletteRules {
    /** Resolves a stored palette key to a palette, falling back to [ShelfPalette.DEFAULT]. */
    fun fromStored(stored: String?): ShelfPalette =
        stored?.let { key -> ShelfPalette.entries.firstOrNull { it.key == key } } ?: ShelfPalette.DEFAULT

    /**
     * Canonical key to persist for an input palette key.
     *
     * Unknown/missing input is normalised to [ShelfPalette.DEFAULT]'s key so new rows never store a
     * key no build understands, and `createShelf(paletteKey = "neon")` behaves like the default.
     */
    fun storedKeyFromInput(input: String?): String = fromStored(input).key
}

/** How one shelf–book link draws its book (M9/T1, S6): as a narrow spine or a front cover. */
enum class ShelfDisplayMode {
    SPINE,
    COVER,
}

/**
 * Pure rules for the per-link display mode (M9/T1, S6).
 *
 * S6 decided the column is the user's choice per book per shelf, and that a newly added book starts
 * with a stable mixed look derived from its id so an untouched shelf already shows some spines and
 * some covers. This is the one place that derivation lives; a stored value that is unknown/missing
 * falls back to the same derivation instead of crashing.
 */
object ShelfDisplayModeRules {
    /**
     * The default display mode for a new link, from the stable book id.
     *
     * WHY `hashCode` + `floorMod`: `String.hashCode` is specified by the JVM (stable across devices and
     * builds) and the pinned values in [dev.carlos.ereader.data.ShelfRulesTest] keep the mixed look
     * from changing after a refactor. `floorMod` avoids the negative-remainder trap (`-1 % 2 == -1`).
     */
    fun defaultFor(bookId: String): ShelfDisplayMode =
        if (Math.floorMod(bookId.hashCode(), 2) == 0) ShelfDisplayMode.COVER else ShelfDisplayMode.SPINE

    /**
     * Reads a stored display mode for [bookId], or derives the stable default when the stored value is
     * missing or unknown (an enum name from another build, or a hand-edited row) — never throws.
     */
    fun fromStored(stored: String?, bookId: String): ShelfDisplayMode =
        stored?.let { name -> ShelfDisplayMode.entries.firstOrNull { it.name == name } }
            ?: defaultFor(bookId)
}

/**
 * Pure validation/normalisation for a shelf name (M9/T1, S2).
 *
 * WHY it lives here and not only in the create dialog: the dialog (M9/T4) owns the error copy, but the
 * repository and a backup restore (M9/T2) must also refuse to write a blank shelf, so both call this
 * same rule. Duplicate names are allowed (S2: no unique constraint).
 */
object ShelfNameRules {
    /** The trimmed name when non-blank, or null when the input is whitespace-only/empty (rejected). */
    fun validated(name: String): String? = name.trim().takeIf { it.isNotEmpty() }
}

/**
 * One book on one shelf (M9/T1, S3/S6) as the shelf view consumes it.
 *
 * Carries the full [book] the Library UI model already has (same visibility: only rows that exist in
 * `books` are joined in), plus the link's resolved [displayMode].
 */
data class ShelfBook(
    val book: Book,
    val displayMode: ShelfDisplayMode,
)
