package dev.carlos.ereader.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One row per book in the local database (PRD R25).
 *
 * Progress, bookmarks and highlights are added in M3/M4 when the readers land;
 * the columns below cover the M2 library needs (PRD R3).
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
    /** False for DRM-protected files: shown as unsupported (OQ5). */
    val supported: Boolean = true,
    val addedAtEpochDay: Long,
)
