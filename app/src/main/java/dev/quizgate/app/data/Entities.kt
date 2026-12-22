package dev.quizgate.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(defaultValue = "1") val enabled: Boolean = true,
)

@Entity(tableName = "decks")
data class DeckEntity(
    @PrimaryKey val id: String,
    val version: Int,
    /** 'bundled' or 'imported'. */
    val origin: String,
) {
    companion object {
        const val BUNDLED = "bundled"
        const val IMPORTED = "imported"
        /** Downloaded from the deck feed and not shipped in this APK. */
        const val REMOTE = "remote"
    }
}

@Entity(
    tableName = "questions",
    foreignKeys = [
        ForeignKey(
            entity = DeckEntity::class,
            parentColumns = ["id"],
            childColumns = ["deck_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
        ),
    ],
    indices = [
        Index(value = ["category_id", "active", "difficulty"], name = "idx_questions_pick"),
        Index(value = ["deck_id"], name = "idx_questions_deck"),
    ],
)
data class QuestionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "deck_id") val deckId: String,
    @ColumnInfo(name = "category_id") val categoryId: String,
    val topic: String,
    /** 1 easy, 2 medium, 3 hard. */
    val difficulty: Int,
    val prompt: String,
    val code: String?,
    /** JSON array of exactly 4 strings. */
    @ColumnInfo(name = "options_json") val optionsJson: String,
    /** 0 to 3, in stored order. */
    @ColumnInfo(name = "answer_index") val answerIndex: Int,
    val explanation: String,
    @ColumnInfo(name = "tags_json") val tagsJson: String,
    val source: String,
    @ColumnInfo(defaultValue = "1") val active: Boolean = true,
)

@Entity(
    tableName = "question_stats",
    foreignKeys = [
        ForeignKey(
            entity = QuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["question_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class QuestionStatsEntity(
    @PrimaryKey @ColumnInfo(name = "question_id") val questionId: String,
    @ColumnInfo(name = "times_seen") val timesSeen: Int,
    @ColumnInfo(name = "times_correct") val timesCorrect: Int,
    /** Result of the latest answer. */
    @ColumnInfo(name = "last_correct") val lastCorrect: Boolean,
    @ColumnInfo(name = "last_seen_at") val lastSeenAt: Long,
)

@Entity(tableName = "locked_apps")
data class LockedAppEntity(
    @PrimaryKey @ColumnInfo(name = "package_name") val packageName: String,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

@Entity(
    tableName = "quiz_sessions",
    indices = [Index(value = ["status", "finished_at"], name = "idx_sessions_status")],
)
data class QuizSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** 'UNLOCK' or 'CHANGE'. */
    val purpose: String,
    /** Set for UNLOCK. */
    @ColumnInfo(name = "target_package") val targetPackage: String?,
    /** JSON of the setting change, for CHANGE. */
    @ColumnInfo(name = "pending_change") val pendingChange: String?,
    /** Null means mixed. */
    @ColumnInfo(name = "category_id") val categoryId: String?,
    @ColumnInfo(name = "question_count") val questionCount: Int,
    @ColumnInfo(name = "pass_mark") val passMark: Int,
    /** 'OPEN', 'PASSED', 'FAILED'. */
    val status: String,
    @ColumnInfo(name = "correct_count", defaultValue = "0") val correctCount: Int = 0,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "finished_at") val finishedAt: Long? = null,
) {
    companion object {
        const val PURPOSE_UNLOCK = "UNLOCK"
        const val PURPOSE_CHANGE = "CHANGE"
        /** Practice: no unlock, no cooldown, and it never blocks another quiz. */
        const val PURPOSE_PRACTICE = "PRACTICE"
        const val OPEN = "OPEN"
        const val PASSED = "PASSED"
        const val FAILED = "FAILED"
    }
}

@Entity(
    tableName = "session_items",
    primaryKeys = ["session_id", "position"],
    foreignKeys = [
        ForeignKey(
            entity = QuizSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = QuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["question_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["question_id"], name = "idx_items_question")],
)
data class SessionItemEntity(
    @ColumnInfo(name = "session_id") val sessionId: Long,
    val position: Int,
    @ColumnInfo(name = "question_id") val questionId: String,
    /** Shuffled stored indexes, e.g. '2,0,3,1'. */
    @ColumnInfo(name = "option_order") val optionOrder: String,
    /** Stored index, null until answered. */
    @ColumnInfo(name = "chosen_index") val chosenIndex: Int? = null,
)

@Entity(tableName = "grants")
data class GrantEntity(
    @PrimaryKey @ColumnInfo(name = "package_name") val packageName: String,
    /** 'QUIZ' or 'EMERGENCY'. */
    val kind: String,
    /** Wall clock, for display. */
    @ColumnInfo(name = "granted_at") val grantedAt: Long,
    /** SystemClock.elapsedRealtime() ms. */
    @ColumnInfo(name = "expires_elapsed") val expiresElapsed: Long,
    /** Settings.Global.BOOT_COUNT. */
    @ColumnInfo(name = "boot_count") val bootCount: Int,
) {
    companion object {
        const val QUIZ = "QUIZ"
        const val EMERGENCY = "EMERGENCY"
    }
}

/** One time a locked app was blocked, and whether the user walked away from it. */
@Entity(
    tableName = "gate_events",
    indices = [Index(value = ["at"], name = "idx_events_at")],
)
data class GateEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "package_name") val packageName: String,
    /** Wall clock ms. */
    val at: Long,
    /** 'SHOWN' or 'LEFT'. */
    val kind: String,
) {
    companion object {
        const val SHOWN = "SHOWN"
        const val LEFT = "LEFT"
    }
}
