package dev.quizgate.app

import android.app.Application
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import dev.quizgate.app.block.BlockController
import dev.quizgate.app.block.UsagePollingService
import dev.quizgate.app.data.AppDatabase
import dev.quizgate.app.data.AppsRepository
import dev.quizgate.app.data.DeckImporter
import dev.quizgate.app.data.DeckLoader
import dev.quizgate.app.data.RulesRepository
import dev.quizgate.app.data.SettingsStore
import dev.quizgate.app.feed.FeedSync
import dev.quizgate.app.feed.FeedWorker
import dev.quizgate.app.feed.SyncResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import dev.quizgate.app.quiz.DeviceClock
import dev.quizgate.app.quiz.GrantListener
import dev.quizgate.app.quiz.PendingChange
import dev.quizgate.app.quiz.QuizEngine
import dev.quizgate.app.quiz.QuizPurpose
import dev.quizgate.app.quiz.QuizRepository
import java.io.File
import java.time.LocalDate
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Device time sources for unlocks (elapsed realtime + boot count) and for calendar days. */
class AndroidClock(private val app: Application) : DeviceClock {
    override fun wallMillis() = System.currentTimeMillis()
    override fun elapsedMillis() = SystemClock.elapsedRealtime()
    override fun bootCount() = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)
    override fun today(): LocalDate = LocalDate.now()
}

/** The app's single dependency container, created in [QuizGateApp]. */
class AppContainer(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db: AppDatabase = AppDatabase.create(app)
    val settings = SettingsStore(app)
    val clock: DeviceClock = AndroidClock(app)
    val importer = DeckImporter(db)
    val deckLoader = DeckLoader(db) {
        app.assets.list(DECK_DIR).orEmpty().sorted()
            .filter { it.endsWith(".json") }
            .map { name -> app.assets.open("$DECK_DIR/$name").bufferedReader().use { it.readText() } }
    }
    val blockController = BlockController(app, db, settings, clock, scope)
    val apps = AppsRepository(app, db)

    val quiz = QuizRepository(
        db = db,
        settingsStore = settings,
        clock = clock,
        engine = QuizEngine(Random.Default) { System.currentTimeMillis() },
        changeApplier = { applyChange(it) },
        grantListener = GrantListener { blockController.noteGrant(it) },
    )

    val rules = RulesRepository(db, settings, importer, File(app.filesDir, "pending-import.json"))

    /** The deck feed, when this build names a GitHub repo for it. */
    val feed: FeedSync? = BuildConfig.FEED_REPO.takeIf { it.isNotBlank() }
        ?.let { FeedSync(db, it, BuildConfig.VERSION_NAME) }
    private val feedLock = Mutex()
    val feedBusy = MutableStateFlow(false)
    /** The last check's result in this process, for the settings row. */
    val lastSync = MutableStateFlow<SyncResult?>(null)

    /**
     * Downloads newer decks and checks for a release. Returns false when it should be retried
     * (no connection, server error). Does nothing when updates are off.
     */
    suspend fun checkForUpdates(): Boolean {
        val f = feed ?: return true
        if (!settings.current().updatesOn) return true
        decksReady.await()
        return feedLock.withLock {
            feedBusy.value = true
            try {
                val r = f.sync()
                settings.setUpdateCheck(clock.wallMillis(), r.release?.version, r.release?.url)
                lastSync.value = r
                r.errors.isEmpty()
            } catch (e: Exception) {
                Log.w("QuizGate", "Update check failed", e)
                false
            } finally {
                feedBusy.value = false
            }
        }
    }

    suspend fun setUpdatesOn(on: Boolean) {
        settings.setUpdatesOn(on)
        if (on) {
            FeedWorker.schedule(app)
            scope.launch { checkForUpdates() }
        } else {
            FeedWorker.cancel(app)
        }
    }

    /** Completes once the bundled decks are loaded. */
    val decksReady = CompletableDeferred<Unit>()

    /** A quiz the main app asked for, picked up by the quiz screen. */
    val quizRequest = MutableStateFlow<QuizPurpose?>(null)

    fun startUp() {
        scope.launch {
            try {
                deckLoader.loadBundled()
            } catch (e: Exception) {
                Log.e("QuizGate", "Could not load decks", e)
            } finally {
                decksReady.complete(Unit)
            }
            db.grants().deleteExpired(clock.bootCount(), clock.elapsedMillis())
            // Keep 90 days of block history; Home only shows today.
            db.events().deleteBefore(clock.wallMillis() - 90L * 24 * 3_600_000)
        }
        blockController.ensureWatching()
        if (feed != null) scope.launch { if (settings.current().updatesOn) FeedWorker.schedule(app) }
        // Warm the app list so the picker opens without a wait.
        scope.launch { runCatching { apps.lockableApps() } }
        scope.launch { UsagePollingService.startIfWanted(app) }
    }

    /** Midnight today, local time, in wall ms. */
    fun startOfToday(): Long = clock.today().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    private suspend fun applyChange(change: PendingChange) {
        when (change) {
            is PendingChange.RemoveLock -> db.lockedApps().delete(change.packageName)
            PendingChange.ProtectionOff -> {
                settings.setProtectionOn(false)
                UsagePollingService.stop(app)
            }
            is PendingChange.UpdateSettings -> settings.setQuizSettings(QuizEngine.normalize(change.toSettings()))
            is PendingChange.ImportDeck -> {
                val file = File(change.path)
                if (file.exists()) {
                    val result = importer.import(file.readBytes())
                    if (result is DeckImporter.Result.Error) Log.e("QuizGate", "Import failed: ${result.message}")
                    file.delete()
                }
            }
        }
    }

    companion object {
        const val DECK_DIR = "questions"
    }
}
