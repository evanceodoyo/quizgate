package dev.quizgate.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.quizgate.app.TestSupport
import dev.quizgate.app.quiz.PendingChange
import dev.quizgate.app.quiz.QuizSettings
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RulesRepositoryTest {
    private val db = TestSupport.db()
    private val settings = TestSupport.settings()
    private val pending = File(Files.createTempDirectory("imp").toFile(), "pending.json")
    private val rules = RulesRepository(db, settings, DeckImporter(db), pending)

    @Before
    fun load() = runBlocking {
        TestSupport.loader(db).loadBundled()
        settings.setOnboardingDone()
        Unit
    }

    @After
    fun close() = db.close()

    @Test
    fun addingAndRemovingLocksAreFree() = runBlocking {
        settings.setOnboardingDone()
        assertEquals(ChangeOutcome.Applied, rules.addLock("com.app"))
        assertEquals(listOf("com.app"), db.lockedApps().all().map { it.packageName })
        assertEquals(ChangeOutcome.Applied, rules.removeLock("com.app", "App"))
        assertTrue(db.lockedApps().all().isEmpty())
    }

    @Test
    fun protectionOffNeedsQuizOnIsFree() = runBlocking {
        assertEquals(ChangeOutcome.NeedsQuiz(PendingChange.ProtectionOff), rules.setProtection(false))
        assertTrue(settings.current().protectionOn)
        settings.setProtectionOn(false)
        assertEquals(ChangeOutcome.Applied, rules.setProtection(true))
        assertTrue(settings.current().protectionOn)
    }

    @Test
    fun stricterSettingsApplyAtOnceLooserNeedAQuiz() = runBlocking {
        val stricter = QuizSettings(questionCount = 10, passMark = 9, unlockMinutes = 5, cooldownMinutes = 10)
        assertEquals(ChangeOutcome.Applied, rules.updateQuizSettings(stricter))
        assertEquals(stricter, settings.current().quiz)

        val looser = stricter.copy(unlockMinutes = 60)
        assertTrue(rules.updateQuizSettings(looser) is ChangeOutcome.NeedsQuiz)
        assertEquals(stricter, settings.current().quiz)
    }

    @Test
    fun settingsRefusedWhenACategoryHasTooFewQuestions() = runBlocking {
        // Hard questions only: each bundled category has 10, so a 10-question quiz is fine...
        assertEquals(ChangeOutcome.Applied, rules.updateQuizSettings(QuizSettings(questionCount = 10, passMark = 8, difficulties = setOf(3))))
        // ...but a small imported category would be too small.
        val small = (1..10).map {
            DeckQuestion("tiny.$it", "T", 1, "Q$it?", options = listOf("a", "b", "c", "d"), answer = 0, explanation = "e")
        }
        DeckImporter(db).import(
            kotlinx.serialization.json.Json.encodeToString(DeckFile.serializer(), DeckFile(1, "tiny", 1, DeckCategory("tiny", "Tiny"), small)).toByteArray()
        )
        // Tiny has no hard questions, so a stricter hard-only quiz is refused, and the reason names it.
        val outcome = rules.updateQuizSettings(QuizSettings(questionCount = 10, passMark = 9, difficulties = setOf(3)))
        assertTrue(outcome is ChangeOutcome.Refused)
        assertTrue((outcome as ChangeOutcome.Refused).message.contains("Tiny"))
    }

    @Test
    fun categoriesToggleFreelyButOneMustStayOn() = runBlocking {
        val general = listOf("geography", "africa", "history", "science", "space", "nature-and-human-body", "arts-and-literature")
        general.forEach { assertEquals(ChangeOutcome.Applied, rules.setCategoryEnabled(it, false)) }
        assertTrue(rules.setCategoryEnabled("sport", false) is ChangeOutcome.Refused)
        assertTrue(db.categories().get("sport")!!.enabled)
        assertEquals(ChangeOutcome.Applied, rules.setCategoryEnabled("c", true))
    }

    @Test
    fun importNeedsQuizAndBrokenDeckIsRefused() = runBlocking {
        val questions = (1..10).map {
            DeckQuestion("go.$it", "T", 1, "Q$it?", options = listOf("a", "b", "c", "d"), answer = 1, explanation = "e")
        }
        val good = kotlinx.serialization.json.Json.encodeToString(DeckFile.serializer(), DeckFile(1, "go", 1, DeckCategory("go", "Go"), questions))
        val outcome = rules.requestImport(good.toByteArray())
        assertTrue(outcome is ChangeOutcome.NeedsQuiz)
        assertTrue(pending.exists())
        assertEquals(3300, db.questions().count())

        val bad = good.replace("\"answer\":1", "\"answer\":7")
        val refused = rules.requestImport(bad.toByteArray())
        assertTrue(refused is ChangeOutcome.Refused)
        assertTrue((refused as ChangeOutcome.Refused).message.contains("from 0 to 3"))
        assertFalse(db.decks().get("go") != null)
    }
}
