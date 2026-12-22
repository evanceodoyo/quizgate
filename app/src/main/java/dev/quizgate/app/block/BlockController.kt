package dev.quizgate.app.block

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import dev.quizgate.app.data.AppDatabase
import dev.quizgate.app.data.GateEventEntity
import dev.quizgate.app.data.GrantEntity
import dev.quizgate.app.data.SettingsStore
import dev.quizgate.app.gate.GateActivity
import dev.quizgate.app.quiz.DeviceClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Turns "this package is now in front" into a decision. It keeps the locked packages and the
 * unlocks in memory, fed by Room and DataStore flows, so it never queries the database on the
 * main thread. All public methods are called on the main thread.
 */
class BlockController(
    private val context: Context,
    private val db: AppDatabase,
    private val settings: SettingsStore,
    private val clock: DeviceClock,
    private val scope: CoroutineScope,
) {
    private val main = Handler(Looper.getMainLooper())
    private val ownPackage = context.packageName

    @Volatile private var locked: Set<String> = emptySet()
    @Volatile private var unlocks: Map<String, Unlock> = emptyMap()
    @Volatile private var protectionOn = true
    @Volatile private var loaded = false

    /** The app now in front, as last reported by the running detector. */
    @Volatile var currentPackage: String? = null
        private set

    private var lastHomeExit: HomeExit? = null
    private var lastShown: Pair<String, Long>? = null
    private var watchJob: Job? = null

    private val _error = MutableStateFlow<String?>(null)
    /** Set when the service hit a database error; the home screen shows the banner. */
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _activeDetector = MutableStateFlow<ForegroundDetector.Kind?>(null)
    val activeDetector: StateFlow<ForegroundDetector.Kind?> = _activeDetector.asStateFlow()

    private val expiryCheck = Runnable { recheck() }
    private val warning = Runnable { warnIfStillInFront() }

    /** Starts watching the database. Safe to call more than once. */
    fun ensureWatching() {
        if (watchJob?.isActive == true) return
        watchJob = scope.launch {
            combine(db.lockedApps().observeAll(), db.grants().observeAll(), settings.settings) { apps, grants, s ->
                Triple(apps.map { it.packageName }.toSet(), grants, s.protectionOn)
            }
                .catch { e ->
                    Log.e(TAG, "Could not read locks", e)
                    _error.value = e.message ?: e.javaClass.simpleName
                }
                .collect { (apps, grants, on) ->
                    locked = apps
                    unlocks = grants.associate { it.packageName to Unlock(it.expiresElapsed, it.bootCount) }
                    protectionOn = on
                    loaded = true
                    _error.value = null
                }
        }
    }

    fun detectorStarted(kind: ForegroundDetector.Kind) {
        _activeDetector.value = kind
        ensureWatching()
    }

    fun detectorStopped(kind: ForegroundDetector.Kind) {
        if (_activeDetector.value == kind) _activeDetector.value = null
    }

    /** Called by the running detector whenever a package comes to the front. */
    fun onForeground(packageName: String) {
        // 1. Ignore System UI, the current keyboard and QuizGate itself.
        if (packageName == ownPackage || packageName == SYSTEM_UI || packageName == currentKeyboard()) return
        // 2. Record the package as the current app.
        currentPackage = packageName
        evaluate(packageName)
    }

    /** Runs the expiry check again, for instance when the screen turns on. */
    fun recheck() {
        currentPackage?.let { evaluate(it) }
    }

    /** The gate sent the user Home from [packageName]. */
    fun recordHomeExit(packageName: String) {
        lastHomeExit = HomeExit(packageName, clock.elapsedMillis())
        if (currentPackage == packageName) currentPackage = null
    }

    /** Records an unlock immediately, so the reveal isn't gated before the database flow catches up. */
    fun noteGrant(grant: GrantEntity) {
        unlocks = unlocks + (grant.packageName to Unlock(grant.expiresElapsed, grant.bootCount))
    }

    /**
     * After a pass the gate removes its task, which normally reveals the locked app. If that app is
     * not in front within 500 ms, start its launch intent.
     */
    fun ensureRevealed(packageName: String) {
        main.postDelayed({
            if (currentPackage != packageName) {
                context.packageManager.getLaunchIntentForPackage(packageName)?.let {
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(it) }.onFailure { e -> Log.e(TAG, "Could not reveal $packageName", e) }
                }
            }
        }, BlockPolicy.HOME_EXIT_GRACE_MS)
    }

    private fun evaluate(packageName: String) {
        main.removeCallbacks(expiryCheck)
        main.removeCallbacks(warning)
        // The user is never trapped: on errors, or before the first load, the app is allowed.
        if (!protectionOn || _error.value != null || !loaded) return
        val decision = try {
            BlockPolicy.decide(
                packageName = packageName,
                locked = locked,
                unlocks = unlocks,
                nowElapsed = clock.elapsedMillis(),
                bootCount = clock.bootCount(),
                lastHomeExit = lastHomeExit,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Policy failed", e)
            _error.value = e.message ?: e.javaClass.simpleName
            BlockDecision.Allow
        }
        when (decision) {
            BlockDecision.Allow -> Unit
            is BlockDecision.AllowUntil -> scheduleExpiry(decision.expiresElapsed)
            BlockDecision.Gate -> launchGate(packageName)
        }
    }

    private fun scheduleExpiry(expiresElapsed: Long) {
        val left = expiresElapsed - clock.elapsedMillis()
        if (left > WARNING_MS) main.postDelayed(warning, left - WARNING_MS)
        main.postDelayed(expiryCheck, left.coerceAtLeast(0) + 50)
    }

    private fun warnIfStillInFront() {
        val pkg = currentPackage ?: return
        if (pkg in locked) {
            Toast.makeText(context, "${appLabel(pkg)} locks again in 1 minute", Toast.LENGTH_LONG).show()
        }
    }

    /** The user left the gate for [packageName] without unlocking it. */
    fun recordWalkAway(packageName: String) {
        record(packageName, GateEventEntity.LEFT)
    }

    /** Ends an unlock early. */
    fun relock(packageName: String) {
        unlocks = unlocks - packageName
        scope.launch { runCatching { db.grants().delete(packageName) } }
    }

    private fun record(packageName: String, kind: String) {
        val event = GateEventEntity(packageName = packageName, at = clock.wallMillis(), kind = kind)
        scope.launch { runCatching { db.events().insert(event) }.onFailure { Log.e(TAG, "Could not record $kind", it) } }
    }

    private fun launchGate(packageName: String) {
        // One open of an app can report several window changes; count it once.
        val now = clock.elapsedMillis()
        val last = lastShown
        if (last == null || last.first != packageName || now - last.second > SHOWN_DEDUPE_MS) {
            record(packageName, GateEventEntity.SHOWN)
        }
        lastShown = packageName to now
        val intent = Intent(context, GateActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(GateActivity.EXTRA_PACKAGE, packageName)
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Could not open the gate", e)
        }
    }

    private fun currentKeyboard(): String? =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')

    private fun appLabel(pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    companion object {
        private const val TAG = "QuizGateBlock"
        const val SYSTEM_UI = "com.android.systemui"
        private const val WARNING_MS = 60_000L
        private const val SHOWN_DEDUPE_MS = 3_000L
    }
}
