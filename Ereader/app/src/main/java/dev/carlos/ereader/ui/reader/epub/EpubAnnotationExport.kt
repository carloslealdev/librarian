package dev.carlos.ereader.ui.reader.epub

/**
 * The shareable text of one book's highlights and notes (M6/T10c, S10/R19 "share-intent text export").
 *
 * Format, pinned by [EpubAnnotationExportTest]:
 *
 * ```
 * The Book
 *
 * > the quote, one blockquote line per source line
 * Note: the note
 *
 * > the next quote
 * ```
 *
 * The blocks keep the order the caller passes (the sheet hands them newest-first). The note label is
 * injected because pure rules cannot reach Android resources (the same bargain as [EpubAnnotations.label]);
 * quotes go in a blockquote so a multi-line selection stays one quote and no character of the book's text
 * is ever reinterpreted as formatting around them.
 */
internal object EpubAnnotationExport {

    /**
     * @param bookTitle the header line; omitted when blank.
     * @param entries the annotations in the order to export; entries with neither quote nor note are skipped.
     * @param noteLabel the label placed before a note's text (e.g. "Note:" from strings.xml).
     */
    fun shareText(
        bookTitle: String,
        entries: List<EpubAnnotationEntry>,
        noteLabel: String,
    ): String {
        val header = bookTitle.trim()
        val blocks = entries.mapNotNull { entry -> blockOf(entry, noteLabel) }
        return (listOfNotNull(header.takeIf { it.isNotEmpty() }) + blocks)
            .joinToString(separator = "\n\n")
    }

    private fun blockOf(entry: EpubAnnotationEntry, noteLabel: String): String? {
        val quote = entry.selectedText.trim()
        val note = entry.note?.trim().orEmpty()
        if (quote.isEmpty() && note.isEmpty()) return null
        return buildString {
            if (quote.isNotEmpty()) {
                append(quote.lineSequence().joinToString("\n") { line -> "> $line" })
            }
            if (note.isNotEmpty()) {
                if (isNotEmpty()) append('\n')
                append(noteLabel.trim()).append(' ').append(note)
            }
        }
    }
}
