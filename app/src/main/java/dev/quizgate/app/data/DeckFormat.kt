package dev.quizgate.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The JSON format shared by bundled and imported decks. */
@Serializable
data class DeckFile(
    val formatVersion: Int,
    val deckId: String,
    val deckVersion: Int = 1,
    val category: DeckCategory,
    val questions: List<DeckQuestion>,
)

@Serializable
data class DeckCategory(
    val id: String,
    val name: String,
    val sortOrder: Int? = null,
    /** Whether the category starts switched on when it is first added. */
    val enabledByDefault: Boolean = true,
)

@Serializable
data class DeckQuestion(
    val id: String,
    val topic: String = "",
    val difficulty: Int,
    val prompt: String = "",
    val code: String? = null,
    val options: List<String> = emptyList(),
    val answer: Int,
    val explanation: String = "",
    val tags: List<String> = emptyList(),
    val source: String = "imported",
)

object DeckJson {
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun parse(text: String): DeckFile = json.decodeFromString(DeckFile.serializer(), text)

    fun encodeStrings(values: List<String>): String = json.encodeToString(values)

    fun decodeStrings(text: String): List<String> = json.decodeFromString(text)

    fun DeckQuestion.toEntity(deckId: String, categoryId: String) = QuestionEntity(
        id = id,
        deckId = deckId,
        categoryId = categoryId,
        topic = topic.ifBlank { "General" },
        difficulty = difficulty,
        prompt = prompt,
        code = code?.takeIf { it.isNotBlank() },
        optionsJson = encodeStrings(options),
        answerIndex = answer,
        explanation = explanation,
        tagsJson = encodeStrings(tags),
        source = source,
        active = true,
    )

    /** The sample deck from the spec, used by the "Copy AI prompt" button. */
    const val SAMPLE_DECK = """{
  "formatVersion": 1,
  "deckId": "c",
  "deckVersion": 1,
  "category": { "id": "c", "name": "C language", "sortOrder": 0 },
  "questions": [
    {
      "id": "c.preprocessor.03",
      "topic": "Preprocessor",
      "difficulty": 2,
      "prompt": "What does this print?",
      "code": "#define SQ(x) x * x\nprintf(\"%d\", SQ(1 + 2));",
      "options": ["9", "6", "3", "5"],
      "answer": 3,
      "explanation": "It expands to 1 + 2 * 1 + 2, which is 5. Write ((x) * (x)) to get 9.",
      "tags": ["preprocessor"],
      "source": "original"
    }
  ]
}"""

    const val AI_PROMPT_TEMPLATE = """Write 20 multiple-choice questions about [TOPIC] as one JSON object in the
format below. Return only the JSON. Each question needs exactly 4 different
options of similar length, one correct answer, a 1-2 sentence explanation and
a difficulty of 1, 2 or 3. "answer" is the index of the correct option,
starting at 0. Vary its position. Avoid facts that change over time. Give each
question an ID that starts with the deck ID.
[FORMAT EXAMPLE]"""

    fun aiPrompt(): String = AI_PROMPT_TEMPLATE.replace("[FORMAT EXAMPLE]", SAMPLE_DECK)
}
