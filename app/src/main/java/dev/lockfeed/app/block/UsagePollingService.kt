package dev.lockfeed.app.block

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.lockfeed.app.LockFeedApp
import dev.lockfeed.app.MainActivity
import dev.lockfeed.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * The fallback detector, for when the accessibility service can't be used. While the screen is
 * on it reads ACTIVITY_RESUMED usage events once a second, inside a specialUse foreground service.
 */
class UsagePollingService : Service(), ForegroundDetector {
    override val kind = ForegroundDetector.Kind.USAGE_STATS

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private val controller get() = (application as LockFeedApp).container.blockController

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        if (loop == null) {
            _running.value = true
            controller.detectorStarted(kind)
            start { pkg -> controller.onForeground(pkg) }
        }
        return START_STICKY
    }

    override fun start(onForeground: (packageName: String) -> Unit) {
        val usm = getSystemService(UsageStatsManager::class.java)
        val power = getSystemService(PowerManager::class.java)
        var lastPackage: String? = null
        var wasInteractive = true
        var since = System.currentTimeMillis() - 10_000
        loop = scope.launch {
            while (isActive) {
                val interactive = power.isInteractive
                // The accessibility service, when connected, is the only detector that runs.
                if (interactive && !GateAccessibilityService.connected.value) {
                    val now = System.currentTimeMillis()
                    val resumed = latestResumed(usm, since - 1_000, now)
                    since = now
                    withContext(Dispatchers.Main) {
                        if (resumed != null && resumed != lastPackage) {
                            lastPackage = resumed
                            onForeground(resumed)
                        } else if (!wasInteractive) {
                            controller.recheck()
                        }
                    }
                }
                wasInteractive = interactive
                delay(1_000)
            }
        }
    }

    private fun latestResumed(usm: UsageStatsManager, from: Long, to: Long): String? = try {
        val events = usm.queryEvents(from, to)
        val e = UsageEvents.Event()
        var latest: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) latest = e.packageName
        }
        latest
    } catch (e: Exception) {
        Log.e("LockFeedUsage", "queryEvents failed", e)
        null
    }

    override fun stop() {
        loop?.cancel()
        loop = null
    }

    override fun onDestroy() {
        stop()
        scope.cancel()
        _running.value = false
        controller.detectorStopped(kind)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.fallback_channel_name), NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.fallback_notification))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "detector"
        private const val NOTIFICATION_ID = 1
        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, UsagePollingService::class.java))
            }.onFailure { Log.e("LockFeedUsage", "Could not start the fallback detector", it) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, UsagePollingService::class.java))
        }

        /** Starts the fallback if the user chose it, protection is on and the accessibility service is off. */
        fun startIfWanted(context: Context) {
            val app = context.applicationContext as LockFeedApp
            val s = runBlocking { app.container.settings.current() }
            if (s.onboardingDone && s.useFallback && s.protectionOn && !GateAccessibilityService.connected.value &&
                Permissions.hasUsageAccess(context)
            ) {
                start(context)
            }
        }
    }
}
