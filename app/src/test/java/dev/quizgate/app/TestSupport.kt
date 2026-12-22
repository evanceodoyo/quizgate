package dev.quizgate.app

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.quizgate.app.data.AppDatabase
import dev.quizgate.app.data.DeckLoader
import dev.quizgate.app.data.SettingsStore
import dev.quizgate.app.quiz.DeviceClock
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class FakeClock(
    var wall: Long = 1_766_000_000_000,
    var elapsed: Long = 1_000_000,
    var boot: Int = 7,
    var date: LocalDate = LocalDate.of(2026, 12, 22),
) : DeviceClock {
    override fun wallMillis() = wall
    override fun elapsedMillis() = elapsed
    override fun bootCount() = boot
    override fun today() = date
    fun advance(ms: Long) {
        wall += ms
        elapsed += ms
    }
}

object TestSupport {
    val context: Context get() = ApplicationProvider.getApplicationContext()

    fun db(): AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()

    fun settings(): SettingsStore {
        val dir = Files.createTempDirectory("ds").toFile()
        return SettingsStore(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
                File(dir, "settings.preferences_pb")
            }
        )
    }

    /** The bundled deck files, read straight from the module's assets. */
    fun bundledDecks(): List<String> =
        File("src/main/assets/questions").listFiles { f -> f.extension == "json" }!!
            .sortedBy { it.name }
            .map { it.readText() }

    fun loader(db: AppDatabase) = DeckLoader(db) { bundledDecks() }
}
