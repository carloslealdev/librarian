package dev.carlos.ereader.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 8 schema: the library (`books`, carrying both reading positions — the PDF resume page from
 * M3 and the EPUB resume `Locator` blob from M4/T3, both S2 — the per-book anti-spoiler mask height from
 * M5/T3, S3, and the reading-status override from M6/T9, S9), the EPUB bookmarks (`bookmarks`, M4/T6,
 * S6), the EPUB annotations (`annotations`, M6/T10, S10/R19 — highlights with an optional note) and the
 * user-created bookshelves (`shelves` + `shelf_books`, M9/T1, S2/S3/S6): a named shelf with a preset
 * palette key and the many-to-many links to books that carry each link's spine/cover display mode.
 *
 * WHY bookmarks and annotations are sibling tables and not columns on `books`: one book has many of each,
 * and the `books` row is the one [BookDao.replaceAll] rewrites on every rescan. A list in a column would
 * be a JSON array with no way to delete one row, and it would ride along on the row the scanner owns. As
 * sibling tables keyed by the same stable book id, they survive a rescan by construction.
 *
 * WHY annotations are a table of their own instead of a `note` column on `bookmarks`: a bookmark marks a
 * place with nothing to say about it, while an annotation owns a selected text range and editable note
 * text (S10). Folding them together would give every bookmark a locator range it does not have and would
 * put two different list rules ("places I saved" vs "things I marked") in one table.
 *
 * WHY shelves are two new tables (M9/T1): a shelf is a named list the user owns (S2) and a book can be on
 * many shelves (S3 N:M), so `shelves` holds the name/palette and `shelf_books` holds the link plus its
 * per-link display mode (S6). Both are additive tables; no existing table is rebuilt or rewritten.
 *
 * Schema exports land in app/schemas/ (kept in git) so future migrations can be reviewed
 * against the exact previous shape:
 * `schemas/dev.carlos.ereader.data.local.EreaderDatabase/1.json` … `8.json`.
 */
@Database(
    entities = [
        BookEntity::class,
        BookmarkEntity::class,
        AnnotationEntity::class,
        ShelfEntity::class,
        ShelfBookEntity::class,
    ],
    version = 8,
    exportSchema = true,
)
abstract class EreaderDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao

    abstract fun bookmarkDao(): BookmarkDao

    abstract fun annotationDao(): AnnotationDao

    /** User-created shelves and their book links (M9/T1, S2/S3/S6). */
    abstract fun shelfDao(): ShelfDao

    /**
     * Backup and restore of the reading data (M6/T11, S11/R29).
     *
     * A DAO of its own because it is the one place that rewrites `books`, `bookmarks` and `annotations`
     * together in a single replace-all transaction; no table, column or version changes with it (S11 reads and
     * writes the existing v7 tables only).
     */
    abstract fun backupRestoreDao(): BackupRestoreDao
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

/**
 * v6 -> v7 (M6/T10, S10/R19): add the `annotations` table (highlights + notes).
 *
 * Why a single `CREATE TABLE` and nothing else, the same reasoning as `bookmarks` (v3 -> v4):
 * annotations are a *new* table, so no existing row is read, copied or rewritten — the migration cannot
 * lose anything, because it does not touch anything that already exists. That property is the whole
 * reason annotations are a sibling table instead of a column on `books` (which would have needed a
 * rebuild to hold a list).
 *
 * Why the columns are in this exact order and with this exact shape: Room validates the table against
 * the entity right after the migration runs, so any disagreement here is a crash on the user's next app
 * start instead of a compile error. The statement is therefore not written from memory — the `createSql`
 * Room exported for v7 is what the tripwires in MigrationContractTest compare against, and
 * Migration67RealSqliteProbeTest runs it against a real SQLite engine.
 *
 * Why `note` is the only nullable column: NULL is the pure highlight (S10's "Highlight" action), so
 * "no note" has to be storable and distinguishable from an emptied note.
 *
 * Why `IF NOT EXISTS`: it is the form Room itself writes in its exported schema (and in generated
 * migrations), so the migration and the export are byte-comparable. It does not weaken the check —
 * Room's post-migration validation still compares every column of the table it finds.
 */
val MIGRATION_6_7: Migration = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `annotations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`bookId` TEXT NOT NULL, `locator` TEXT NOT NULL, `selectedText` TEXT NOT NULL, " +
                "`note` TEXT, `createdAtEpochDay` INTEGER NOT NULL)",
        )
    }
}

/**
 * v7 -> v8 (M9/T1, S3/S6/S8): add the `shelves` and `shelf_books` tables and their indices.
 *
 * Why additive `CREATE TABLE` / `CREATE INDEX` and nothing else: both are *new* tables, so no existing
 * row is read, copied or rewritten — the library, bookmarks, annotations and every reading-state field
 * already on the device survive byte for byte. That property is the whole reason shelves are sibling
 * tables instead of columns (which would have needed a rebuild). The same reasoning as `bookmarks`
 * (v3 -> v4) and `annotations` (v6 -> v7).
 *
 * Why the columns are in this exact order and with this exact shape: Room validates the tables and
 * indices against the entities right after the migration runs, so any disagreement here is a crash on
 * the user's next app start instead of a compile error. The statements are therefore not written from
 * memory — they are the `createSql` Room exported for v8, byte for byte (MigrationContractTest and
 * Migration78RealSqliteProbeTest compare them against `8.json`).
 *
 * Why the two indices are created here too: Room's schema validation expects every index declared on
 * the entity. `index_shelf_books_shelfId_bookId` is unique (one link per book per shelf — S6's
 * per-link mode must not be duplicated) and `index_shelf_books_bookId` keeps the FK cascade off a full
 * table scan. The foreign keys' `ON DELETE CASCADE` actions are what make S3's rules hold by design:
 * deleting a shelf drops only its links, deleting/rescanning a book drops only its links, and no shelf
 * operation can delete a book.
 *
 * Why `IF NOT EXISTS`: it is the form Room itself writes in its exported schema (and in generated
 * migrations), so the migration and the export are byte-comparable. It does not weaken the check —
 * Room's post-migration validation still compares every column, index and foreign key.
 */
val MIGRATION_7_8: Migration = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `shelves` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `paletteKey` TEXT NOT NULL, `createdAtEpochDay` INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `shelf_books` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`shelfId` INTEGER NOT NULL, `bookId` TEXT NOT NULL, `displayMode` TEXT NOT NULL, " +
                "FOREIGN KEY(`shelfId`) REFERENCES `shelves`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_shelf_books_shelfId_bookId` " +
                "ON `shelf_books` (`shelfId`, `bookId`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_shelf_books_bookId` ON `shelf_books` (`bookId`)",
        )
    }
}
