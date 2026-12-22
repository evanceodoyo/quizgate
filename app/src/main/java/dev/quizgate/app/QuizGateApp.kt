package dev.quizgate.app

import android.app.Application

class QuizGateApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.startUp()
    }
}
