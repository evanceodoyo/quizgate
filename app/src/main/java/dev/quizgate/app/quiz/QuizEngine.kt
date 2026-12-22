package dev.quizgate.app.quiz

import java.time.LocalDate
import kotlin.random.Random

/** Quiz settings held in DataStore. */
data class QuizSettings(
    val questionCount: Int = 5,
    val passMark: Int = 4,
    val unlockMinutes: Int = 15,
    val cooldownMinutes: Int = 2,
    val difficulties: Set<Int> = setOf(1, 2, 3),
)

/** One question of a planned quiz: its id and the shuffled order of its stored option indexes. */
data class PlannedItem(val position: Int, val questionId: String, val optionOrder: List<Int>)

data class QuizPlan(val startedAt: Long, val items: List<PlannedItem>)

/**
 * The rules of the quiz. Plain Kotlin with no Android imports: the random source and clock are
 * parameters so tests are repeatable.
 */
class QuizEngine(
    private val random: Random,
    private val clock: () -> Long,
) {
    private val picker = QuestionPicker(random)

    /**
     * Plans a quiz. Returns null when the pool cannot fill [count] questions, which settings
     * validation is meant to prevent.
     */
    fun plan(
        candidates: List<Candidate>,
        recentIds: Set<String>,
        request: PickRequest,
    ): QuizPlan? {
        val picked = picker.pick(candidates, recentIds, request)
        if (picked.size < request.count) return null
        return QuizPlan(
            startedAt = clock(),
            items = picked.mapIndexed { i, p -> PlannedItem(i, p.id, p.optionOrder) },
        )
    }

    fun now(): Long = clock()

    companion object {
        val QUESTION_COUNTS = listOf(3, 5, 10)
        val UNLOCK_MINUTES = listOf(5, 10, 15, 30, 60)
        val COOLDOWN_MINUTES = listOf(0, 1, 2, 5, 10)
        const val EMERGENCY_MINUTES = 5
        const val RECENT_QUIZZES = 3
        const val MAX_RETRY_WRONG = 2
        const val PRACTICE_COUNT = 5

        /** Named levels of strictness. Anything else is Custom. */
        val PRESETS: List<Pair<String, QuizSettings>> = listOf(
            "Gentle" to QuizSettings(questionCount = 3, passMark = 2, unlockMinutes = 30, cooldownMinutes = 0, difficulties = setOf(1, 2)),
            "Balanced" to QuizSettings(),
            "Strict" to QuizSettings(questionCount = 10, passMark = 8, unlockMinutes = 10, cooldownMinutes = 5, difficulties = setOf(2, 3)),
        )

        fun presetName(s: QuizSettings): String? = PRESETS.firstOrNull { it.second == s }?.first

        /** One line describing [s], for the strictness picker. */
        fun describe(s: QuizSettings): String {
            val cool = if (s.cooldownMinutes == 0) "no wait" else "${s.cooldownMinutes} min wait"
            return "${s.passMark} of ${s.questionCount} to pass · ${s.unlockMinutes} min unlock · $cool"
        }

        /** Lowest allowed pass mark: 60% of the count, rounded up. */
        fun minPassMark(count: Int): Int = (count * 3 + 4) / 5

        fun passMarkRange(count: Int): IntRange = minPassMark(count)..count

        fun isPassed(correct: Int, passMark: Int): Boolean = correct >= passMark

        /** Keeps the pass mark inside the range allowed for the question count. */
        fun normalize(s: QuizSettings): QuizSettings =
            s.copy(passMark = s.passMark.coerceIn(passMarkRange(s.questionCount)))

        /**
         * Returns why [s] can't be saved, or null if it can. [questionsPerEnabledCategory] maps
         * each enabled category's name to its active questions at the enabled difficulties.
         */
        fun validate(s: QuizSettings, questionsPerEnabledCategory: Map<String, Int>): String? {
            if (s.questionCount !in QUESTION_COUNTS) return "Quiz length must be 3, 5 or 10."
            if (s.passMark !in passMarkRange(s.questionCount)) {
                return "The pass mark must be from ${minPassMark(s.questionCount)} to ${s.questionCount}."
            }
            if (s.unlockMinutes !in UNLOCK_MINUTES) return "Unlock length must be one of $UNLOCK_MINUTES minutes."
            if (s.cooldownMinutes !in COOLDOWN_MINUTES) return "Cooldown must be one of $COOLDOWN_MINUTES minutes."
            if (s.difficulties.isEmpty()) return "Keep at least one difficulty on."
            if (s.difficulties.any { it !in 1..3 }) return "Difficulties are 1, 2 and 3."
            if (questionsPerEnabledCategory.isEmpty()) return "Keep at least one category on."
            val short = questionsPerEnabledCategory.entries.firstOrNull { it.value < s.questionCount }
            if (short != null) {
                return "${short.key} has only ${short.value} questions at the chosen difficulties, " +
                    "fewer than the quiz length of ${s.questionCount}."
            }
            return null
        }

        /**
         * True when going from [old] to [new] makes the rules looser, which needs a passed quiz.
         * Making them stricter is free.
         */
        fun needsQuiz(old: QuizSettings, new: QuizSettings): Boolean =
            new.unlockMinutes > old.unlockMinutes ||
                new.cooldownMinutes < old.cooldownMinutes ||
                new.questionCount < old.questionCount ||
                new.passMark < old.passMark ||
                difficultyLoosened(old.difficulties, new.difficulties)

        /**
         * Turning off a harder difficulty while an easier one stays on, or turning on an easier
         * difficulty below one that is already on, makes the quiz easier.
         */
        fun difficultyLoosened(old: Set<Int>, new: Set<Int>): Boolean {
            val removed = old - new
            val added = new - old
            val removedHarder = removed.any { r -> new.any { it < r } }
            val addedEasier = added.any { a -> old.any { it > a } }
            return removedHarder || addedEasier
        }

        /** Consecutive calendar days, ending today or yesterday, with at least one passed quiz. */
        fun streak(passDays: Set<LocalDate>, today: LocalDate): Int {
            var day = if (today in passDays) today else today.minusDays(1)
            var count = 0
            while (day in passDays) {
                count++
                day = day.minusDays(1)
            }
            return count
        }
    }
}
