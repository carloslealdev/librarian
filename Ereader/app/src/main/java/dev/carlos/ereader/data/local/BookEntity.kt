package dev.carlos.ereader.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One row per book in the local database (PRD R25).
 *
 * Progress, bookmarks and highlights land with the readers (M3/M4); the columns below cover
 * the M2 library needs (PRD R3) plus the M3 reading position (S2).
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
    /** False for DRM-protected files: shown as unsupported (OQ5). */
    val supported: Boolean = true,
    val addedAtEpochDay: Long,
)
