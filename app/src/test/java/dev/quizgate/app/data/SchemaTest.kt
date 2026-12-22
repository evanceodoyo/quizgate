package dev.quizgate.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.quizgate.app.TestSupport
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The exported schema in app/schemas is the base later migrations are tested against. This checks
 * it is current (its identity hash matches the code) and holds the spec's tables and indexes.
 */
@RunWith(AndroidJUnit4::class)
class SchemaTest {
    private val schemaFile = File("schemas/dev.quizgate.app.data.AppDatabase/2.json")

    @Test
    fun exportedSchemaMatchesCodeAndSpec() {
        val db = TestSupport.db()
        val live = db.openHelper.readableDatabase
        val names = mutableSetOf<String>()
        live.query(
            "SELECT name FROM sqlite_master WHERE type IN ('table','index') AND name NOT LIKE 'sqlite_%' " +
                "AND name NOT LIKE 'room_%' AND name NOT LIKE 'android_%'"
        ).use { while (it.moveToNext()) names += it.getString(0) }
        val liveHash = live.query("SELECT identity_hash FROM room_master_table").use { it.moveToFirst(); it.getString(0) }
        db.close()

        assertEquals(
            setOf(
                "categories", "decks", "questions", "question_stats", "locked_apps", "quiz_sessions", "session_items", "grants", "gate_events",
                "idx_questions_pick", "idx_questions_deck", "idx_sessions_status", "idx_items_question", "idx_events_at",
            ),
            names,
        )

        val schema = Json.parseToJsonElement(schemaFile.readText()).jsonObject["database"]!!.jsonObject
        assertEquals(2, schema["version"]!!.jsonPrimitive.content.toInt())
        assertEquals(liveHash, schema["identityHash"]!!.jsonPrimitive.content)
        assertEquals(9, schema["entities"]!!.jsonArray.size)
    }
}
