package dev.quizgate.app.quiz

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A change that loosens the rules. It is saved with a quiz session and applied on a pass. */
@Serializable
sealed interface PendingChange {
    val description: String

    @Serializable
    @SerialName("remove_lock")
    data class RemoveLock(val packageName: String, val label: String) : PendingChange {
        override val description get() = "Unlock $label permanently"
    }

    @Serializable
    @SerialName("protection_off")
    data object ProtectionOff : PendingChange {
        override val description get() = "Turn protection off"
    }

    @Serializable
    @SerialName("quiz_settings")
    data class UpdateSettings(
        val questionCount: Int,
        val passMark: Int,
        val unlockMinutes: Int,
        val cooldownMinutes: Int,
        val difficulties: List<Int>,
    ) : PendingChange {
        override val description get() = "Save easier quiz settings"

        fun toSettings() = QuizSettings(questionCount, passMark, unlockMinutes, cooldownMinutes, difficulties.toSet())

        companion object {
            fun of(s: QuizSettings) =
                UpdateSettings(s.questionCount, s.passMark, s.unlockMinutes, s.cooldownMinutes, s.difficulties.sorted())
        }
    }

    @Serializable
    @SerialName("import_deck")
    data class ImportDeck(val path: String, val deckName: String) : PendingChange {
        override val description get() = "Import the deck \"$deckName\""
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun encode(change: PendingChange): String = json.encodeToString(serializer(), change)
        fun decode(text: String): PendingChange? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}

/** What a quiz is for. */
sealed interface QuizPurpose {
    data class Unlock(val packageName: String) : QuizPurpose
    data class Change(val change: PendingChange) : QuizPurpose
    /** A practice quiz: [categoryId] null means Mixed; [mistakesOnly] picks questions last answered wrong. */
    data class Practice(val categoryId: String? = null, val mistakesOnly: Boolean = false) : QuizPurpose
}
