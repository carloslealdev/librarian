package dev.carlos.ereader.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class BookDao {

    @Query("SELECT * FROM books ORDER BY title COLLATE NOCASE ASC")
    abstract fun observeAll(): Flow<List<BookEntity>>

    @Upsert
    abstract suspend fun upsertAll(books: List<BookEntity>)

    @Query("DELETE FROM books WHERE id NOT IN (:keepIds)")
    abstract suspend fun deleteMissing(keepIds: List<String>)

    @Query("DELETE FROM books")
    abstract suspend fun clearAll()

    /**
     * Atomically replaces the library with the scan result: found books are upserted,
     * books whose files disappeared from the folder are removed. A transaction is
     * required so readers never observe a half-updated library.
     */
    @Transaction
    open suspend fun replaceAll(books: List<BookEntity>) {
        if (books.isEmpty()) {
            clearAll()
        } else {
            upsertAll(books)
            deleteMissing(books.map { it.id })
        }
    }
}
