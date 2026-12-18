package dev.carlos.ereader.data

import android.util.Log
import dev.carlos.ereader.data.local.EreaderDatabase
import dev.carlos.ereader.data.local.ShelfBookEntity
import dev.carlos.ereader.data.local.ShelfDao
import dev.carlos.ereader.data.local.ShelfEntity
import dev.carlos.ereader.model.Shelf
import dev.carlos.ereader.model.ShelfBook
import dev.carlos.ereader.model.ShelfDisplayMode
import dev.carlos.ereader.model.ShelfDisplayModeRules
import dev.carlos.ereader.model.ShelfNameRules
import dev.carlos.ereader.model.ShelfPaletteRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Single entry point the Bookshelves UI uses to read and write shelves (M9/T1, S2/S3/S6/S8).
 *
 * WHY its own repository instead of adding methods to [BookRepository]: shelf rows live in their own
 * tables (`shelves`, `shelf_books`) with their own DAO, and the library repository's contract — scan
 * results, reading positions and the per-book reading-state cascade — stays reviewable on its own. The
 * UI (M9/T4/T5) resolves one [ShelfRepository] from the app graph, next to [BookRepository].
 *
 * WHY the writes are non-suspending and queued like [BookRepository]'s reading-state writes:
 *  - a shelf tap (create/rename/delete/toggle) usually ends the interaction, so the write must outlive
 *    the composition and run on [writeScope] instead of a screen-scoped coroutine;
 *  - one single-consumer queue preserves call order for writes to the same row (rename then rename,
 *    add then remove, flip the mode twice): without it, two quick taps could land out of order and the
 *    stored choice would be the one the user did not pick last;
 *  - a failed write is reported through [logWriteFailure] instead of killing the queue, so every later
 *    shelf write still lands (best effort must be observable — a vanished shelf is undebuggable
 *    otherwise).
 *
 * All the validation/normalisation that is not SQL (blank names, unknown palette keys, display-mode
 * fallback) is the pure rule objects in `model/Shelf.kt`, shared with the UI (M9/T4) and backup (M9/T2).
 */
