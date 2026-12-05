package dev.carlos.ereader.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Version 1 schema: books only. Schema exports land in app/schemas/ (kept in git)
 * so future migrations can be reviewed against the exact previous shape.
 */
@Database(entities = [BookEntity::class], version = 1, exportSchema = true)
abstract class EreaderDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
}
