package dev.quizgate.app.data

import androidx.room.withTransaction
import dev.quizgate.app.data.DeckJson.toEntity

/**
 * Loads the bundled decks. A deck is (re)loaded when it is new or its deckVersion is higher
 * than the stored one. Questions are upserted by id so stats survive, and questions missing
 * from a newer version become inactive.
 */
class DeckLoader(
    private val db: AppDatabase,
    private val readAssets: () -> List<String>,
) {
    suspend fun loadBundled(): Int {
        val decks = readAssets().map { DeckJson.parse(it) }
        removeRetiredBundled(decks.map { it.deckId }.toSet())
        var loaded = 0
        for (deck in decks) {
            if (loadDeck(deck, DeckEntity.BUNDLED)) loaded++
        }
        return loaded
    }

    /** Deletes bundled decks that are no longer shipped, such as the old general-knowledge deck. */
    private suspend fun removeRetiredBundled(shipped: Set<String>) = db.withTransaction {
        val retired = db.decks().bundledIds().filter { it !in shipped }
        for (id in retired) {
            db.sessions().openSessionsUsingDeck(id).forEach { db.sessions().delete(it) }
            db.decks().delete(id) // cascades to questions, stats and session items
        }
        if (retired.isNotEmpty()) db.categories().deleteEmpty()
    }

    /** Returns true if the deck was written. */
    suspend fun loadDeck(deck: DeckFile, origin: String, force: Boolean = false): Boolean =
        db.withTransaction {
            val stored = db.decks().get(deck.deckId)
            if (!force && stored != null && stored.version >= deck.deckVersion) return@withTransaction false
            writeDeck(db, deck, origin)
            true
        }

    companion object {
        /** Writes a deck; must run inside a transaction. */
        suspend fun writeDeck(db: AppDatabase, deck: DeckFile, origin: String) {
            val categories = db.categories()
            val cat = deck.category
            val existing = categories.get(cat.id)
            if (existing == null) {
                categories.insertIgnore(
                    CategoryEntity(
                        id = cat.id,
                        name = cat.name,
                        sortOrder = cat.sortOrder ?: categories.nextSortOrder(),
                        enabled = cat.enabledByDefault,
                    )
                )
            } else if (origin != DeckEntity.IMPORTED) {
                categories.updateDetails(cat.id, cat.name, cat.sortOrder ?: existing.sortOrder)
            }
            db.decks().upsert(DeckEntity(deck.deckId, deck.deckVersion, origin))
            db.questions().upsertAll(deck.questions.map { it.toEntity(deck.deckId, cat.id) })
            db.questions().deactivateMissing(deck.deckId, deck.questions.map { it.id })
        }
    }
}
