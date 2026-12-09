package dev.carlos.ereader.ui.reader.epub

import dev.carlos.ereader.data.local.AnnotationEntity

/**
 * One annotation as the EPUB reader draws it (M6/T10b, S10/R19 "Highlights + notes").
 *
 * [locator] is the stored Readium `Locator` JSON — the same blob the resume path and the bookmarks use —
 * so a row tap navigates and a decoration is drawn from exactly what the user selected. [label] and
 * [detail] are what the list shows: the note when there is one (a note *is* the thing to scan for),
 * otherwise the quote, with the quote demoted to the second line.
 */
internal data class EpubAnnotationEntry(
    val id: Long,
    val locator: String,
    /** The text the user selected, verbatim: it is quoted by the sheet and by the future export. */
    val selectedText: String,
    /** The user's own text, or null for a plain highlight. */
    val note: String?,
    val createdAtEpochDay: Long,
    /** The row's headline: the note when there is one, otherwise the selected text. */
    val label: String,
    /** The second line: the quote when the headline is a note, otherwise null. */
    val detail: String?,
)

/**
 * The annotation rules of the EPUB reader (M6/T10b, S10/R19).
 *
 * S10 defines two shapes from one row — a **highlight** (`note = null`) and a **note** (the same row
 * plus text) — and everything the app decides on top of that lives here, so it can be pinned by
 * [EpubAnnotationsTest] instead of by eye on a device:
 *  - what a list row is called, and what its second line shows,
 *  - in which order the list is shown (newest first; the DAO has no `ORDER BY` on purpose),
 *  - which stored rows the reader draws at all (a row whose locator cannot be decoded is dropped),
 *  - and what confirming the note editor stores (a trimmed note; an empty one means "no note").
 *
 * Storage is the `annotations` table (see `AnnotationEntity`); nothing here knows about Room, and the
 * decoded locator is injected where it is needed, because decoding it needs `org.json` (see
 * [EpubLocatorJson]) — which is a stubbed Android class in a JVM unit test.
 */
internal object EpubAnnotations {

    /**
     * How much of a label or a quote a row shows.
     *
     * The same bound the bookmarks list uses ([EpubBookmarks.MAX_LABEL_LENGTH]): both are one-line
     * "identify this place" rows in the same reader, so they must not wrap differently.
     */
    const val MAX_LABEL_LENGTH = EpubBookmarks.MAX_LABEL_LENGTH

    /**
     * The text a row shows in its headline, given [note] and [selectedText].
     *
     * The note wins when there is one: the reader scanning this list is looking for what they wrote, and
     * the quote without it would make every row look like the highlight it also is. A note that is blank
     * (the column is nullable free text, and only the repository normalises it) is not a note — it falls
     * back to the quote, exactly like the tint rule does.
     *
     * Both values are whitespace-collapsed first: the quote comes out of the HTML with newlines and
     * indentation, which would otherwise wrap one row into a column of single words.
     */
    fun label(note: String?, selectedText: String): String {
        val text = note?.takeIf { it.isNotBlank() } ?: selectedText
        return EpubSearch.clip(EpubSearch.collapseWhitespace(text), MAX_LABEL_LENGTH)
    }

    /**
     * The row's second line, or null when there is nothing to add.
     *
     * A plain highlight has no second line (repeating the quote under itself would double every row's
     * height for no information); a note shows the quote it belongs to, which is what tells two notes
     * on the same page apart.
     */
    fun detail(note: String?, selectedText: String): String? {
        if (note.isNullOrBlank()) return null
        return EpubSearch.clip(EpubSearch.collapseWhitespace(selectedText), MAX_LABEL_LENGTH)
    }

    /**
     * The annotations in the order the sheet shows them: newest first.
     *
     * WHY the order is decided here and not by an `ORDER BY` in the DAO: it is a display rule, and one
     * place means a JVM test pins it (the bookmarks rule, [EpubBookmarks.newestFirst]). The day is a
     * *day*, so two annotations made the same afternoon tie — the row id breaks the tie, which keeps the
     * order stable across recompositions instead of following whatever order SQLite returns.
     */
    fun newestFirst(entries: List<EpubAnnotationEntry>): List<EpubAnnotationEntry> =
        entries.sortedWith(
            compareByDescending<EpubAnnotationEntry> { it.createdAtEpochDay }.thenByDescending { it.id },
        )

    /**
     * The stored rows as the reader draws them: decoded, named and ordered.
     *
     * WHY a row whose locator cannot be decoded is dropped: the locator *is* the annotation's target, so
     * a corrupt blob can only produce a row that fails to navigate and a decoration that fails to draw.
     * This cannot happen through the app (the blob is written by [EpubLocatorJson] from a live locator);
     * it is the manual-edit/partial-write case, and hiding an unopenable row is better than offering a
     * tap that does nothing. Same decision as `toBookmarkEntries`.
     *
     * [isDecodable] is the only thing this file cannot do itself (it needs `org.json`), which is why it
     * is a parameter: the rule being tested is "drop what does not decode", not Readium's parser.
     */
    fun entries(
        rows: List<AnnotationEntity>,
        isDecodable: (String) -> Boolean,
    ): List<EpubAnnotationEntry> =
        newestFirst(
            rows.mapNotNull { row ->
                if (!isDecodable(row.locator)) return@mapNotNull null

                EpubAnnotationEntry(
                    id = row.id,
                    locator = row.locator,
                    selectedText = row.selectedText,
                    note = row.note?.takeIf { it.isNotBlank() },
                    createdAtEpochDay = row.createdAtEpochDay,
                    label = label(note = row.note, selectedText = row.selectedText),
                    detail = detail(note = row.note, selectedText = row.selectedText),
                )
            },
        )

    /**
     * What confirming the note editor stores: the text trimmed, or null when there is nothing left.
     *
     * Trimming is the *save* rule (the stored note is what the user confirmed, and a trailing newline is
     * not content), while the value the editor seeds from is used verbatim (see [editorSeed]): loading a
     * note must never rewrite it, and saving it must not store whitespace the user cannot see.
     *
     * Null is how a note becomes a plain highlight again (S10's nullable note, `updateAnnotationNote`).
     */
    fun normalizedNote(text: String?): String? = text?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * The text the note editor starts with.
     *
     * A new note starts empty (there is nothing to edit yet); an existing one starts with the stored
     * text, verbatim — a user who typed "  keep my spacing  " must find it that way when they reopen
     * the editor, and [normalizedNote] only trims what they confirm afterwards.
     */
    fun editorSeed(target: EpubNoteEditorTarget): String = when (target) {
        is EpubNoteEditorTarget.New -> ""
        is EpubNoteEditorTarget.Existing -> target.note.orEmpty()
    }

    /**
     * Whether the editor may save [draft] for [target].
     *
     * A **new** note with nothing in it would create the highlight the user did not ask for (they picked
     * "Note", and S10's shape says a note is a highlight *plus text*), so the confirm action stays
     * disabled. An **edited** note may always be saved, including empty: clearing the text is exactly how
     * a note goes back to being a plain highlight.
     */
    fun canSaveNote(target: EpubNoteEditorTarget, draft: String): Boolean = when (target) {
        is EpubNoteEditorTarget.New -> draft.isNotBlank()
        is EpubNoteEditorTarget.Existing -> true
    }
}
