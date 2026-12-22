package dev.lockfeed.app.quiz

import androidx.room.withTransaction
import dev.lockfeed.app.data.AppDatabase
import dev.lockfeed.app.data.DeckJson
import dev.lockfeed.app.data.GrantEntity
import dev.lockfeed.app.data.QuestionEntity
import dev.lockfeed.app.data.QuestionStatsEntity
import dev.lockfeed.app.data.QuizSessionEntity
import dev.lockfeed.app.data.SessionItemEntity
import dev.lockfeed.app.data.Settings
import dev.lockfeed.app.data.SettingsStore

/** One question of a quiz as shown: options in display order. */
data class QuizItemView(
    val position: Int,
    val question: QuestionEntity,
    /** Options in display order. */
    val options: List<String>,
    /** Display index of the right option. */
    val correctDisplay: Int,
    /** Display index the user chose, or null. */
    val chosenDisplay: Int?,
) {
    val answered get() = chosenDisplay != null
    val correct get() = chosenDisplay == correctDisplay
}

data class QuizView(
    val session: QuizSessionEntity,
    val items: List<QuizItemView>,
) {
    val purpose: QuizPurpose?
        get() = when (session.purpose) {
            QuizSessionEntity.PURPOSE_UNLOCK -> session.targetPackage?.let { QuizPurpose.Unlock(it) }
            else -> session.pendingChange?.let(PendingChange::decode)?.let { QuizPurpose.Change(it) }
        }
    val answeredCount get() = items.count { it.answered }
    val correctCount get() = items.count { it.correct }
    val firstUnanswered: Int? get() = items.firstOrNull { !it.answered }?.position
    val finished get() = session.status != QuizSessionEntity.OPEN
    val passed get() = session.status == QuizSessionEntity.PASSED
}

sealed interface StartResult {
    data class Started(val quiz: QuizView, val resumed: Boolean) : StartResult
    data class InCooldown(val remainingMillis: Long) : StartResult
    data class NotEnoughQuestions(val message: String) : StartResult
}

data class AnswerResult(val quiz: QuizView, val justFinished: Boolean)

/** Applies a passed quiz's pending change. */
fun interface ChangeApplier {
    suspend fun apply(change: PendingChange)
}

/** Called with an unlock as soon as it is granted, before the database flow catches up. */
fun interface GrantListener {
    fun onGrant(grant: GrantEntity)
}

