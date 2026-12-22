package dev.lockfeed.app.data

import androidx.room.withTransaction
import dev.lockfeed.app.quiz.PendingChange
import dev.lockfeed.app.quiz.QuizEngine
import dev.lockfeed.app.quiz.QuizSettings
import java.io.File

sealed interface ChangeOutcome {
    data object Applied : ChangeOutcome
    data class NeedsQuiz(val change: PendingChange) : ChangeOutcome
    data class Refused(val message: String) : ChangeOutcome
}

/**
 * Makes the rules stricter instantly, and asks for a passed quiz before making them looser.
 * Picking apps and switching categories are always free.
 */
class RulesRepository(
    private val db: AppDatabase,
    private val settings: SettingsStore,
    private val importer: DeckImporter,
    private val pendingImportFile: File,
) {
    suspend fun addLock(packageName: String, now: Long = System.currentTimeMillis()): ChangeOutcome {
        db.lockedApps().insert(LockedAppEntity(packageName, now))
        return ChangeOutcome.Applied
    }

    /** Unpicking an app is free: the quiz guards opening a locked app, not the list itself. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun removeLock(packageName: String, label: String): ChangeOutcome {
        db.lockedApps().delete(packageName)
        return ChangeOutcome.Applied
    }

    suspend fun setProtection(on: Boolean): ChangeOutcome {
        if (on) {
            settings.setProtectionOn(true)
            return ChangeOutcome.Applied
        }
        return ChangeOutcome.NeedsQuiz(PendingChange.ProtectionOff)
    }

    suspend fun updateQuizSettings(new: QuizSettings): ChangeOutcome {
        val current = settings.current().quiz
        val normalized = QuizEngine.normalize(new)
        if (normalized == current) return ChangeOutcome.Applied
        QuizEngine.validate(normalized, enabledCategoryCounts(normalized.difficulties))
            ?.let { return ChangeOutcome.Refused(it) }
        if (QuizEngine.needsQuiz(current, normalized)) {
            return ChangeOutcome.NeedsQuiz(PendingChange.UpdateSettings.of(normalized))
        }
        settings.setQuizSettings(normalized)
        return ChangeOutcome.Applied
    }

    /** Switching categories on or off is free, as long as one stays on and each has enough questions. */
    suspend fun setCategoryEnabled(id: String, enabled: Boolean): ChangeOutcome {
        val quiz = settings.current().quiz
        val result = db.withTransaction {
            val categories = db.categories().all()
            val after = categories.filter { if (it.id == id) enabled else it.enabled }
            if (after.isEmpty()) return@withTransaction ChangeOutcome.Refused("Keep at least one category on.")
            val counts = countsFor(after, quiz.difficulties)
            QuizEngine.validate(quiz, counts)?.let { return@withTransaction ChangeOutcome.Refused(it) }
            db.categories().setEnabled(id, enabled)
            ChangeOutcome.Applied
        }
        return result
    }

    /**
     * Checks a deck file. A valid one is kept aside and needs a passed quiz to import.
     */
    suspend fun requestImport(bytes: ByteArray): ChangeOutcome =
        when (val result = importer.validate(bytes)) {
            is DeckImporter.Result.Error -> ChangeOutcome.Refused(result.message)
            is DeckImporter.Result.Ok -> {
                pendingImportFile.writeBytes(bytes)
                ChangeOutcome.NeedsQuiz(
                    PendingChange.ImportDeck(pendingImportFile.absolutePath, result.deck.category.name)
                )
            }
        }

    suspend fun deleteDeck(deckId: String): ChangeOutcome {
        importer.delete(deckId)
        return ChangeOutcome.Applied
    }

    /** Active questions at [difficulties] for each enabled category, keyed by category name. */
    suspend fun enabledCategoryCounts(difficulties: Set<Int>): Map<String, Int> =
        countsFor(db.categories().all().filter { it.enabled }, difficulties)

    private suspend fun countsFor(categories: List<CategoryEntity>, difficulties: Set<Int>): Map<String, Int> {
        val counts = db.questions().countsByCategory(difficulties.toList()).associate { it.categoryId to it.count }
        return categories.associate { it.name to (counts[it.id] ?: 0) }
    }
}
