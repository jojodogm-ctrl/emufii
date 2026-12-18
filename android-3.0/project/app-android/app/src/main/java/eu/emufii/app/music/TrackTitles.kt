package eu.emufii.app.music

import android.content.Context
import eu.emufii.app.artwork.manualCacheKey
import eu.emufii.app.library.Rom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Real track titles from MusicBrainz, which needs no key: the game's soundtrack release is found by name, then
 * each of its tracks is paired with one of ours by how alike the names are and how close the lengths. Only the
 * game's title leaves the device. A game without a release, or whose tracks do not pair, keeps its file names.
 */
internal object TrackTitles {
    private val client = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
    // MusicBrainz asks clients to stay under one request a second.
    private val pace = Mutex()
    private var lastCall = 0L
    private val memory = ConcurrentHashMap<String, Map<String, String>>()
    private val _revision = MutableStateFlow(0)
    val revision = _revision.asStateFlow()

    fun title(rom: Rom, track: MusicTrack, context: Context): String =
        titles(context, rom)[key(track)] ?: track.title

    fun titles(context: Context, rom: Rom): Map<String, String> = memory.getOrPut(rom.libraryKey) {
        val file = cacheFile(context, rom)
        if (!file.isFile) emptyMap() else runCatching {
            val lines = file.readLines()
            if (lines.firstOrNull() != VERSION) return@runCatching emptyMap()
            lines.drop(1).mapNotNull { line ->
                val split = line.indexOf('\t')
                if (split <= 0) null else line.substring(0, split) to line.substring(split + 1)
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    suspend fun fetch(context: Context, album: GameAlbum) = withContext(Dispatchers.IO) {
        val file = cacheFile(context, album.rom)
        val done = file.isFile && runCatching { file.bufferedReader().use { it.readLine() } == VERSION }.getOrDefault(false)
        if (done || !inFlight.add(album.rom.libraryKey)) return@withContext
        val pairs = try {
            runCatching { lookup(album) }.getOrNull()
        } finally {
            inFlight.remove(album.rom.libraryKey)
        } ?: return@withContext
        file.parentFile?.mkdirs()
        file.writeText(VERSION + "\n" + pairs.entries.joinToString("\n") { "${it.key}\t${it.value}" })
        memory[album.rom.libraryKey] = pairs
        if (pairs.isNotEmpty()) _revision.update { it + 1 }
    }

    private suspend fun lookup(album: GameAlbum): Map<String, String> {
        val game = gameName(album.rom)
        val search = HttpUrl.Builder().scheme("https").host("musicbrainz.org").addPathSegments("ws/2/release/")
            .addQueryParameter("query", "release:\"$game\" AND secondarytype:soundtrack")
            .addQueryParameter("fmt", "json").addQueryParameter("limit", "10").build()
        val releases = get(search).optJSONArray("releases") ?: return emptyMap()
        // The fullest release first: rips list every stream, official CDs often fewer.
        val candidates = (0 until releases.length()).map { releases.getJSONObject(it) }
            .filter { it.optInt("score") >= 80 }
            .sortedByDescending { it.optInt("track-count") }
            .take(2)
        var best = emptyMap<String, String>()
        for (release in candidates) {
            val url = HttpUrl.Builder().scheme("https").host("musicbrainz.org")
                .addPathSegments("ws/2/release/" + release.getString("id"))
                .addQueryParameter("inc", "recordings").addQueryParameter("fmt", "json").build()
            val media = get(url).optJSONArray("media") ?: continue
            val listed = mutableListOf<Pair<String, Double>>()
            for (m in 0 until media.length()) {
                val tracks = media.getJSONObject(m).optJSONArray("tracks") ?: continue
                for (t in 0 until tracks.length()) {
                    val track = tracks.getJSONObject(t)
                    listed += track.optString("title") to track.optLong("length", 0) / 1000.0
                }
            }
            val paired = pair(album.tracks, listed)
            if (paired.size > best.size) best = paired
        }
        return best
    }

    /** Greedy pairing on the best scores; a title is used once. */
    internal fun pair(ours: List<MusicTrack>, listed: List<Pair<String, Double>>): Map<String, String> {
        val scored = mutableListOf<Triple<Double, Int, Int>>()
        ours.forEachIndexed { i, track ->
            val name = normal(track.name)
            if (name.length < 3) return@forEachIndexed
            listed.forEachIndexed { j, (title, seconds) ->
                val alike = common(name, normal(title)).toDouble() / name.length
                if (alike < 0.75) return@forEachIndexed
                val length = if (seconds > 0) 1.0 - minOf(1.0, abs(seconds - track.seconds) / 40.0) else 0.5
                scored += Triple(alike * 0.75 + length * 0.25, i, j)
            }
        }
        val usedOurs = mutableSetOf<Int>()
        val usedListed = mutableSetOf<Int>()
        val out = mutableMapOf<String, String>()
        for ((score, i, j) in scored.sortedByDescending { it.first }) {
            if (score < 0.7 || i in usedOurs || j in usedListed) continue
            usedOurs += i
            usedListed += j
            out[key(ours[i])] = listed[j].first
        }
        return out
    }

    /** Letters of a name that appear, in order, in the title: `rcruise` is all in `rainbowcruise`. */
    private fun common(a: String, b: String): Int {
        val row = IntArray(b.length + 1)
        for (x in a) {
            var diagonal = 0
            for (j in 1..b.length) {
                val above = row[j]
                row[j] = if (x == b[j - 1]) diagonal + 1 else maxOf(row[j], row[j - 1])
                diagonal = above
            }
        }
        return row[b.length]
    }

    private fun normal(text: String) = trackTitle(text).lowercase().filter { it.isLetterOrDigit() }

    // Release-group dumps put a number in front, "0201 - Mario Kart DS": MusicBrainz knows the game by its name.
    private fun gameName(rom: Rom) = rom.displayName.replace(Regex("""\s*[(\[].*?[)\]]"""), "")
        .replace(Regex("""^\d{3,5}\s*-\s*"""), "").trim()

    private fun key(track: MusicTrack) = track.file + "#" + track.subsong

    /** Throws on anything but an answer: a busy MusicBrainz is asked again on the next pass, never cached as empty. */
    private suspend fun get(url: HttpUrl): JSONObject {
        pace.withLock {
            val wait = lastCall + 1_100 - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            lastCall = System.currentTimeMillis()
        }
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("MusicBrainz " + response.code)
            JSONObject(response.body?.string() ?: throw java.io.IOException("MusicBrainz empty"))
        }
    }

    private fun cacheFile(context: Context, rom: Rom) =
        File(File(context.noBackupFilesDir, "music"), manualCacheKey(rom.console.wireName + ":" + rom.libraryKey) + ".titles")

    private const val VERSION = "titles-2"
    private val USER_AGENT = "Emufii/${eu.emufii.app.BuildConfig.VERSION_NAME} (Android; track titles)"
}
