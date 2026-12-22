package dev.lockfeed.app

import android.app.Application

class LockFeedApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.startUp()
    }
}
