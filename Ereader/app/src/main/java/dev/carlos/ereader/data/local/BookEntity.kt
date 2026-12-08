package dev.carlos.ereader.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One row per book in the local database (PRD R25).
 *
 * Progress, bookmarks and highlights land with the readers (M3/M4); the columns below cover
 * the M2 library needs (PRD R3), the M3 PDF reading position and the M4 EPUB reading position
 * (S2).
 */
@Entity(tableName = "books")
data class BookEntity(
    /** Stable identity: hash of the file's SAF URI, survives rescans. */
    @PrimaryKey val id: String,
    /** Persisted SAF content URI of the file inside the granted folder. */
    val uri: String,
    val title: String,
    val author: String,
    val language: String,
    /** "EPUB" or "PDF" — kept as text so the DB survives enum refactors. */
    val format: String,
    val fileSizeBytes: Long,
    /** Absolute path of the cached cover thumbnail on disk (PRD R26). */
    val coverPath: String?,
    val progressPercent: Int = 0,
    val lastOpenedEpochDay: Long? = null,
    /**
     * Zero-based page the reader resumes at (S2, PRD R13).
     *
     * Page granularity, not pixel precision: a PDF is paged, so "exactly where you left it"
     * means "that page" (M3 decision L3a). EPUB resumes by a different measure, so its owners
     * (M4) read this as a page index only if it is meaningful to them.
     */
    val lastPage: Int = 0,
    /**
     * The EPUB resume position as Readium `Locator` JSON (M4/T3, S2, PRD R13).
     *
     * Why a serialized Locator and not a page number: reflowable text has no pages. The same
     * position is a different page at a different font size or screen width, so the only value that
     * survives a reflow is the text-relative one Readium itself produces. Null means "never opened
     * in the EPUB reader", which is a genuinely different state from "at the beginning" of a PDF
     * (that is `lastPage = 0`), and it is why the column is nullable.
     *
     * Stored as TEXT rather than a typed JSON column: Room would only echo the string back, and the
     * blob belongs to Readium — its shape is a library detail we do not want to mirror in SQL.
     */
    val locator: String? = null,
    /**
     * Height of the anti-spoiler mask for this book, as a fraction of the viewport 0..1 (M5/T3,
     * S3, PRD R23 "height persisted per book").
     *
     * Nullable on purpose (same reasoning as `locator`): null means "never adjusted" and the reader
     * falls back to the product default, which is a different state from "explicitly set to a very
     * small mask". Per book because the right height depends on the book's layout — a dense
     * textbook hides more lines than a poetry collection.
     */
    val spoilerHeightFraction: Float? = null,
    /** False for DRM-protected files: shown as unsupported (OQ5). */
    val supported: Boolean = true,
    val addedAtEpochDay: Long,
    /**
     * The user's manual reading-status override, or null for "auto" (M6/T9, S9/R9).
     *
     * Stored as the [dev.carlos.ereader.data.ReadingStatus] name in plain TEXT, not as a typed column
     * and not as an ordinal: the DB has to survive an enum refactor, and a name this build no longer
     * knows reads as "no override" instead of crashing (see `ReadingStatusRules.overrideFromStored`).
     *
     * WHY nullable without a default: NULL is "derive the status from the reading history", which is a
     * real state and the default one — a `DEFAULT 'TO_READ'` would record a choice the user never made
     * and make "auto" unrepresentable. Same reasoning as [locator] and [spoilerHeightFraction].
     *
     * WHY it is the last field: `MIGRATION_5_6` appends the column with `ALTER TABLE`, and SQLite puts
     * an added column at the end of the row. Declaring it last keeps the exported schema's column order
     * equal to the on-device table's, which is what `MigrationContractTest` compares.
     */
    val readingStatus: String? = null,
)
