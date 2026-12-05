package dev.carlos.ereader.data

import android.content.Context
import androidx.room.Room
import dev.carlos.ereader.data.local.EreaderDatabase

/**
 * Manual dependency injection: a plain object graph created once per app process.
 *
 * Why not Hilt yet (PRD stack lists it): the graph is still three objects. Hilt adds
 * a compiler plugin and codegen we do not need today; it is reconsidered when the
 * readers arrive (M3/M4) and the graph actually grows. Manual DI here keeps the
 * wiring visible for learning.
 */
class AppContainer(context: Context) {

    private val database: EreaderDatabase = Room.databaseBuilder(
        context.applicationContext,
        EreaderDatabase::class.java,
        "ereader.db",
    ).build()

    val bookRepository: BookRepository = BookRepository(database.bookDao())
}
