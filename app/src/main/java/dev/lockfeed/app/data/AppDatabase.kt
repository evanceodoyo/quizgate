package dev.lockfeed.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CategoryEntity::class,
        DeckEntity::class,
        QuestionEntity::class,
        QuestionStatsEntity::class,
        LockedAppEntity::class,
        QuizSessionEntity::class,
        SessionItemEntity::class,
        GrantEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categories(): CategoryDao
    abstract fun decks(): DeckDao
    abstract fun questions(): QuestionDao
    abstract fun stats(): StatsDao
    abstract fun lockedApps(): LockedAppDao
    abstract fun sessions(): SessionDao
    abstract fun grants(): GrantDao

    companion object {
        const val NAME = "lockfeed.db"

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, NAME).build()
    }
}
