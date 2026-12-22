package dev.quizgate.app.feed

import android.util.Log
import androidx.room.withTransaction
import dev.quizgate.app.data.AppDatabase
import dev.quizgate.app.data.DeckEntity
import dev.quizgate.app.data.DeckImporter
import dev.quizgate.app.data.DeckJson
import dev.quizgate.app.data.DeckLoader
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** feed/manifest.json in the repo: every published deck, its version and checksum. */
@Serializable
data class FeedManifest(val formatVersion: Int, val decks: List<FeedDeck>)

@Serializable
data class FeedDeck(
    val id: String,
    val version: Int,
    /** Path from the repo root. */
    val path: String,
    /** Hex SHA-256 of the file. */
    val sha256: String,
)

data class Release(val version: String, val url: String)

data class SyncResult(
    val decksUpdated: Int,
    val newQuestions: Int,
    /** A release newer than this build, or null. */
    val release: Release?,
    /** Decks that failed, with why. They are retried next time. */
    val errors: List<String>,
)

/** Fetches a URL's body, up to a size limit. */
fun interface Fetcher {
    @Throws(IOException::class)
    suspend fun get(url: String, maxBytes: Int): ByteArray
}

object HttpFetcher : Fetcher {
    override suspend fun get(url: String, maxBytes: Int): ByteArray = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", "QuizGate")
            conn.setRequestProperty("Accept", "application/json")
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode} for $url")
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw IOException("$url is larger than $maxBytes bytes")
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Keeps decks current from the project's GitHub repo. Only decks whose version is newer than the
 * stored one are downloaded; each is checked against the manifest's SHA-256 and validated like an
 * import before it is written. Questions are upserted by id, so answer history is kept.
 */
class FeedSync(
    private val db: AppDatabase,
    /** "owner/repo". */
    private val repo: String,
    private val appVersion: String,
    private val fetcher: Fetcher = HttpFetcher,
    private val branch: String = "main",
) {
    private val raw get() = "https://raw.githubusercontent.com/$repo/$branch/"

    suspend fun sync(): SyncResult {
        val manifest = DeckJson.json.decodeFromString(
            FeedManifest.serializer(),
            fetcher.get(raw + MANIFEST_PATH, MAX_MANIFEST_BYTES).decodeToString(),
        )
        require(manifest.formatVersion == 1) { "Unknown manifest format ${manifest.formatVersion}" }

        var updated = 0
        var added = 0
        val errors = mutableListOf<String>()
        for (entry in manifest.decks) {
            val stored = db.decks().get(entry.id)
            // A user's own deck is never replaced, and nothing is downloaded that isn't newer.
            if (stored?.origin == DeckEntity.IMPORTED) continue
            if (stored != null && stored.version >= entry.version) continue
            try {
                added += install(entry, stored)
                updated++
            } catch (e: Exception) {
                Log.w(TAG, "Deck ${entry.id} not updated", e)
                errors += "${entry.id}: ${e.message}"
            }
        }
        val release = runCatching { latestRelease() }.onFailure { Log.w(TAG, "Release check failed", it) }.getOrNull()
        return SyncResult(updated, added, release, errors)
    }

    /** Downloads, checks and writes one deck. Returns how many questions are new. */
    private suspend fun install(entry: FeedDeck, stored: DeckEntity?): Int {
        val bytes = fetcher.get(raw + entry.path, DeckImporter.MAX_BYTES)
        val hash = sha256(bytes)
        if (!hash.equals(entry.sha256, ignoreCase = true)) error("checksum mismatch")
        val deck = DeckJson.parse(bytes.decodeToString())
        if (deck.formatVersion != 1) error("formatVersion ${deck.formatVersion}")
        if (deck.deckId != entry.id || deck.deckVersion != entry.version) error("file doesn't match the manifest")
        if (deck.questions.isEmpty()) error("no questions")
        DeckImporter.questionsError(db, deck)?.let { error(it) }
        return db.withTransaction {
            val known = deck.questions.map { it.id }.chunked(500).sumOf { db.questions().owners(it).size }
            // A deck this APK ships stays "bundled"; a deck only the feed has is "remote".
            DeckLoader.writeDeck(db, deck, stored?.origin ?: DeckEntity.REMOTE)
            deck.questions.size - known
        }
    }

    private suspend fun latestRelease(): Release? {
        val body = fetcher.get("https://api.github.com/repos/$repo/releases/latest", MAX_MANIFEST_BYTES).decodeToString()
        val obj = DeckJson.json.parseToJsonElement(body).jsonObject
        val tag = obj["tag_name"]?.jsonPrimitive?.content ?: return null
        val url = obj["html_url"]?.jsonPrimitive?.content ?: return null
        return if (isNewer(tag, appVersion)) Release(tag.removePrefix("v"), url) else null
    }

    companion object {
        private const val TAG = "QuizGateFeed"
        const val MANIFEST_PATH = "feed/manifest.json"
        private const val MAX_MANIFEST_BYTES = 512 * 1024

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        /** Compares dotted versions such as "v1.2.0" and "1.10"; non-numeric parts count as 0. */
        fun isNewer(candidate: String, current: String): Boolean {
            fun parts(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val a = parts(candidate)
            val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}
