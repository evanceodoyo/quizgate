package dev.lockfeed.app

import android.app.Application
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import dev.lockfeed.app.block.BlockController
import dev.lockfeed.app.block.UsagePollingService
import dev.lockfeed.app.data.AppDatabase
import dev.lockfeed.app.data.AppsRepository
import dev.lockfeed.app.data.DeckImporter
import dev.lockfeed.app.data.DeckLoader
import dev.lockfeed.app.data.RulesRepository
import dev.lockfeed.app.data.SettingsStore
import dev.lockfeed.app.quiz.DeviceClock
import dev.lockfeed.app.quiz.GrantListener
import dev.lockfeed.app.quiz.PendingChange
import dev.lockfeed.app.quiz.QuizEngine
import dev.lockfeed.app.quiz.QuizPurpose
import dev.lockfeed.app.quiz.QuizRepository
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

/** The app's single dependency container, created in [LockFeedApp]. */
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

    /** Completes once the bundled decks are loaded. */
    val decksReady = CompletableDeferred<Unit>()

    /** A quiz the main app asked for, picked up by the quiz screen. */
    val quizRequest = MutableStateFlow<QuizPurpose?>(null)

    fun startUp() {
        scope.launch {
            try {
                deckLoader.loadBundled()
            } catch (e: Exception) {
                Log.e("LockFeed", "Could not load decks", e)
            } finally {
                decksReady.complete(Unit)
            }
            db.grants().deleteExpired(clock.bootCount(), clock.elapsedMillis())
        }
        blockController.ensureWatching()
        scope.launch { UsagePollingService.startIfWanted(app) }
    }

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
                    if (result is DeckImporter.Result.Error) Log.e("LockFeed", "Import failed: ${result.message}")
                    file.delete()
                }
            }
        }
    }

    companion object {
        const val DECK_DIR = "questions"
    }
}
