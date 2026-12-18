package dev.carlos.ereader.data

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import dev.carlos.ereader.data.backup.ReadingBackupService
import dev.carlos.ereader.data.local.EreaderDatabase
import dev.carlos.ereader.data.local.MIGRATION_1_2
import dev.carlos.ereader.data.local.MIGRATION_2_3
import dev.carlos.ereader.data.local.MIGRATION_3_4
import dev.carlos.ereader.data.local.MIGRATION_4_5
import dev.carlos.ereader.data.local.MIGRATION_5_6
import dev.carlos.ereader.data.local.MIGRATION_6_7
import dev.carlos.ereader.data.local.MIGRATION_7_8
import dev.carlos.ereader.data.scan.LibraryScanner
import dev.carlos.ereader.data.scan.SafeDocumentDeleter

/**
 * Manual dependency injection: a plain object graph created once per app process.
 *
 * Why not Hilt yet (PRD stack lists it): the graph is still small. Hilt adds
 * a compiler plugin and codegen we do not need today; it is reconsidered when the
 * readers arrive (M3/M4) and the graph actually grows. Manual DI here keeps the
 * wiring visible for learning.
 */
class AppContainer(context: Context) {

    /** Application context only: the graph outlives Activities, so holding one would leak. */
    private val appContext: Context = context.applicationContext

    /**
     * The database with every migration declared explicitly.
     *
     * Why no fallbackToDestructiveMigration: a real library (and its reading state) already lives
     * on users' devices. A missing migration must crash loudly in development instead of silently
     * wiping the books it was supposed to preserve (S2, S4).
     *
     * Every migration is registered here in order: adding one to `EreaderDatabase.kt` and forgetting
     * this list makes Room throw at open time on a device that is still on the old version — which is
     * exactly the upgrade path this app is installed through.
     */
    private val database: EreaderDatabase = Room.databaseBuilder(
        appContext,
        EreaderDatabase::class.java,
        "ereader.db",
    ).addMigrations(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
    ).build()

    private val libraryScanner: LibraryScanner = LibraryScanner(appContext)

    /** Remembers the folder the user granted (S1). */
    val folderPreferences: FolderPreferences = FolderPreferences(appContext)

    /**
     * Reading settings shared by every book (M4/T5, S3/R14).
     *
     * Part of the app graph rather than created by the reader screen for the same reason as the
     * other stores: the DataStore file is one-per-process, and a second instance would risk two
     * writers on the same file.
     */
    val readerPreferences: ReaderPreferences = ReaderPreferences(appContext)

    /**
     * The app-wide colour mode (M6/T12, spec S19): one store, read at the root and written by the Settings
     * picker. Kept out of [readerPreferences] on purpose — the app theme and the page theme are independent
     * layers (see [ThemeMode] and [ReaderSettings]).
     */
    val appThemePreferences: AppThemePreferences = AppThemePreferences(appContext)

    /** Room + scanner: the library data the screens observe (S2, S5). */
    val bookRepository: BookRepository = BookRepository(
        // The DATABASE, not the three DAOs (M6/T15, S14): deleting a book has to span `books`, `bookmarks` and
        // `annotations` in one transaction, and only the database owner can open that (room-ktx
        // `withTransaction`). It also supplies the real file deleter and the cover prune from the same objects.
        database = database,
        scanner = libraryScanner,
        documentDeleter = SafeDocumentDeleter(appContext),
    )

    /**
     * Shelves data the Bookshelves section observes and writes (M9/T1, S2/S3/S6).
     *
     * Its own repository next to [bookRepository] because shelf rows live in their own `shelves` /
     * `shelf_books` tables and every shelf write goes through one ordered queue; the library repository's
     * scan/reading-state contract stays untouched.
     */
    val shelfRepository: ShelfRepository = ShelfRepository(database = database)

    /**
     * Backup and restore of the reading data and the shelves (M6/T11, S11/R29; shelves in M9/T2, S7).
     *
     * Part of the graph because it needs the DAOs only: the screens resolve it the same way they resolve the
     * repository, and the SAF plumbing (picking and writing a file) stays in the library UI, where Android
     * belongs.
     *
     * WHY the database's `withTransaction` is handed in: reading data lives in `BackupRestoreDao` and shelves
     * in `ShelfDao`, so only the database owner can open the one transaction that makes a restore either
     * land completely or not at all (the same reason [bookRepository] takes the database, M6/T15).
     */
    val readingBackupService: ReadingBackupService = ReadingBackupService(
        dao = database.backupRestoreDao(),
        shelfDao = database.shelfDao(),
        runInTransaction = { block -> database.withTransaction { block() } },
    )
}
