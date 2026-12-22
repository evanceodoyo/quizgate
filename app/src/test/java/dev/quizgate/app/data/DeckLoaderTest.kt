package dev.quizgate.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.quizgate.app.TestSupport
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeckLoaderTest {
    private val db = TestSupport.db()

    @After
    fun close() = db.close()

    @Test
    fun loadsEightGeneralCategoriesOnAndProgrammingOff() = runBlocking {
        assertEquals(11, TestSupport.loader(db).loadBundled())
        assertEquals(3300, db.questions().count())
        val counts = db.questions().countsByCategory(listOf(1, 2, 3)).associate { it.categoryId to it.count }
        val general = listOf("geography", "africa", "history", "science", "space", "nature-and-human-body", "arts-and-literature", "sport")
        val programming = listOf("c", "dsa", "system-design")
        assertEquals(general.associateWith { 300 } + programming.associateWith { 300 }, counts)
        val categories = db.categories().all()
        assertEquals(general + programming, categories.map { it.id })
        assertEquals(general, categories.filter { it.enabled }.map { it.id })
    }

    @Test
    fun everyGeneralCategoryHasAHundredQuestionsPerDifficulty() = runBlocking {
        TestSupport.loader(db).loadBundled()
        TestSupport.bundledDecks().map(DeckJson::parse).filter { it.category.enabledByDefault }.forEach { deck ->
            assertEquals(deck.deckId, listOf(100, 100, 100), (1..3).map { d -> deck.questions.count { it.difficulty == d } })
            assertEquals(deck.deckId, deck.questions.size, deck.questions.map { it.prompt }.toSet().size)
        }
    }

    @Test
    fun retiredBundledDeckIsRemoved() = runBlocking {
        val old = DeckFile(1, "general-knowledge", 1, DeckCategory("general-knowledge", "General knowledge"),
            (1..10).map { DeckQuestion("gk.$it", "T", 1, "Q$it?", options = listOf("a", "b", "c", "d"), answer = 0, explanation = "e") })
        val loader = TestSupport.loader(db)
        loader.loadDeck(old, DeckEntity.BUNDLED)
        db.stats().upsert(QuestionStatsEntity("gk.1", 1, 1, true, 5))
        loader.loadBundled()
        assertNull(db.decks().get("general-knowledge"))
        assertNull(db.categories().get("general-knowledge"))
        assertNull(db.stats().get("gk.1"))
        assertEquals(3300, db.questions().count())
    }

    @Test
    fun everyBundledQuestionIsWellFormed() {
        TestSupport.bundledDecks().map(DeckJson::parse).forEach { deck ->
            assertEquals(1, deck.formatVersion)
            deck.questions.forEach { q ->
                assertEquals(q.id, 4, q.options.toSet().size)
                assertTrue(q.id, q.answer in 0..3 && q.difficulty in 1..3)
                assertTrue(q.id, q.prompt.isNotBlank() && q.explanation.isNotBlank())
            }
        }
    }

    @Test
    fun loadingTwiceDoesNothingTheSecondTime() = runBlocking {
        val loader = TestSupport.loader(db)
        loader.loadBundled()
        assertEquals(0, loader.loadBundled())
    }

    @Test
    fun newerDeckVersionKeepsStatsAndDeactivatesMissingQuestions() = runBlocking {
        val loader = TestSupport.loader(db)
        loader.loadBundled()
        val stats = QuestionStatsEntity("c.pointers.01", timesSeen = 3, timesCorrect = 2, lastCorrect = true, lastSeenAt = 99)
        db.stats().upsert(stats)

        val v1 = DeckJson.parse(TestSupport.bundledDecks().first { it.contains("\"deckId\": \"c\"") })
        val dropped = v1.questions.last().id
        val v2 = v1.copy(
            deckVersion = v1.deckVersion + 1,
            questions = v1.questions.dropLast(1).map {
                if (it.id == "c.pointers.01") it.copy(explanation = "Updated explanation.") else it
            },
        )
        assertTrue(loader.loadDeck(v2, DeckEntity.BUNDLED))

        assertEquals(stats, db.stats().get("c.pointers.01"))
        assertEquals("Updated explanation.", db.questions().byIds(listOf("c.pointers.01")).single().explanation)
        val gone = db.questions().byIds(listOf(dropped)).single()
        assertFalse(gone.active)
        assertEquals(3299, db.questions().activeCount())
        assertEquals(v2.deckVersion, db.decks().get("c")!!.version)
        // An older version is ignored.
        assertFalse(loader.loadDeck(v1, DeckEntity.BUNDLED))
    }

    @Test
    fun reloadKeepsCategoryEnabledFlag() = runBlocking {
        val loader = TestSupport.loader(db)
        loader.loadBundled()
        db.categories().setEnabled("dsa", false)
        val deck = DeckJson.parse(TestSupport.bundledDecks().first { it.contains("\"deckId\": \"dsa\"") })
        loader.loadDeck(deck.copy(deckVersion = 5), DeckEntity.BUNDLED)
        assertFalse(db.categories().get("dsa")!!.enabled)
        assertNotNull(db.decks().get("dsa"))
    }
}
