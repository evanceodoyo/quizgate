package dev.lockfeed.app.quiz

import java.time.LocalDate
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizEngineTest {
    @Test
    fun passMarkIsSixtyPercentRoundedUpToAll() {
        assertEquals(2..3, QuizEngine.passMarkRange(3))
        assertEquals(3..5, QuizEngine.passMarkRange(5))
        assertEquals(6..10, QuizEngine.passMarkRange(10))
    }

    @Test
    fun passesWhenCorrectCountReachesPassMark() {
        assertTrue(QuizEngine.isPassed(4, 4))
        assertTrue(QuizEngine.isPassed(5, 4))
        assertFalse(QuizEngine.isPassed(3, 4))
    }

    @Test
    fun defaultsMatchSpec() {
        val d = QuizSettings()
        assertEquals(5, d.questionCount)
        assertEquals(4, d.passMark)
        assertEquals(15, d.unlockMinutes)
        assertEquals(2, d.cooldownMinutes)
        assertEquals(setOf(1, 2, 3), d.difficulties)
    }

    @Test
    fun planUsesClockAndRandomSource() {
        val engine = QuizEngine(Random(7)) { 1234L }
        val candidates = (1..10).map { Candidate("q$it", "a", 1) }
        val plan = engine.plan(candidates, emptySet(), PickRequest(null, listOf("a"), setOf(1), 5))!!
        assertEquals(1234L, plan.startedAt)
        assertEquals(listOf(0, 1, 2, 3, 4), plan.items.map { it.position })
        assertNull(engine.plan(candidates.take(3), emptySet(), PickRequest(null, listOf("a"), setOf(1), 5)))
    }

    @Test
    fun validateRefusesTooFewQuestionsAndSaysWhy() {
        val msg = QuizEngine.validate(QuizSettings(questionCount = 10, passMark = 8), mapOf("C language" to 50, "Tiny" to 7))
        assertNotNull(msg)
        assertTrue(msg!!.contains("Tiny"))
        assertNull(QuizEngine.validate(QuizSettings(), mapOf("C language" to 50)))
        assertNotNull(QuizEngine.validate(QuizSettings(questionCount = 5, passMark = 2), mapOf("C" to 50)))
        assertNotNull(QuizEngine.validate(QuizSettings(unlockMinutes = 20), mapOf("C" to 50)))
        assertNotNull(QuizEngine.validate(QuizSettings(), emptyMap()))
    }

    @Test
    fun looserChangesNeedAQuiz() {
        val base = QuizSettings()
        assertTrue(QuizEngine.needsQuiz(base, base.copy(unlockMinutes = 30)))
        assertTrue(QuizEngine.needsQuiz(base, base.copy(cooldownMinutes = 1)))
        assertTrue(QuizEngine.needsQuiz(base, base.copy(questionCount = 3, passMark = 3)))
        assertTrue(QuizEngine.needsQuiz(base, base.copy(passMark = 3)))
        assertTrue(QuizEngine.needsQuiz(base, base.copy(difficulties = setOf(1, 2))))
    }

    @Test
    fun stricterChangesAreFree() {
        val base = QuizSettings()
        assertFalse(QuizEngine.needsQuiz(base, base.copy(unlockMinutes = 5)))
        assertFalse(QuizEngine.needsQuiz(base, base.copy(cooldownMinutes = 10)))
        assertFalse(QuizEngine.needsQuiz(base, base.copy(questionCount = 10, passMark = 8)))
        assertFalse(QuizEngine.needsQuiz(base, base.copy(passMark = 5)))
        assertFalse(QuizEngine.needsQuiz(base, base.copy(difficulties = setOf(2, 3))))
    }

    @Test
    fun difficultyRules() {
        // Turning off a harder difficulty while an easier one stays on.
        assertTrue(QuizEngine.difficultyLoosened(setOf(1, 3), setOf(1)))
        // Turning off the easiest is stricter.
        assertFalse(QuizEngine.difficultyLoosened(setOf(1, 2, 3), setOf(2, 3)))
        // Turning on a harder one is free; turning on an easier one below an enabled one is looser.
        assertFalse(QuizEngine.difficultyLoosened(setOf(1), setOf(1, 3)))
        assertTrue(QuizEngine.difficultyLoosened(setOf(3), setOf(1, 3)))
    }

    @Test
    fun normalizeClampsPassMark() {
        assertEquals(3, QuizEngine.normalize(QuizSettings(questionCount = 3, passMark = 4)).passMark)
        assertEquals(6, QuizEngine.normalize(QuizSettings(questionCount = 10, passMark = 4)).passMark)
    }

    @Test
    fun streakCountsConsecutiveDays() {
        val today = LocalDate.of(2026, 12, 22)
        assertEquals(0, QuizEngine.streak(emptySet(), today))
        assertEquals(3, QuizEngine.streak(setOf(today, today.minusDays(1), today.minusDays(2), today.minusDays(4)), today))
        // A streak isn't broken until today ends.
        assertEquals(2, QuizEngine.streak(setOf(today.minusDays(1), today.minusDays(2)), today))
        assertEquals(0, QuizEngine.streak(setOf(today.minusDays(2)), today))
    }

    @Test
    fun pendingChangeRoundTrips() {
        val changes = listOf(
            PendingChange.RemoveLock("com.x", "X"),
            PendingChange.ProtectionOff,
            PendingChange.UpdateSettings.of(QuizSettings(unlockMinutes = 30)),
            PendingChange.ImportDeck("/p", "Deck"),
        )
        changes.forEach { assertEquals(it, PendingChange.decode(PendingChange.encode(it))) }
    }
}
