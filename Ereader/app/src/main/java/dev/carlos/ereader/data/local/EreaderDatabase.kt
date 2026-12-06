package dev.carlos.ereader.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 3 schema: books only, carrying both reading positions — the PDF resume page (M3) and the
 * EPUB resume `Locator` blob (M4/T3), both S2.
 *
 * Schema exports land in app/schemas/ (kept in git) so future migrations can be reviewed
 * against the exact previous shape:
 * `schemas/dev.carlos.ereader.data.local.EreaderDatabase/1.json`, `2.json` and `3.json`.
 */
@Database(entities = [BookEntity::class], version = 3, exportSchema = true)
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

/**
 * v2 -> v3 (M4/T3, S2): add the EPUB resume position.
 *
 * Why additive again, and why nullable without DEFAULT: a library already exists on users'
 * devices, and `ADD COLUMN` copies no rows, so there is no window where a crash could leave the
 * table half-rewritten. NULL is the honest value for "this book was never opened in the EPUB
 * reader" — a `DEFAULT ''` would fabricate an empty blob that every read path then has to treat as
 * absent anyway, and `DEFAULT '{}'` would claim a position that does not exist.
 *
 * The migration test asserts this statement list exactly (MigrationContractTest): a second
 * statement here is how a migration starts destroying data.
 */
val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE books ADD COLUMN locator TEXT")
    }
}
