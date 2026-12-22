package dev.quizgate.app.data

import androidx.room.withTransaction

/** Validates and imports user decks, and deletes imported decks. */
class DeckImporter(
    private val db: AppDatabase,
    private val bundledDeckIds: Set<String> = BUNDLED_IDS,
) {
    sealed interface Result {
        data class Ok(val deck: DeckFile) : Result
        data class Error(val message: String) : Result
    }

    /** Checks a file and returns the first problem found, without writing anything. */
    suspend fun validate(bytes: ByteArray): Result {
        if (bytes.size >= MAX_BYTES) return Result.Error("The file is larger than 5 MB.")
        val deck = try {
            DeckJson.parse(bytes.decodeToString())
        } catch (e: Exception) {
            return Result.Error("The file is not a valid deck: ${e.message?.lineSequence()?.firstOrNull() ?: "unreadable JSON"}")
        }
        if (deck.formatVersion != 1) return Result.Error("formatVersion must be 1, but it is ${deck.formatVersion}.")
        if (deck.deckId.isBlank()) return Result.Error("The deck needs a deckId.")
        val storedDeck = db.decks().get(deck.deckId)
        if (deck.deckId in bundledDeckIds || storedDeck?.origin == DeckEntity.BUNDLED || storedDeck?.origin == DeckEntity.REMOTE) {
            return Result.Error("The deck ID \"${deck.deckId}\" belongs to a bundled deck. Choose another deckId.")
        }
        if (deck.category.id.isBlank() || deck.category.name.isBlank()) {
            return Result.Error("The deck's category needs an id and a name.")
        }
        if (deck.questions.isEmpty()) return Result.Error("The deck has no questions.")

        questionsError(db, deck)?.let { return Result.Error(it) }

        val categoryExists = db.categories().get(deck.category.id) != null
        if (!categoryExists && deck.questions.size < MIN_NEW_CATEGORY) {
            return Result.Error(
                "A new category needs at least $MIN_NEW_CATEGORY questions; \"${deck.category.name}\" has ${deck.questions.size}."
            )
        }
        return Result.Ok(deck)
    }

    /** Validates again and writes the deck. */
    suspend fun import(bytes: ByteArray): Result {
        val result = validate(bytes)
        if (result is Result.Ok) {
            db.withTransaction { DeckLoader.writeDeck(db, result.deck, DeckEntity.IMPORTED) }
        }
        return result
    }

    /**
     * Deletes an imported deck with its questions and stats. Empty categories go too, and an
     * open quiz that used one of the deck's questions is discarded.
     */
    suspend fun delete(deckId: String) {
        db.withTransaction {
            val deck = db.decks().get(deckId) ?: return@withTransaction
            require(deck.origin == DeckEntity.IMPORTED) { "Only imported decks can be deleted" }
            db.sessions().openSessionsUsingDeck(deckId).forEach { db.sessions().delete(it) }
            db.decks().delete(deckId) // cascades to questions, stats and session items
            db.categories().deleteEmpty()
        }
    }

    companion object {
        /**
         * The first problem with a deck's questions, or null. Shared with the deck feed. Question ids
         * must be unique and must not belong to another deck.
         */
        suspend fun questionsError(db: AppDatabase, deck: DeckFile): String? {
            val seen = HashSet<String>()
            for (q in deck.questions) {
                if (q.id.isBlank()) return "A question has no id."
                if (!seen.add(q.id)) return "The question ID \"${q.id}\" is repeated."
            }
            val owners = deck.questions.map { it.id }.chunked(500).flatMap { db.questions().owners(it) }
            owners.firstOrNull { it.deckId != deck.deckId }?.let {
                return "The question ID \"${it.id}\" already belongs to the deck \"${it.deckId}\"."
            }
            for (q in deck.questions) {
                val label = "Question \"${q.id}\""
                when {
                    q.prompt.isBlank() -> return "$label has no prompt."
                    q.explanation.isBlank() -> return "$label has no explanation."
                    q.options.size != 4 -> return "$label needs exactly 4 options, but has ${q.options.size}."
                    q.options.any { it.isBlank() } -> return "$label has an empty option."
                    q.options.map { it.trim() }.toSet().size != 4 -> return "$label has options that are the same."
                    q.answer !in 0..3 -> return "$label has answer ${q.answer}; it must be from 0 to 3."
                    q.difficulty !in 1..3 -> return "$label has difficulty ${q.difficulty}; it must be 1, 2 or 3."
                }
            }
            return null
        }

        const val MAX_BYTES = 5 * 1024 * 1024
        const val MIN_NEW_CATEGORY = 10
        val BUNDLED_IDS = setOf(
            "geography", "africa", "history", "science", "space", "nature-and-human-body",
            "arts-and-literature", "sport", "c", "dsa", "system-design",
        )
    }
}
