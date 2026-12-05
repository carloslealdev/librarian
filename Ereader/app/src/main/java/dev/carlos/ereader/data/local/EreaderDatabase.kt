package dev.carlos.ereader.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 2 schema: books only, now carrying the persisted reading position (S2).
 *
 * Schema exports land in app/schemas/ (kept in git) so future migrations can be reviewed
 * against the exact previous shape:
 * `schemas/dev.carlos.ereader.data.local.EreaderDatabase/1.json` and `2.json`.
 */
@Database(entities = [BookEntity::class], version = 2, exportSchema = true)
abstract class EreaderDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
}

/**
 * v1 -> v2 (M3, S2): add the page the reader resumes at.
 *
 * Why additive (`ADD COLUMN ... NOT NULL DEFAULT 0`) instead of a table rebuild: a real library
 * already exists on users' devices (4 books on ours), and additive migration copies no rows, so
 * there is no window where a crash could half-rewrite the table. `DEFAULT 0` gives every pre-M3
 * book a valid start position ("first page"), which is exactly what a book that was never opened
 * in the PDF reader should resume at.
 *
 * Why [SupportSQLiteDatabase] and not the newer `SQLiteConnection` overload: without a custom
 * `SQLiteDriver` — which this app does not set — Room hands the migration a `SupportSQLiteConnection`
 * and forwards to this overload (verified in room-runtime 2.8.5), so one override covers every
 * open path. `execSQL` also keeps the migration readable as the plain SQL a reviewer can run by hand.
 */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE books ADD COLUMN lastPage INTEGER NOT NULL DEFAULT 0")
    }
}
