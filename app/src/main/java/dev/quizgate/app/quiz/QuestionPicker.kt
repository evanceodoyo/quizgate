package dev.quizgate.app.quiz

import kotlin.random.Random

/** A question that could be picked, with its stats. */
data class Candidate(
    val id: String,
    val categoryId: String,
    val difficulty: Int,
    val active: Boolean = true,
    /** Null when the question has never been answered. */
    val lastCorrect: Boolean? = null,
    val lastSeenAt: Long? = null,
) {
    val seen: Boolean get() = lastSeenAt != null
}

data class PickRequest(
    /** Null means Mixed. */
    val categoryId: String?,
    /** Enabled categories, in display order. */
    val enabledCategories: List<String>,
    val difficulties: Set<Int>,
    val count: Int,
    /** Only questions whose latest answer was wrong. */
    val mistakesOnly: Boolean = false,
)

data class PickedQuestion(val id: String, val optionOrder: List<Int>)

/** Chooses the questions for one quiz, following the rules in the spec's "Choosing questions". */
class QuestionPicker(private val random: Random) {

    fun pick(candidates: List<Candidate>, recentIds: Set<String>, request: PickRequest): List<PickedQuestion> {
        val count = request.count
        // 1. Active questions in the chosen category (or every enabled one), at enabled difficulties.
        val categories = request.categoryId?.let { listOf(it) } ?: request.enabledCategories
        val categorySet = categories.toSet()
        val pool = candidates.filter {
            it.active && it.categoryId in categorySet && it.difficulty in request.difficulties &&
                (!request.mistakesOnly || it.lastCorrect == false)
        }

        // 2. Remove questions used in the last finished quizzes, unless too few would remain.
        val fresh = pool.filter { it.id !in recentIds }
        val usable = if (fresh.size >= count) fresh else pool

        // 3. Up to 2 questions whose latest answer was wrong, oldest first.
        val retry = usable
            .filter { it.lastCorrect == false }
            .sortedWith(compareBy<Candidate> { it.lastSeenAt ?: 0L }.thenBy { it.id })
            .take(minOf(QuizEngine.MAX_RETRY_WRONG, count))
        val retryIds = retry.map { it.id }.toSet()
        val rest = usable.filter { it.id !in retryIds }
        val need = count - retry.size

        // 4. Never-seen questions at random, then the ones seen longest ago.
        fun ordered(list: List<Candidate>): List<Candidate> {
            val never = list.filter { !it.seen }.shuffled(random)
            val seen = list.filter { it.seen }
                .sortedWith(compareBy<Candidate> { it.lastSeenAt }.thenBy { it.id })
            return never + seen
        }

        val fill: List<Candidate> = if (request.categoryId == null) {
            // 5. For Mixed, take step 4's questions from the categories in turn, from a random start.
            val queues = categories
                .map { cat -> ArrayDeque(ordered(rest.filter { it.categoryId == cat })) }
                .filter { it.isNotEmpty() }
            val out = ArrayList<Candidate>(need)
            if (queues.isNotEmpty()) {
                var i = random.nextInt(queues.size)
                while (out.size < need && queues.any { it.isNotEmpty() }) {
                    val q = queues[i % queues.size]
                    if (q.isNotEmpty()) out += q.removeFirst()
                    i++
                }
            }
            out
        } else {
            ordered(rest).take(need)
        }

        // 6. Shuffle the chosen questions and each question's four options.
        return (retry + fill)
            .shuffled(random)
            .map { PickedQuestion(it.id, (0..3).toList().shuffled(random)) }
    }
}
