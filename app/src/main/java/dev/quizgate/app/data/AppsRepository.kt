package dev.quizgate.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager
import dev.quizgate.app.block.BlockController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledApp(val packageName: String, val label: String)

/** Lists launchable apps through the launcher-intent <queries> entry; no QUERY_ALL_PACKAGES. */
class AppsRepository(private val context: Context, private val db: AppDatabase) {
    private val pm: PackageManager = context.packageManager

    /**
     * Launchable apps that can be locked. Locked apps that were uninstalled leave the locked list
     * here, the next time the list loads.
     */
    /** The last loaded list, so the picker opens at once; it refreshes in the background. */
    @Volatile var cached: List<InstalledApp>? = null
        private set

    suspend fun lockableApps(): List<InstalledApp> = withContext(Dispatchers.IO) {
        val hidden = unlockablePackages()
        val launchable = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0,
        ).map { it.activityInfo.packageName }.toSet()

        val gone = db.lockedApps().all().map { it.packageName }.filter { it !in launchable }
        if (gone.isNotEmpty()) db.lockedApps().deleteAll(gone)

        (launchable - hidden)
            .map { InstalledApp(it, label(it)) }
            .sortedBy { it.label.lowercase() }
            .also { cached = it }
    }

    fun label(pkg: String): String = runCatching {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /**
     * QuizGate, Settings, the default phone, messaging and launcher apps, keyboards, System UI and
     * the package installer can't be locked, so calls and phone settings stay reachable.
     */
    fun unlockablePackages(): Set<String> {
        val out = mutableSetOf(
            context.packageName,
            BlockController.SYSTEM_UI,
            "com.android.settings",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
        )
        pm.resolveActivity(Intent(android.provider.Settings.ACTION_SETTINGS), 0)
            ?.activityInfo?.packageName?.let(out::add)
        runCatching { context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage }
            .getOrNull()?.let(out::add)
        runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()?.let(out::add)
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .forEach { out += it.activityInfo.packageName }
        runCatching { context.getSystemService(InputMethodManager::class.java).inputMethodList }
            .getOrNull()?.forEach { out += it.packageName }
        return out
    }
}
