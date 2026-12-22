package dev.quizgate.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.quizgate.app.TestSupport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeckImporterTest {
    private val db = TestSupport.db()
    private val importer = DeckImporter(db)

    @Before
    fun load() = runBlocking { TestSupport.loader(db).loadBundled(); Unit }

    @After
    fun close() = db.close()

    private fun question(i: Int, deck: String = "rust") = DeckQuestion(
        id = "$deck.q$i", topic = "Basics", difficulty = 1 + i % 3, prompt = "Question $i?",
        options = listOf("A$i", "B$i", "C$i", "D$i"), answer = i % 4, explanation = "Because.",
    )

    private fun deck(
        questions: List<DeckQuestion> = (1..12).map { question(it) },
        id: String = "rust",
        category: DeckCategory = DeckCategory("rust", "Rust"),
        formatVersion: Int = 1,
    ) = Json.encodeToString(DeckFile.serializer(), DeckFile(formatVersion, id, 1, category, questions)).toByteArray()

    private fun error(bytes: ByteArray) = (runBlocking { importer.validate(bytes) } as DeckImporter.Result.Error).message

    @Test
    fun validDeckImportsAndCreatesCategory() = runBlocking {
        assertTrue(importer.import(deck()) is DeckImporter.Result.Ok)
        assertEquals(3312, db.questions().count())
        assertEquals("Rust", db.categories().get("rust")!!.name)
        assertEquals(DeckEntity.IMPORTED, db.decks().get("rust")!!.origin)
    }

    @Test
    fun smallDeckMayAddToExistingCategory() = runBlocking {
        val bytes = deck(questions = (1..3).map { question(it, "cextra") }, id = "cextra", category = DeckCategory("c", "C language"))
        assertTrue(importer.import(bytes) is DeckImporter.Result.Ok)
        assertEquals(303, db.questions().countsByCategory(listOf(1, 2, 3)).first { it.categoryId == "c" }.count)
    }

    @Test
    fun rejectsLargeFile() = assertTrue(error(ByteArray(DeckImporter.MAX_BYTES)).contains("5 MB"))

    @Test
    fun rejectsBadJson() = assertTrue(error("{ not json".toByteArray()).startsWith("The file is not a valid deck"))

    @Test
    fun rejectsWrongFormatVersion() = assertTrue(error(deck(formatVersion = 2)).contains("formatVersion"))

    @Test
    fun rejectsBundledDeckId() = assertTrue(error(deck(id = "dsa")).contains("bundled"))

    @Test
    fun rejectsRepeatedQuestionId() =
        assertTrue(error(deck(questions = (1..12).map { question(it) } + question(1))).contains("repeated"))

    @Test
    fun rejectsQuestionIdFromAnotherDeck() {
        val stolen = question(99).copy(id = "c.pointers.01")
        assertTrue(error(deck(questions = (1..12).map { question(it) } + stolen)).contains("already belongs"))
    }

    @Test
    fun rejectsBrokenQuestions() {
        val base = (1..12).map { question(it) }
        fun with(q: DeckQuestion) = error(deck(questions = base.dropLast(1) + q))
        assertTrue(with(question(12).copy(prompt = "")).contains("no prompt"))
        assertTrue(with(question(12).copy(explanation = " ")).contains("no explanation"))
        assertTrue(with(question(12).copy(options = listOf("a", "b", "c"))).contains("exactly 4 options"))
        assertTrue(with(question(12).copy(options = listOf("a", "b", "c", "a"))).contains("the same"))
        assertTrue(with(question(12).copy(answer = 4)).contains("from 0 to 3"))
        assertTrue(with(question(12).copy(difficulty = 0)).contains("1, 2 or 3"))
    }

    @Test
    fun rejectsSmallNewCategory() =
        assertTrue(error(deck(questions = (1..9).map { question(it) })).contains("at least 10"))

    @Test
    fun rejectsWholeFileWithoutWriting() = runBlocking {
        val bad = (1..11).map { question(it) } + question(12).copy(answer = 9)
        importer.import(deck(questions = bad))
        assertEquals(3300, db.questions().count())
        assertNull(db.decks().get("rust"))
    }

    @Test
    fun deletingImportedDeckRemovesQuestionsStatsCategoryAndOpenQuiz() = runBlocking {
        importer.import(deck())
        db.stats().upsert(QuestionStatsEntity("rust.q1", 1, 1, true, 5))
        val sessionId = db.sessions().insert(
            QuizSessionEntity(purpose = "UNLOCK", targetPackage = "x", pendingChange = null, categoryId = "rust",
                questionCount = 5, passMark = 4, status = "OPEN", startedAt = 1)
        )
        db.sessions().insertItems(listOf(SessionItemEntity(sessionId, 0, "rust.q1", "0,1,2,3")))

        importer.delete("rust")

        assertEquals(3300, db.questions().count())
        assertNull(db.stats().get("rust.q1"))
        assertNull(db.categories().get("rust"))
        assertNull(db.sessions().open())
    }
}
