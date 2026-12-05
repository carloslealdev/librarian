package dev.carlos.ereader.data.local

/**
 * Combines a freshly scanned row with the stored row it replaces (S4).
 *
 * Why this exists: the scanner builds every row from scratch, so a rescan carries metadata
 * but no history. Writing scanned rows directly would erase the user's progress, their last
 * opened day and their resume page on every scan — the exact bug M2 left open (S4 source note).
 *
 * The split of ownership is the whole contract:
 * - file facts (title, author, language, URI, size, cover path, format) come from the scan,
 *   because the file on disk is the source of truth and the user may have renamed or replaced it;
 * - reading state (`progressPercent`, `lastOpenedEpochDay`, `lastPage`) and `addedAtEpochDay`
 *   come from the existing row, because they describe the user's history, which no scan can know;
 * - `supported` comes from the scan, because it reports the current file's readability (OQ5).
 *
 * Pure on purpose: no Room, no Android, no I/O. The DAO can therefore merge inside its
 * transaction and this rule stays testable on the JVM (ReadingStateMergeTest).
 */
internal fun mergeReadingState(scanned: BookEntity, existing: BookEntity?): BookEntity {
    // A file seen for the first time has no history: the scan already carries a fresh
    // addedAtEpochDay (one timestamp per scan), and every reading-state column is its default.
    if (existing == null) return scanned

    return scanned.copy(
        progressPercent = existing.progressPercent,
        lastOpenedEpochDay = existing.lastOpenedEpochDay,
        lastPage = existing.lastPage,
        addedAtEpochDay = existing.addedAtEpochDay,
    )
}
