package dev.carlos.ereader

import android.app.Application
import dev.carlos.ereader.data.AppContainer

/**
 * Application subclass: owns the object graph for the whole process
 * (see AppContainer — manual DI for now).
 */
class EreaderApplication : Application() {

    lateinit var appContainer: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        appContainer = AppContainer(this)
    }
}
