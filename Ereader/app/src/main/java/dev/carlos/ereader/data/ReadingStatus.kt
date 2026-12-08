package dev.carlos.ereader.data

/**
 * Reading status of one book (M6/T9, S9/R9 "Reading status: to-read / reading / finished").
 *
 * WHY the stored form is the enum [name] in a nullable TEXT column instead of an Int ordinal: an
 * ordinal turns every future reordering of this enum into silent data corruption, while a name that a
 * build no longer recognises is simply ignored (see [ReadingStatusRules.overrideFromStored]). The
 * `format` column on the same row is text for the same reason.
 */
enum class ReadingStatus {
    TO_READ,
    READING,
    FINISHED,
}

/**
 * The hybrid status rule decided in S9: a stored override wins when present, otherwise the status is
 * derived from the reading history.
 *
 * WHY the whole rule lives here and not on the card: three places need one answer — the library card's
 * label, the long-press menu's current choice, and the R7 status filter (S7/T7). A rule duplicated in
 * three places is three answers, and "the filter disagrees with the label" is exactly the kind of bug
 * that looks like a data problem for weeks.
 *
 * Everything here is pure Kotlin with no Room, no Compose and no Android types, because these are the
 * branches a device can only confirm visually: [ReadingStatusTest] covers them on the JVM.
 */
object ReadingStatusRules {

    /**
     * Progress at or above which a book counts as finished (S9: "≥95% = finished").
     *
     * WHY 95 and not 100: a reader who has been through the whole book rarely lands exactly on the last
     * position — an appendix, a colophon or a rounding in the derived percentage keeps a finished book
     * at 97% forever. 95 is the threshold the user picked exactly for that reason, so it is one constant
     * here and not a literal at the comparison.
     */
    const val FINISHED_AT_PROGRESS_PERCENT: Int = 95

    /**
     * Reads a stored override, or null when there is none.
     *
     * Mirrors [ReaderSettings.fromStored]'s `toEnumOr`: a key that was never written, a value written by
     * a newer build, a renamed case or a value edited by hand all read as "no override" instead of
     * throwing. A book whose status column holds rubbish must still open and still show a status — the
     * derived one — because `valueOf` throwing here would make the library unusable after a downgrade.
     */
    fun overrideFromStored(stored: String?): ReadingStatus? =
        stored?.let { name -> ReadingStatus.entries.firstOrNull { it.name == name } }

    /**
     * The status of a book nobody has marked by hand (S9: "never opened = to-read, ≥95% = finished,
     * otherwise reading").
     *
     * WHY "never opened" is a null last-opened day and not a zero progress: a PDF opened at page 1 has
     * 0% progress and an EPUB opened at its start has an empty progression, so progress alone cannot
     * tell "untouched" from "just started" — and reporting a book the user just began as "to read"
     * would be wrong. The last-opened day is written by both readers on a reading session, which is
     * precisely the fact this rule is about.
     *
     * The order of the branches follows from that: a book with no session has no progress either, so it
     * is checked first and can never be reported as finished.
     */
    fun derived(progressPercent: Int, lastOpenedEpochDay: Long?): ReadingStatus = when {
        lastOpenedEpochDay == null -> ReadingStatus.TO_READ
        progressPercent >= FINISHED_AT_PROGRESS_PERCENT -> ReadingStatus.FINISHED
        else -> ReadingStatus.READING
    }

    /**
     * The status the UI shows and the filter matches: the manual override if there is one, else the
     * derived status.
     *
     * [override] is already parsed, which is what the library card has (the repository publishes parsed
     * overrides, not raw column values).
     */
    fun effective(
        override: ReadingStatus?,
        progressPercent: Int,
        lastOpenedEpochDay: Long?,
    ): ReadingStatus = override ?: derived(progressPercent, lastOpenedEpochDay)

    /**
     * [effective] for a stored row: the shape the R7 status filter (S7/T7) reads, so the filter cannot
     * disagree with the label by parsing the column itself.
     */
    fun effectiveFromStored(
        storedOverride: String?,
        progressPercent: Int,
        lastOpenedEpochDay: Long?,
    ): ReadingStatus = effective(overrideFromStored(storedOverride), progressPercent, lastOpenedEpochDay)
}