class QuizRepository(
    private val db: AppDatabase,
    private val settingsStore: SettingsStore,
    private val clock: DeviceClock,
    private val engine: QuizEngine,
    private val changeApplier: ChangeApplier,
    private val grantListener: GrantListener = GrantListener { },
) {
    suspend fun open(): QuizView? = db.sessions().open()?.let { load(it) }

    /**
     * Starts a quiz, or resumes the open one. Only one quiz is open at a time: if one is open,
     * it resumes and its target changes to [purpose], so leaving can't buy easier questions.
     */
    suspend fun start(purpose: QuizPurpose, categoryId: String?): StartResult {
        val settings = settingsStore.current()
        val (purposeName, target, change) = encode(purpose)
        val open = db.withTransaction {
            db.sessions().open()?.also { db.sessions().retarget(it.id, purposeName, target, change) }
        }
        if (open != null) return StartResult.Started(load(db.sessions().get(open.id)!!), resumed = true)

        cooldownRemaining(settings).takeIf { it > 0 }?.let { return StartResult.InCooldown(it) }

        val quiz = settings.quiz
        val enabled = db.categories().all().filter { it.enabled }.map { it.id }
        if (categoryId != null && categoryId !in enabled) {
            return StartResult.NotEnoughQuestions("That category is turned off.")
        }
        val candidates = db.questions().pickRows().map {
            Candidate(
                id = it.id,
                categoryId = it.categoryId,
                difficulty = it.difficulty,
                lastCorrect = it.lastCorrect,
                lastSeenAt = it.lastSeenAt,
            )
        }
        val recent = db.sessions().recentQuestionIds(QuizEngine.RECENT_QUIZZES).toSet()
        val plan = engine.plan(
            candidates,
            recent,
            PickRequest(categoryId, enabled, quiz.difficulties, quiz.questionCount),
        ) ?: return StartResult.NotEnoughQuestions(
            "There aren't enough questions for a ${quiz.questionCount}-question quiz at the chosen difficulties."
        )

        // The whole quiz, option order included, is saved before the first question appears.
        val id = db.withTransaction {
            val id = db.sessions().insert(
                QuizSessionEntity(
                    purpose = purposeName,
                    targetPackage = target,
                    pendingChange = change,
                    categoryId = categoryId,
                    questionCount = quiz.questionCount,
                    passMark = quiz.passMark,
                    status = QuizSessionEntity.OPEN,
                    startedAt = plan.startedAt,
                )
            )
            db.sessions().insertItems(
                plan.items.map { SessionItemEntity(id, it.position, it.questionId, it.optionOrder.joinToString(",")) }
            )
            id
        }
        return StartResult.Started(load(db.sessions().get(id)!!), resumed = false)
    }

    /**
     * Saves an answer as soon as it is tapped. An answer can't be changed. Stats update in the
     * same transaction. After the last question the quiz is scored and its effects applied.
     */
    suspend fun answer(sessionId: Long, position: Int, displayIndex: Int): AnswerResult {
        val settings = settingsStore.current()
        var finishedSession: QuizSessionEntity? = null
        var newGrant: GrantEntity? = null
        db.withTransaction {
            val session = db.sessions().get(sessionId) ?: error("No quiz $sessionId")
            if (session.status != QuizSessionEntity.OPEN) return@withTransaction
            val items = db.sessions().items(sessionId)
            val item = items.first { it.position == position }
            if (item.chosenIndex != null) return@withTransaction
            val order = parseOrder(item.optionOrder)
            val chosen = order[displayIndex]
            val question = db.questions().byIds(listOf(item.questionId)).single()
            val correct = chosen == question.answerIndex
            db.sessions().answer(sessionId, position, chosen)
            if (correct) db.sessions().addCorrect(sessionId, 1)

            val now = clock.wallMillis()
            val old = db.stats().get(question.id)
            db.stats().upsert(
                QuestionStatsEntity(
                    questionId = question.id,
                    timesSeen = (old?.timesSeen ?: 0) + 1,
                    timesCorrect = (old?.timesCorrect ?: 0) + if (correct) 1 else 0,
                    lastCorrect = correct,
                    lastSeenAt = now,
                )
            )

            val allAnswered = items.all { it.chosenIndex != null || it.position == position }
            if (allAnswered) {
                val correctCount = session.correctCount + if (correct) 1 else 0
                val passed = QuizEngine.isPassed(correctCount, session.passMark)
                val status = if (passed) QuizSessionEntity.PASSED else QuizSessionEntity.FAILED
                db.sessions().finish(sessionId, status, now)
                if (passed && session.purpose == QuizSessionEntity.PURPOSE_UNLOCK && session.targetPackage != null) {
                    val grant = GrantEntity(
                        packageName = session.targetPackage,
                        kind = GrantEntity.QUIZ,
                        grantedAt = now,
                        expiresElapsed = clock.elapsedMillis() + settings.quiz.unlockMinutes * 60_000L,
                        bootCount = clock.bootCount(),
                    )
                    db.grants().upsert(grant)
                    newGrant = grant
                }
                finishedSession = db.sessions().get(sessionId)
            }
        }

        newGrant?.let { grantListener.onGrant(it) }
        finishedSession?.let { s ->
            if (s.status == QuizSessionEntity.PASSED) {
                if (s.purpose == QuizSessionEntity.PURPOSE_CHANGE) {
                    s.pendingChange?.let(PendingChange::decode)?.let { changeApplier.apply(it) }
                }
            } else if (settings.quiz.cooldownMinutes > 0) {
                settingsStore.setCooldown(
                    clock.elapsedMillis() + settings.quiz.cooldownMinutes * 60_000L,
                    clock.bootCount(),
                )
            }
        }
        return AnswerResult(load(db.sessions().get(sessionId)!!), justFinished = finishedSession != null)
    }

    suspend fun get(sessionId: Long): QuizView? = db.sessions().get(sessionId)?.let { load(it) }

    /** Milliseconds left in the cooldown, or 0. A reboot ends any cooldown. */
    fun cooldownRemaining(settings: Settings): Long {
        val ends = settings.cooldownEndsElapsed ?: return 0
        if (settings.cooldownBootCount != clock.bootCount()) return 0
        return (ends - clock.elapsedMillis()).coerceAtLeast(0)
    }

    fun emergencyAvailable(settings: Settings): Boolean = settings.lastEmergencyDate != clock.today().toString()

    /** One 5-minute emergency unlock per calendar day, across all apps. Works during a cooldown. */
    suspend fun emergencyUnlock(packageName: String): Boolean {
        val settings = settingsStore.current()
        if (!emergencyAvailable(settings)) return false
        settingsStore.setLastEmergencyDate(clock.today().toString())
        val grant = GrantEntity(
            packageName = packageName,
            kind = GrantEntity.EMERGENCY,
            grantedAt = clock.wallMillis(),
            expiresElapsed = clock.elapsedMillis() + QuizEngine.EMERGENCY_MINUTES * 60_000L,
            bootCount = clock.bootCount(),
        )
        db.grants().upsert(grant)
        grantListener.onGrant(grant)
        return true
    }

    private suspend fun load(session: QuizSessionEntity): QuizView {
        val items = db.sessions().items(session.id)
        val questions = db.questions().byIds(items.map { it.questionId }).associateBy { it.id }
        return QuizView(
            session = session,
            items = items.mapNotNull { item ->
                val q = questions[item.questionId] ?: return@mapNotNull null
                val stored = DeckJson.decodeStrings(q.optionsJson)
                val order = parseOrder(item.optionOrder)
                QuizItemView(
                    position = item.position,
                    question = q,
                    options = order.map { stored[it] },
                    correctDisplay = order.indexOf(q.answerIndex),
                    chosenDisplay = item.chosenIndex?.let { order.indexOf(it) },
                )
            },
        )
    }

    private fun encode(purpose: QuizPurpose): Triple<String, String?, String?> = when (purpose) {
        is QuizPurpose.Unlock -> Triple(QuizSessionEntity.PURPOSE_UNLOCK, purpose.packageName, null)
        is QuizPurpose.Change -> Triple(QuizSessionEntity.PURPOSE_CHANGE, null, PendingChange.encode(purpose.change))
    }

    private fun parseOrder(text: String): List<Int> = text.split(',').map { it.trim().toInt() }
}
