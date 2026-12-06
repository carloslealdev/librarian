package dev.carlos.ereader.model

/**
 * Reader format of a library file. PDF has no text layer in v1 (PRD decision D3):
 * search/selection are EPUB-only features.
 */
enum class BookFormat { EPUB, PDF }

/**
 * A book in the local library.
 *
 * In M1 this model is fed by mock data only. In M2 the metadata comes from parsing
 * the real files picked up from the user-granted folder (PRD R1/R3).
 */
data class Book(
    val id: String,
    /**
     * Persisted SAF content URI of the file on device. The readers open it through the
     * ContentResolver (M3: PDF, M4: EPUB); empty for the M1 mock data.
     */
    val uri: String = "",
    val title: String,
    val author: String,
    val language: String,
    val format: BookFormat,
    val fileSizeLabel: String,
    /** 0..100. Reading progress persisted per book (PRD R4/R13); mock in M1. */
    val progressPercent: Int = 0,
    /**
     * Zero-based page the reader resumes at (M3/T4, PRD R13 "reopen = resume exactly").
     *
     * Mirrors the `books.lastPage` column. The reader clamps it to the document's page count before
     * using it, because a stored page can point past the end of a replaced (shorter) file.
     *
     * PDF only: reflowable EPUB text has no pages, so it resumes from [locator] instead (M4/T3).
     */
    val lastPage: Int = 0,
    /**
     * The EPUB resume position as Readium `Locator` JSON (M4/T3, S2/R13), or null when the book was
     * never opened in the EPUB reader — in which case the reader starts at the beginning.
     *
     * A blob rather than a page because a reflowable position is text-relative: the same place is a
     * different page at another font size or screen width. The reader is the only thing that can
     * read it (it needs Readium's types), so the model carries it verbatim.
     */
    val locator: String? = null,
    /**
     * Height of the anti-spoiler mask for this book as a fraction of the viewport, 0..1 (M5/T3,
     * S3/R23), or null when the user never adjusted it — the reader then uses the default mask.
     */
    val spoilerHeightFraction: Float? = null,
    /** Epoch day of the last reading session, used to pick "Continue reading". */
    val lastOpenedEpochDay: Long? = null,
    /** False when the file was detected as broken/unsupported (PRD R6). */
    val supported: Boolean = true,
    /** Absolute path of the cover thumbnail cached on disk (PRD R26); null until M2 caches it. */
    val coverPath: String? = null,
)
