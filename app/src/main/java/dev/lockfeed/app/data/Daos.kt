package dev.lockfeed.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sort_order, name")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sort_order, name")
    suspend fun all(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun get(id: String): CategoryEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(category: CategoryEntity): Long

    @Query("UPDATE categories SET name = :name, sort_order = :sortOrder WHERE id = :id")
    suspend fun updateDetails(id: String, name: String, sortOrder: Int)

    @Query("UPDATE categories SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("DELETE FROM categories WHERE id NOT IN (SELECT DISTINCT category_id FROM questions)")
    suspend fun deleteEmpty(): Int

    @Query("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM categories")
    suspend fun nextSortOrder(): Int
}

@Dao
interface DeckDao {
    @Query("SELECT * FROM decks WHERE id = :id")
    suspend fun get(id: String): DeckEntity?

    @Upsert
    suspend fun upsert(deck: DeckEntity)

    @Query("SELECT * FROM decks WHERE origin = 'imported' ORDER BY id")
    fun observeImported(): Flow<List<DeckEntity>>

    @Query("SELECT id FROM decks WHERE origin = 'bundled'")
    suspend fun bundledIds(): List<String>

    @Query("DELETE FROM decks WHERE id = :id")
    suspend fun delete(id: String)
}

data class PickRow(
    val id: String,
    val categoryId: String,
    val difficulty: Int,
    val timesSeen: Int?,
    val lastCorrect: Boolean?,
    val lastSeenAt: Long?,
)

data class CategoryCount(val categoryId: String, val count: Int)

data class TopicStatsRow(
    val categoryId: String,
    val topic: String,
    val total: Int,
    val seen: Int,
    val answers: Int,
    val correct: Int,
)

@Dao
interface QuestionDao {
    @Upsert
    suspend fun upsertAll(questions: List<QuestionEntity>)

    @Query("SELECT * FROM questions WHERE id IN (:ids)")
    suspend fun byIds(ids: List<String>): List<QuestionEntity>

    @Query("SELECT id FROM questions WHERE deck_id = :deckId")
    suspend fun idsInDeck(deckId: String): List<String>

    @Query("SELECT id, deck_id FROM questions WHERE id IN (:ids)")
    suspend fun owners(ids: List<String>): List<QuestionOwner>

    @Query("UPDATE questions SET active = 0 WHERE deck_id = :deckId AND id NOT IN (:keep)")
    suspend fun deactivateMissing(deckId: String, keep: List<String>)

    @Query("SELECT COUNT(*) FROM questions")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM questions WHERE active = 1")
    suspend fun activeCount(): Int

    @Query(
        """
        SELECT q.id AS id, q.category_id AS categoryId, q.difficulty AS difficulty,
               s.times_seen AS timesSeen, s.last_correct AS lastCorrect, s.last_seen_at AS lastSeenAt
        FROM questions q LEFT JOIN question_stats s ON s.question_id = q.id
        WHERE q.active = 1
        """
    )
    suspend fun pickRows(): List<PickRow>

    @Query(
        """
        SELECT category_id AS categoryId, COUNT(*) AS count FROM questions
        WHERE active = 1 AND difficulty IN (:difficulties)
        GROUP BY category_id
        """
    )
    suspend fun countsByCategory(difficulties: List<Int>): List<CategoryCount>

    @Query(
        """
        SELECT q.category_id AS categoryId, q.topic AS topic, COUNT(*) AS total,
               COALESCE(SUM(CASE WHEN s.times_seen > 0 THEN 1 ELSE 0 END), 0) AS seen,
               COALESCE(SUM(s.times_seen), 0) AS answers,
               COALESCE(SUM(s.times_correct), 0) AS correct
        FROM questions q LEFT JOIN question_stats s ON s.question_id = q.id
        WHERE q.active = 1
        GROUP BY q.category_id, q.topic
        ORDER BY q.category_id, MIN(q.id)
        """
    )
    fun observeTopicStats(): Flow<List<TopicStatsRow>>
}

data class QuestionOwner(
    val id: String,
    @androidx.room.ColumnInfo(name = "deck_id") val deckId: String,
)

@Dao
interface StatsDao {
    @Query("SELECT * FROM question_stats WHERE question_id = :id")
    suspend fun get(id: String): QuestionStatsEntity?

    @Upsert
    suspend fun upsert(stats: QuestionStatsEntity)

    @Query("SELECT * FROM question_stats")
    suspend fun all(): List<QuestionStatsEntity>
}

@Dao
interface LockedAppDao {
    @Query("SELECT * FROM locked_apps ORDER BY added_at")
    fun observeAll(): Flow<List<LockedAppEntity>>

    @Query("SELECT * FROM locked_apps")
    suspend fun all(): List<LockedAppEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(app: LockedAppEntity)

    @Query("DELETE FROM locked_apps WHERE package_name = :packageName")
    suspend fun delete(packageName: String)

    @Query("DELETE FROM locked_apps WHERE package_name IN (:packages)")
    suspend fun deleteAll(packages: List<String>)
}

data class DayResult(val finishedAt: Long, val status: String)

@Dao
interface SessionDao {
    @Insert
    suspend fun insert(session: QuizSessionEntity): Long

    @Insert
    suspend fun insertItems(items: List<SessionItemEntity>)

    @Query("SELECT * FROM quiz_sessions WHERE status = 'OPEN' ORDER BY id DESC LIMIT 1")
    suspend fun open(): QuizSessionEntity?

    @Query("SELECT * FROM quiz_sessions WHERE status = 'OPEN' ORDER BY id DESC LIMIT 1")
    fun observeOpen(): Flow<QuizSessionEntity?>

    @Query("SELECT * FROM quiz_sessions WHERE id = :id")
    suspend fun get(id: Long): QuizSessionEntity?

    @Query("SELECT * FROM session_items WHERE session_id = :sessionId ORDER BY position")
    suspend fun items(sessionId: Long): List<SessionItemEntity>

    @Query("UPDATE session_items SET chosen_index = :chosen WHERE session_id = :sessionId AND position = :position AND chosen_index IS NULL")
    suspend fun answer(sessionId: Long, position: Int, chosen: Int): Int

    @Query("UPDATE quiz_sessions SET correct_count = correct_count + :delta WHERE id = :id")
    suspend fun addCorrect(id: Long, delta: Int)

    @Query("UPDATE quiz_sessions SET status = :status, finished_at = :finishedAt WHERE id = :id")
    suspend fun finish(id: Long, status: String, finishedAt: Long)

    @Query("UPDATE quiz_sessions SET purpose = :purpose, target_package = :target, pending_change = :change WHERE id = :id")
    suspend fun retarget(id: Long, purpose: String, target: String?, change: String?)

    @Query("DELETE FROM quiz_sessions WHERE id = :id")
    suspend fun delete(id: Long)

    /** Question ids used by the last [limit] finished quizzes. */
    @Query(
        """
        SELECT DISTINCT question_id FROM session_items WHERE session_id IN (
          SELECT id FROM quiz_sessions WHERE status != 'OPEN'
          ORDER BY finished_at DESC, id DESC LIMIT :limit
        )
        """
    )
    suspend fun recentQuestionIds(limit: Int): List<String>

    @Query("SELECT finished_at AS finishedAt, status FROM quiz_sessions WHERE status != 'OPEN' AND finished_at IS NOT NULL ORDER BY finished_at DESC")
    fun observeResults(): Flow<List<DayResult>>

    @Query("SELECT DISTINCT s.id FROM quiz_sessions s JOIN session_items i ON i.session_id = s.id JOIN questions q ON q.id = i.question_id WHERE s.status = 'OPEN' AND q.deck_id = :deckId")
    suspend fun openSessionsUsingDeck(deckId: String): List<Long>
}

@Dao
interface GrantDao {
    @Query("SELECT * FROM grants")
    fun observeAll(): Flow<List<GrantEntity>>

    @Query("SELECT * FROM grants")
    suspend fun all(): List<GrantEntity>

    @Upsert
    suspend fun upsert(grant: GrantEntity)

    @Query("DELETE FROM grants WHERE boot_count != :bootCount OR expires_elapsed <= :nowElapsed")
    suspend fun deleteExpired(bootCount: Int, nowElapsed: Long)
}
