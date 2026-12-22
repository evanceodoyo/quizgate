package dev.quizgate.app.feed

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.quizgate.app.QuizGateApp
import java.util.concurrent.TimeUnit

/** Checks the deck feed about once a day when there is a connection. */
class FeedWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as QuizGateApp).container
        return if (container.checkForUpdates()) Result.success() else Result.retry()
    }

    companion object {
        private const val NAME = "deck-feed"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<FeedWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            workManager(context)?.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            workManager(context)?.cancelUniqueWork(NAME)
        }

        /** Null when WorkManager isn't set up (unit tests); the check is optional, so it never crashes the app. */
        private fun workManager(context: Context): WorkManager? =
            try {
                WorkManager.getInstance(context)
            } catch (e: IllegalStateException) {
                Log.w("QuizGate", "WorkManager unavailable", e)
                null
            }
    }
}