class ShelfRepository internal constructor(
    private val shelfDao: ShelfDao,
    /**
     * Scope for writes that must outlive the screen that started them (the same reason [BookRepository]
     * owns one): leaving the Bookshelves screen must not cancel the shelf the user just created.
     */
    private val writeScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    /**
     * Sink for a shelf write that could not be persisted. A parameter for the same reason as
     * [BookRepository]: `android.util.Log` does not exist in JVM tests, and the failure path must be
     * observed there.
     */
    private val logWriteFailure: (Exception) -> Unit = ::logShelfWriteFailure,
) {

    /**
     * Production wiring: the repository reads/writes through the one database's [ShelfDao], and the
     * caller owns the app-lifetime write scope.
     */
    constructor(
        database: EreaderDatabase,
        writeScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    ) : this(
        shelfDao = database.shelfDao(),
        writeScope = writeScope,
    )

    /**
     * Every shelf in creation order, with its palette resolved to a preset (an unknown stored key
     * becomes [dev.carlos.ereader.model.ShelfPalette.DEFAULT] instead of crashing — S2).
     */
    val shelves: Flow<List<Shelf>> = shelfDao.observeAll().map { rows ->
        rows.map { row ->
            Shelf(
                id = row.id,
                name = row.name,
                palette = ShelfPaletteRules.fromStored(row.paletteKey),
                createdAtEpochDay = row.createdAtEpochDay,
            )
        }
    }

    /**
     * The visible books on one shelf, in link order (S3/S6).
     *
     * The DAO's inner join already drops any link whose book row no longer exists (no phantom books),
     * and each row's stored display mode is resolved here — an unknown/missing value becomes the stable
     * book-id-derived default instead of crashing.
     */
    fun observeShelfBooks(shelfId: Long): Flow<List<ShelfBook>> =
        shelfDao.observeBooksForShelf(shelfId).map { rows ->
            rows.map { row ->
                ShelfBook(
                    book = row.book.toUiModel(),
                    displayMode = ShelfDisplayModeRules.fromStored(row.linkDisplayMode, row.book.id),
                )
            }
        }

    /** One queued shelf write; private because callers describe shelf operations, not SQL. */
    private sealed interface ShelfWrite {
        data class Create(val name: String, val paletteKey: String, val createdAtEpochDay: Long) : ShelfWrite
        data class Rename(val shelfId: Long, val name: String) : ShelfWrite
        data class ChangePalette(val shelfId: Long, val paletteKey: String) : ShelfWrite
        data class Delete(val shelfId: Long) : ShelfWrite
        data class AddBook(val shelfId: Long, val bookId: String, val displayMode: String) : ShelfWrite
        data class RemoveBook(val shelfId: Long, val bookId: String) : ShelfWrite
        data class SetDisplayMode(val shelfId: Long, val bookId: String, val displayMode: String) : ShelfWrite
    }

    private val shelfWrites = Channel<ShelfWrite>(Channel.UNLIMITED)

    init {
        writeScope.launch {
            for (write in shelfWrites) {
                try {
                    when (write) {
                        is ShelfWrite.Create -> shelfDao.insertShelf(
                            ShelfEntity(
                                name = write.name,
                                paletteKey = write.paletteKey,
                                createdAtEpochDay = write.createdAtEpochDay,
                            ),
                        )

                        is ShelfWrite.Rename -> shelfDao.renameShelf(
                            shelfId = write.shelfId,
                            name = write.name,
                        )

                        is ShelfWrite.ChangePalette -> shelfDao.updatePalette(
                            shelfId = write.shelfId,
                            paletteKey = write.paletteKey,
                        )

                        is ShelfWrite.Delete -> shelfDao.deleteShelf(shelfId = write.shelfId)

                        is ShelfWrite.AddBook -> shelfDao.insertBookLink(
                            ShelfBookEntity(
                                shelfId = write.shelfId,
                                bookId = write.bookId,
                                displayMode = write.displayMode,
                            ),
                        )

                        is ShelfWrite.RemoveBook -> shelfDao.deleteBookLink(
                            shelfId = write.shelfId,
                            bookId = write.bookId,
                        )

                        is ShelfWrite.SetDisplayMode -> shelfDao.updateDisplayMode(
                            shelfId = write.shelfId,
                            bookId = write.bookId,
                            displayMode = write.displayMode,
                        )
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    // One failed write must not kill the single consumer every later shelf write
                    // shares; report it so a shelf that did not save is observable.
                    logWriteFailure(error)
                }
            }
        }
    }

    /**
     * Creates a shelf (S2). A blank/whitespace-only [name] is rejected (no row is written); duplicate
     * names are allowed. [paletteKey] is normalised to a preset key — unknown or null stores the
     * default palette.
     */
    fun createShelf(name: String, paletteKey: String?, createdAtEpochDay: Long) {
        val validatedName = ShelfNameRules.validated(name) ?: return
        shelfWrites.trySend(
            ShelfWrite.Create(
                name = validatedName,
                paletteKey = ShelfPaletteRules.storedKeyFromInput(paletteKey),
                createdAtEpochDay = createdAtEpochDay,
            ),
        )
    }

    /** Renames one shelf (S2). A blank name is rejected and writes nothing. */
    fun renameShelf(shelfId: Long, name: String) {
        val validatedName = ShelfNameRules.validated(name) ?: return
        shelfWrites.trySend(ShelfWrite.Rename(shelfId = shelfId, name = validatedName))
    }

    /** Changes one shelf's preset palette (S2); an unknown key stores the default palette key. */
    fun changeShelfPalette(shelfId: Long, paletteKey: String?) {
        shelfWrites.trySend(
            ShelfWrite.ChangePalette(
                shelfId = shelfId,
                paletteKey = ShelfPaletteRules.storedKeyFromInput(paletteKey),
            ),
        )
    }

    /**
     * Deletes a shelf (S3): its row and its links go, never a book, its progress, bookmarks or
     * annotations (the foreign-key cascade on `shelf_books` owns the links).
     */
    fun deleteShelf(shelfId: Long) {
        shelfWrites.trySend(ShelfWrite.Delete(shelfId = shelfId))
    }

    /**
     * Puts one book on one shelf (S3/S6). A newly added link starts in the stable book-id-derived
     * display mode (some spines, some covers on an untouched shelf); adding a book that is already on
     * the shelf is a no-op and keeps the user's chosen mode.
     */
    fun addBookToShelf(shelfId: Long, bookId: String) {
        shelfWrites.trySend(
            ShelfWrite.AddBook(
                shelfId = shelfId,
                bookId = bookId,
                displayMode = ShelfDisplayModeRules.defaultFor(bookId).name,
            ),
        )
    }

    /** Removes one book from one shelf (S3); the book and its reading state are untouched. */
    fun removeBookFromShelf(shelfId: Long, bookId: String) {
        shelfWrites.trySend(ShelfWrite.RemoveBook(shelfId = shelfId, bookId = bookId))
    }

    /** Stores the user's spine/cover choice for one book on one shelf (S6). */
    fun setShelfBookDisplayMode(shelfId: Long, bookId: String, displayMode: ShelfDisplayMode) {
        shelfWrites.trySend(
            ShelfWrite.SetDisplayMode(
                shelfId = shelfId,
                bookId = bookId,
                displayMode = displayMode.name,
            ),
        )
    }
}

/** The production [ShelfRepository.logWriteFailure]: logcat, with the throwable attached. */
private fun logShelfWriteFailure(error: Exception) {
    Log.w("ShelfRepository", "Shelf change not saved; your shelves may be out of date", error)
}
