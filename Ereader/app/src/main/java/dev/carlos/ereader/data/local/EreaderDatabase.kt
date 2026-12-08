package dev.carlos.ereader.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 6 schema: the library (`books`, carrying both reading positions — the PDF resume page from
 * M3 and the EPUB resume `Locator` blob from M4/T3, both S2 — the per-book anti-spoiler mask height from
 * M5/T3, S3, and the reading-status override from M6/T9, S9) and the EPUB bookmarks (`bookmarks`,
 * M4/T6, S6).
 *
 * WHY bookmarks are a second table and not columns on `books`: one book has many bookmarks, and the
 * `books` row is the one [BookDao.replaceAll] rewrites on every rescan. A list of bookmarks in a
 * column would be a JSON array with no way to delete one row, and it would ride along on the row the
 * scanner owns. As a sibling table keyed by the same stable book id, bookmarks survive a rescan by
 * construction.
 *
 * Schema exports land in app/schemas/ (kept in git) so future migrations can be reviewed
 * against the exact previous shape:
 * `schemas/dev.carlos.ereader.data.local.EreaderDatabase/1.json` … `6.json`.
 */
@Database(entities = [BookEntity::class, BookmarkEntity::class], version = 6, exportSchema = true)
abstract class EreaderDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao

    abstract fun bookmarkDao(): BookmarkDao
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

/**
 * v3 -> v4 (M4/T6, S6/R16): add the `bookmarks` table.
 *
 * Why a single `CREATE TABLE` and nothing else: bookmarks are a *new* table, so no existing row is
 * read, copied or rewritten — the migration cannot lose anything, because it does not touch anything
 * that already exists. That property is the whole reason bookmarks are a sibling table instead of a
 * column on `books` (which would have needed a rebuild to hold a list).
 *
 * Why the columns are in this exact order and with this exact shape: Room validates the table against
 * the entity right after the migration runs, so any disagreement here is a crash on the user's next
 * app start instead of a compile error. The statement is therefore not written from memory — the
 * `createSql` Room exported for v4 is what the tripwire in MigrationContractTest compares against.
 *
 * Why `IF NOT EXISTS`: it is the form Room itself writes in its exported schema (and in generated
 * migrations), so the migration and the export are byte-comparable. It does not weaken the check —
 * Room's post-migration validation still compares every column of the table it finds.
 */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `bookmarks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`bookId` TEXT NOT NULL, `locator` TEXT NOT NULL, `label` TEXT NOT NULL, " +
                "`createdAtEpochDay` INTEGER NOT NULL)",
        )
    }
}

/**
 * v4 -> v5 (M5/T3, S3): add the per-book anti-spoiler mask height.
 *
 * Why additive and nullable, the same reasoning as `locator` (v2 -> v3): a library already exists on
 * users' devices, `ADD COLUMN` copies no rows, so there is no window where a crash could leave the
 * table half-rewritten. NULL is the honest value for "this book's mask was never adjusted" — the
 * reader falls back to the product default. A `DEFAULT 0.25` would fabricate a choice the user never
 * made and make "never adjusted" unreadable forever.
 *
 * Why REAL and a viewport fraction instead of pixels: pixels depend on the screen, and the height the
 * user chose is a proportion of the page they were reading — it must survive a device change.
 */
val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE books ADD COLUMN spoilerHeightFraction REAL")
    }
}

/**
 * v5 -> v6 (M6/T9, S9/R9): add the per-book reading-status override.
 *
 * Why additive and nullable, the identical reasoning as `locator` (v2 -> v3) and
 * `spoilerHeightFraction` (v4 -> v5): a real library already exists on users' devices, and `ADD COLUMN`
 * copies no rows — SQLite appends a NULL to every existing record instead of rewriting the table — so
 * there is no window where a crash could leave the library half-migrated, and no existing value
 * (progress, resume page, EPUB locator, mask height) is read or rewritten on the way.
 *
 * Why NULL and not a `DEFAULT 'TO_READ'`: S9 decided a HYBRID status where "auto" (derive from the
 * progress) is the default and a manual choice is the exception. A default would fabricate a choice for
 * every existing book and make "auto" impossible to store afterwards; NULL says exactly "nobody chose,
 * derive it" (see `ReadingStatusRules`).
 *
 * The migration test asserts this statement list exactly (MigrationContractTest) — a second statement
 * here is how a migration starts destroying data.
 */
val MIGRATION_5_6: Migration = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE books ADD COLUMN readingStatus TEXT")
    }
}
