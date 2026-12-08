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
 * - reading state (`progressPercent`, `lastOpenedEpochDay`, `lastPage`, `locator`,
 *   `spoilerHeightFraction`, `readingStatus`) and
 *   `addedAtEpochDay` come from the existing row, because they describe the user's history, which no
 *   scan can know;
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
        // The EPUB position is reading state in the most literal sense (M4/T3, S2): it *is* the
        // place in the book. A rescan that dropped it would silently undo "reopen = resume exactly"
        // for every EPUB in the library, and the user would only notice days later.
        locator = existing.locator,
        // The anti-spoiler height is user state too (M5/T3, S3): the mask height the user set by
        // dragging, which no scan can know. Dropping it would reset every mask on every rescan.
        spoilerHeightFraction = existing.spoilerHeightFraction,
        // The reading-status override is the user's own judgement about their reading (M6/T9, S9): the
        // file cannot carry it, so a rescan that dropped it would silently unmark every hand-marked
        // book. It merges exactly like the resume position — user state always outlives a metadata
        // refresh (this is the M2 bug the merge exists for).
        readingStatus = existing.readingStatus,
        addedAtEpochDay = existing.addedAtEpochDay,
    )
}
