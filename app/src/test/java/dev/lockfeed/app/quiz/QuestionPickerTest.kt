package dev.lockfeed.app.quiz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QuestionPickerTest {
    private fun pool(cat: String, n: Int, difficulty: Int = 1) =
        (1..n).map { Candidate("$cat.$it", cat, difficulty) }

    private fun req(count: Int = 5, category: String? = null, cats: List<String> = listOf("a"), diffs: Set<Int> = setOf(1, 2, 3)) =
        PickRequest(category, cats, diffs, count)

    @Test
    fun picksRequestedCountWithoutDuplicates() {
        val picked = QuestionPicker(Random(1)).pick(pool("a", 20), emptySet(), req())
        assertEquals(5, picked.size)
        assertEquals(5, picked.map { it.id }.toSet().size)
    }

    @Test
    fun step1_onlyActiveQuestionsInCategoryAtEnabledDifficulties() {
        val candidates = pool("a", 5, 1) + pool("b", 5, 1) +
            listOf(Candidate("a.hard", "a", 3), Candidate("a.off", "a", 1, active = false))
        repeat(20) { seed ->
            val ids = QuestionPicker(Random(seed)).pick(candidates, emptySet(), req(count = 5, category = "a", cats = listOf("a", "b"), diffs = setOf(1)))
                .map { it.id }
            assertTrue(ids.all { it.startsWith("a.") && it != "a.hard" && it != "a.off" })
            assertEquals(5, ids.size)
        }
    }

    @Test
    fun step1_mixedUsesEveryEnabledCategoryOnly() {
        val candidates = pool("a", 10) + pool("b", 10) + pool("c", 10)
        val ids = QuestionPicker(Random(3)).pick(candidates, emptySet(), req(count = 10, cats = listOf("a", "b"))).map { it.id }
        assertTrue(ids.none { it.startsWith("c.") })
    }

    @Test
    fun step2_skipsRecentQuestions() {
        val candidates = pool("a", 10)
        val recent = (1..5).map { "a.$it" }.toSet()
        repeat(20) { seed ->
            val ids = QuestionPicker(Random(seed)).pick(candidates, recent, req()).map { it.id }
            assertTrue(ids.none { it in recent })
        }
    }

    @Test
    fun step2_keepsRecentQuestionsWhenTooFewWouldRemain() {
        val candidates = pool("a", 7)
        val recent = (1..5).map { "a.$it" }.toSet()
        val ids = QuestionPicker(Random(1)).pick(candidates, recent, req()).map { it.id }
        assertEquals(5, ids.size)
    }

    @Test
    fun step3_takesUpToTwoWrongAnswersOldestFirst() {
        val wrong = listOf(
            Candidate("w.new", "a", 1, lastCorrect = false, lastSeenAt = 300),
            Candidate("w.old", "a", 1, lastCorrect = false, lastSeenAt = 100),
            Candidate("w.mid", "a", 1, lastCorrect = false, lastSeenAt = 200),
        )
        repeat(20) { seed ->
            val ids = QuestionPicker(Random(seed)).pick(pool("a", 20) + wrong, emptySet(), req()).map { it.id }
            assertTrue("w.old" in ids)
            assertTrue("w.mid" in ids)
            assertFalse("w.new" in ids)
        }
    }

    @Test
    fun step4_neverSeenBeforeSeenThenOldestSeen() {
        val seen = (1..10).map { Candidate("s.$it", "a", 1, lastCorrect = true, lastSeenAt = it * 10L) }
        val never = pool("a", 3)
        val ids = QuestionPicker(Random(5)).pick(seen + never, emptySet(), req()).map { it.id }.toSet()
        assertEquals(setOf("a.1", "a.2", "a.3", "s.1", "s.2"), ids)
    }

    @Test
    fun step4_neverSeenAreChosenAtRandom() {
        val choices = (0 until 30).map { seed ->
            QuestionPicker(Random(seed)).pick(pool("a", 50), emptySet(), req()).map { it.id }.toSet()
        }.toSet()
        assertTrue(choices.size > 20)
    }

    @Test
    fun step5_mixedTakesCategoriesInTurn() {
        val candidates = pool("a", 10) + pool("b", 10) + pool("c", 10)
        repeat(20) { seed ->
            val ids = QuestionPicker(Random(seed)).pick(candidates, emptySet(), req(count = 6, cats = listOf("a", "b", "c"))).map { it.id }
            val perCat = ids.groupingBy { it.substringBefore('.') }.eachCount()
            assertEquals(mapOf("a" to 2, "b" to 2, "c" to 2), perCat)
        }
    }

    @Test
    fun step5_mixedStartsAtARandomCategory() {
        val candidates = pool("a", 10) + pool("b", 10) + pool("c", 10)
        val extras = (0 until 30).map { seed ->
            QuestionPicker(Random(seed)).pick(candidates, emptySet(), req(count = 4, cats = listOf("a", "b", "c")))
                .groupingBy { it.id.substringBefore('.') }.eachCount().filterValues { it == 2 }.keys.single()
        }.toSet()
        assertEquals(setOf("a", "b", "c"), extras)
    }

    @Test
    fun step5_mixedSkipsExhaustedCategories() {
        val candidates = pool("a", 1) + pool("b", 10)
        val ids = QuestionPicker(Random(2)).pick(candidates, emptySet(), req(count = 5, cats = listOf("a", "b"))).map { it.id }
        assertEquals(5, ids.size)
        assertTrue("a.1" in ids)
    }

    @Test
    fun step6_shufflesQuestionsAndOptions() {
        val orders = (0 until 30).map { seed ->
            QuestionPicker(Random(seed)).pick(pool("a", 5), emptySet(), req())
        }
        orders.flatten().forEach { assertEquals(listOf(0, 1, 2, 3), it.optionOrder.sorted()) }
        assertTrue(orders.map { p -> p.map { it.id } }.toSet().size > 1)
        assertTrue(orders.flatten().map { it.optionOrder }.toSet().size > 1)
    }

    @Test
    fun sameSeedGivesSameQuiz() {
        val a = QuestionPicker(Random(42)).pick(pool("a", 30), emptySet(), req())
        val b = QuestionPicker(Random(42)).pick(pool("a", 30), emptySet(), req())
        assertEquals(a, b)
    }
}
