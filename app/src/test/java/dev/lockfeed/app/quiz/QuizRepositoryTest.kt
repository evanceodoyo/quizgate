package dev.lockfeed.app.quiz

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lockfeed.app.FakeClock
import dev.lockfeed.app.TestSupport
import dev.lockfeed.app.data.GrantEntity
import dev.lockfeed.app.data.QuizSessionEntity
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuizRepositoryTest {
    private val db = TestSupport.db()
    private val settings = TestSupport.settings()
    private val clock = FakeClock()
    private val applied = mutableListOf<PendingChange>()
    private val granted = mutableListOf<GrantEntity>()
    private val repo = QuizRepository(
        db, settings, clock, QuizEngine(Random(11)) { clock.wall },
        changeApplier = { applied += it },
        grantListener = { granted += it },
    )

    @Before
    fun load() = runBlocking { TestSupport.loader(db).loadBundled(); Unit }

    @After
    fun close() = db.close()

    private fun started(r: StartResult) = (r as StartResult.Started).quiz

    /** Answers every remaining question, getting [right] of them right in total. */
    private suspend fun finish(quiz: QuizView, right: Int): QuizView {
        var q = quiz
        var correctSoFar = q.correctCount
        for (item in q.items.filter { !it.answered }) {
            val pick = if (correctSoFar < right) item.correctDisplay.also { correctSoFar++ } else (item.correctDisplay + 1) % 4
            q = repo.answer(q.session.id, item.position, pick).quiz
        }
        return q
    }

    @Test
    fun wholeQuizIsSavedBeforeTheFirstQuestion() = runBlocking {
        val quiz = started(repo.start(QuizPurpose.Unlock("com.app"), null))
        val items = db.sessions().items(quiz.session.id)
        assertEquals(5, items.size)
        items.forEach {
            assertEquals(listOf(0, 1, 2, 3), it.optionOrder.split(',').map(String::toInt).sorted())
            assertNull(it.chosenIndex)
        }
        assertEquals(QuizSessionEntity.OPEN, quiz.session.status)
        assertEquals(clock.wall, quiz.session.startedAt)
    }

    @Test
    fun answerIsSavedAtOnceAndCannotChange() = runBlocking {
        val quiz = started(repo.start(QuizPurpose.Unlock("com.app"), null))
        val first = quiz.items[0]
        repo.answer(quiz.session.id, 0, first.correctDisplay)
        val again = repo.answer(quiz.session.id, 0, (first.correctDisplay + 1) % 4).quiz
        assertEquals(first.correctDisplay, again.items[0].chosenDisplay)
        assertEquals(1, again.correctCount)
        val stats = db.stats().get(first.question.id)!!
        assertEquals(1, stats.timesSeen)
        assertEquals(1, stats.timesCorrect)
        assertTrue(stats.lastCorrect)
    }

    @Test
    fun leavingAndOpeningAnotherAppResumesSameQuestionWithNewTarget() = runBlocking {
        val quiz = started(repo.start(QuizPurpose.Unlock("com.a"), "history"))
        repo.answer(quiz.session.id, 0, quiz.items[0].correctDisplay)
        repo.answer(quiz.session.id, 1, quiz.items[1].correctDisplay)

        val resumed = repo.start(QuizPurpose.Unlock("com.b"), "space") as StartResult.Started
        assertTrue(resumed.resumed)
        assertEquals(quiz.session.id, resumed.quiz.session.id)
        assertEquals(2, resumed.quiz.firstUnanswered)
        assertEquals(quiz.items.map { it.question.id to it.options }, resumed.quiz.items.map { it.question.id to it.options })
        assertEquals(QuizPurpose.Unlock("com.b"), resumed.quiz.purpose)

        val done = finish(resumed.quiz, right = 5)
        assertTrue(done.passed)
        assertEquals(listOf("com.b"), granted.map { it.packageName })
        assertEquals(listOf("com.b"), db.grants().all().map { it.packageName })
    }

    @Test
    fun fourOfFivePassesAndUnlocksOnlyThatApp() = runBlocking {
        val quiz = finish(started(repo.start(QuizPurpose.Unlock("com.app"), null)), right = 4)
        assertTrue(quiz.passed)
        assertEquals(4, quiz.session.correctCount)
        val grants = db.grants().all()
        assertEquals(listOf("com.app"), grants.map { it.packageName })
        assertEquals(clock.elapsed + 15 * 60_000L, grants.single().expiresElapsed)
        assertEquals(clock.boot, grants.single().bootCount)
        assertEquals(GrantEntity.QUIZ, grants.single().kind)
        assertEquals(grants, granted)
        assertEquals(0L, repo.cooldownRemaining(settings.current()))
    }

    @Test
    fun threeOfFiveFailsAndStartsCooldown() = runBlocking {
        val quiz = finish(started(repo.start(QuizPurpose.Unlock("com.app"), null)), right = 3)
        assertFalse(quiz.passed)
        assertEquals(QuizSessionEntity.FAILED, quiz.session.status)
        assertTrue(db.grants().all().isEmpty())
        assertEquals(2 * 60_000L, repo.cooldownRemaining(settings.current()))

        val blocked = repo.start(QuizPurpose.Unlock("com.app"), null)
        assertTrue(blocked is StartResult.InCooldown)
        // Cooldown applies to every quiz, settings changes included.
        assertTrue(repo.start(QuizPurpose.Change(PendingChange.ProtectionOff), null) is StartResult.InCooldown)

        clock.advance(2 * 60_000L)
        assertTrue(repo.start(QuizPurpose.Unlock("com.app"), null) is StartResult.Started)
    }

    @Test
    fun rebootEndsCooldownAndClockChangesDoNotMatter() = runBlocking {
        finish(started(repo.start(QuizPurpose.Unlock("com.app"), null)), right = 0)
        clock.wall -= 3_600_000 // moving the wall clock changes nothing
        assertTrue(repo.cooldownRemaining(settings.current()) > 0)
        clock.boot += 1
        clock.elapsed = 5_000
        assertEquals(0L, repo.cooldownRemaining(settings.current()))
    }

    @Test
    fun passedChangeQuizAppliesPendingChange() = runBlocking {
        val change = PendingChange.RemoveLock("com.app", "App")
        val quiz = finish(started(repo.start(QuizPurpose.Change(change), null)), right = 5)
        assertTrue(quiz.passed)
        assertEquals(listOf<PendingChange>(change), applied)
        assertTrue(db.grants().all().isEmpty())
    }

    @Test
    fun failedChangeQuizAppliesNothing() = runBlocking {
        finish(started(repo.start(QuizPurpose.Change(PendingChange.ProtectionOff), null)), right = 1)
        assertTrue(applied.isEmpty())
    }

    @Test
    fun recentQuestionsAreAvoided() = runBlocking {
        val first = finish(started(repo.start(QuizPurpose.Unlock("x"), "history")), right = 5)
        val second = started(repo.start(QuizPurpose.Unlock("x"), "history"))
        assertTrue(first.items.map { it.question.id }.intersect(second.items.map { it.question.id }.toSet()).isEmpty())
    }

    @Test
    fun wrongAnswersComeBack() = runBlocking {
        val first = finish(started(repo.start(QuizPurpose.Unlock("x"), "history")), right = 4)
        clock.advance(1000)
        val missed = first.items.single { !it.correct }.question.id
        // Three more finished quizzes push it out of the "recent" window.
        repeat(3) { finish(started(repo.start(QuizPurpose.Unlock("x"), "history")), right = 5); clock.advance(1000) }
        val next = started(repo.start(QuizPurpose.Unlock("x"), "history"))
        assertTrue(missed in next.items.map { it.question.id })
    }

    @Test
    fun emergencyUnlockOncePerDayEvenInCooldown() = runBlocking {
        finish(started(repo.start(QuizPurpose.Unlock("com.app"), null)), right = 0)
        assertTrue(repo.emergencyAvailable(settings.current()))
        assertTrue(repo.emergencyUnlock("com.app"))
        val grant = db.grants().all().single()
        assertEquals(GrantEntity.EMERGENCY, grant.kind)
        assertEquals(clock.elapsed + 5 * 60_000L, grant.expiresElapsed)
        assertFalse(repo.emergencyUnlock("com.other"))
        clock.date = clock.date.plusDays(1)
        assertTrue(repo.emergencyUnlock("com.other"))
    }

    @Test
    fun categoryQuizOnlyUsesThatCategory() = runBlocking {
        val quiz = started(repo.start(QuizPurpose.Unlock("x"), "space"))
        assertTrue(quiz.items.all { it.question.categoryId == "space" })
        assertNotNull(quiz.session.categoryId)
    }

    @Test
    fun usesCurrentSettings() = runBlocking {
        settings.setQuizSettings(QuizSettings(questionCount = 10, passMark = 7, difficulties = setOf(3)))
        val quiz = started(repo.start(QuizPurpose.Unlock("x"), null))
        assertEquals(10, quiz.items.size)
        assertEquals(7, quiz.session.passMark)
        assertTrue(quiz.items.all { it.question.difficulty == 3 })
    }
}
