package dev.quizgate.app.feed

import dev.quizgate.app.data.DeckJson
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** Fails when a deck changed but feed/manifest.json wasn't rebuilt with scripts/build_feed.py. */
class FeedManifestTest {
    @Test
    fun manifestMatchesShippedDecks() {
        val manifest = DeckJson.json.decodeFromString(FeedManifest.serializer(), File("../feed/manifest.json").readText())
        val expected = File("src/main/assets/questions").listFiles { f -> f.extension == "json" }!!
            .sortedBy { it.name }
            .map { f ->
                val bytes = f.readBytes()
                val deck = DeckJson.parse(bytes.decodeToString())
                FeedDeck(deck.deckId, deck.deckVersion, "app/src/main/assets/questions/${f.name}", FeedSync.sha256(bytes))
            }
        assertEquals("Run scripts/build_feed.py", expected, manifest.decks)
    }
}
