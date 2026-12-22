package dev.quizgate.app.feed

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.quizgate.app.TestSupport
import dev.quizgate.app.data.DeckCategory
import dev.quizgate.app.data.DeckEntity
import dev.quizgate.app.data.DeckFile
import dev.quizgate.app.data.DeckImporter
import dev.quizgate.app.data.DeckJson
import dev.quizgate.app.data.QuestionStatsEntity
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeedSyncTest {
    private val db = TestSupport.db()
    private val files = mutableMapOf<String, ByteArray>()
    private val fetched = mutableListOf<String>()
    private val fetcher = Fetcher { url, _ ->
        fetched += url
        files[url] ?: throw IOException("404 $url")
    }
    private val feed = FeedSync(db, "me/quizgate", appVersion = "1.0.0", fetcher = fetcher)
    private val raw = "https://raw.githubusercontent.com/me/quizgate/main/"
    private val releaseUrl = "https://api.github.com/repos/me/quizgate/releases/latest"

    @Before
    fun load() = runBlocking { TestSupport.loader(db).loadBundled(); Unit }

    @After
    fun close() = db.close()

    private fun history(): DeckFile = DeckJson.parse(File("src/main/assets/questions/history.json").readText())

    private fun encode(deck: DeckFile) = DeckJson.json.encodeToString(DeckFile.serializer(), deck).encodeToByteArray()

    /** Publishes [decks] and a manifest listing them, as GitHub would serve them. */
    private fun publish(vararg decks: Pair<DeckFile, ByteArray>, badHash: Boolean = false) {
        val entries = decks.map { (deck, bytes) ->
            val path = "feed/decks/${deck.deckId}.json"
            files[raw + path] = bytes
            FeedDeck(deck.deckId, deck.deckVersion, path, if (badHash) "00" else FeedSync.sha256(bytes))
        }
        files[raw + FeedSync.MANIFEST_PATH] =
            DeckJson.json.encodeToString(FeedManifest.serializer(), FeedManifest(1, entries)).encodeToByteArray()
    }

    private fun withExtraQuestion(deck: DeckFile, version: Int): DeckFile {
        val extra = deck.questions.first().copy(id = "${deck.deckId}.extra", prompt = "A brand new question?")
        return deck.copy(deckVersion = version, questions = deck.questions + extra)
    }

    @Test
    fun newerVersionOfShippedDeckIsInstalledAndKeepsHistory() = runBlocking {
        val first = history().questions.first().id
        db.stats().upsert(QuestionStatsEntity(first, 3, 2, true, 5))
        val shipped = history().deckVersion
        val v2 = withExtraQuestion(history(), version = shipped + 1)
        publish(v2 to encode(v2))

        val r = feed.sync()
        assertEquals(1, r.decksUpdated)
        assertEquals(1, r.newQuestions)
        assertTrue(r.errors.isEmpty())
        val stored = db.decks().get("history")!!
        assertEquals(shipped + 1, stored.version)
        assertEquals(DeckEntity.BUNDLED, stored.origin)
        assertEquals(3, db.stats().get(first)!!.timesSeen)
        assertEquals(1, db.questions().byIds(listOf("history.extra")).size)

        // The APK's older copy doesn't undo it at the next start.
        TestSupport.loader(db).loadBundled()
        assertEquals(shipped + 1, db.decks().get("history")!!.version)
        assertEquals(1, db.questions().byIds(listOf("history.extra")).size)
    }

    @Test
    fun deckThatIsNotNewerIsNotDownloaded() = runBlocking {
        val same = history()
        publish(same to encode(same))
        val r = feed.sync()
        assertEquals(0, r.decksUpdated)
        assertFalse(fetched.any { it.endsWith("history.json") })
    }

    @Test
    fun checksumMismatchIsRejectedAndRetriedLater() = runBlocking {
        val shipped = history().deckVersion
        val v2 = withExtraQuestion(history(), version = shipped + 1)
        publish(v2 to encode(v2), badHash = true)
        val r = feed.sync()
        assertEquals(0, r.decksUpdated)
        assertEquals(1, r.errors.size)
        assertEquals(shipped, db.decks().get("history")!!.version)
    }

    @Test
    fun newDeckIsAddedAndSurvivesStartup() = runBlocking {
        val base = history()
        val music = DeckFile(
            formatVersion = 1, deckId = "music", deckVersion = 1,
            category = DeckCategory("music", "Music"),
            questions = base.questions.take(12).mapIndexed { i, q -> q.copy(id = "music.%02d".format(i)) },
        )
        publish(music to encode(music))
        val r = feed.sync()
        assertEquals(12, r.newQuestions)
        assertEquals(DeckEntity.REMOTE, db.decks().get("music")!!.origin)
        assertNotNull(db.categories().get("music"))

        TestSupport.loader(db).loadBundled()
        assertNotNull(db.decks().get("music"))
    }

    @Test
    fun importedDeckIsNeverReplaced() = runBlocking {
        val base = history()
        val mine = DeckFile(
            formatVersion = 1, deckId = "mine", deckVersion = 1,
            category = DeckCategory("history", "History"),
            questions = base.questions.take(3).mapIndexed { i, q -> q.copy(id = "mine.$i") },
        )
        assertTrue(DeckImporter(db).import(encode(mine)) is DeckImporter.Result.Ok)
        val theirs = mine.copy(deckVersion = 5)
        publish(theirs to encode(theirs))
        feed.sync()
        assertEquals(1, db.decks().get("mine")!!.version)
        assertEquals(DeckEntity.IMPORTED, db.decks().get("mine")!!.origin)
    }

    @Test
    fun questionThatBelongsToAnotherDeckIsRejected() = runBlocking {
        val base = history()
        val thief = DeckFile(
            formatVersion = 1, deckId = "thief", deckVersion = 1,
            category = DeckCategory("history", "History"),
            questions = listOf(base.questions.first()),
        )
        publish(thief to encode(thief))
        val r = feed.sync()
        assertEquals(0, r.decksUpdated)
        assertNull(db.decks().get("thief"))
    }

    @Test
    fun newerReleaseIsReported() = runBlocking {
        publish()
        files[releaseUrl] = """{"tag_name":"v1.1.0","html_url":"https://github.com/me/quizgate/releases/tag/v1.1.0"}""".encodeToByteArray()
        assertEquals(Release("1.1.0", "https://github.com/me/quizgate/releases/tag/v1.1.0"), feed.sync().release)

        files[releaseUrl] = """{"tag_name":"v1.0.0","html_url":"x"}""".encodeToByteArray()
        assertNull(feed.sync().release)
    }

    @Test
    fun versionsCompareNumerically() {
        assertTrue(FeedSync.isNewer("v1.10.0", "1.9.3"))
        assertTrue(FeedSync.isNewer("1.0.1", "1.0"))
        assertFalse(FeedSync.isNewer("v1.0.0", "1.0.0"))
        assertFalse(FeedSync.isNewer("0.9", "1.0.0"))
    }
}
