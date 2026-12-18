package eu.emufii.app.artwork

import android.content.Context
import eu.emufii.app.BuildConfig
import eu.emufii.app.appCatalogue
import eu.emufii.app.library.Rom
import eu.emufii.app.network.coordinatorGet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URI
import java.util.zip.GZIPInputStream

/** One game's addresses from the coordinator's `/art`, keyed like the compatibility database. */
data class GameArtEntry(
    val box: String? = null,
    val back: String? = null,
    val spine: String? = null,
    val full: String? = null,
    val media: String? = null,
    val logo: String? = null,
    val hero: String? = null,
    val banner: String? = null,
    val icon: String? = null,
    val grid: String? = null,
    val candidates: Map<String, List<PhysicalAsset>> = emptyMap(),
    val manuals: List<PhysicalManual> = emptyList(),
)

/**
 * The coordinator's `/art`, reduced on arrival to the four addresses the stage reads and kept on disk in that form.
 * The whole index read as one string was 106 MB on the heap for the 53 MB test index: the Thor threw
 * OutOfMemoryError, swallowed, and never had an index at all.
 */
object ArtDb {

    private val fileName = appCatalogue.cache("art-stage.tsv")
    private const val LEGACY = "art.json"
    private val partial = appCatalogue.cache("art.part")
    private const val HEADER = "emufii-art-stage 1"
    /** Read by a coordinator that knows it; an older one ignores the query and sends the whole index, read the same way. */
    private const val FIELDS = "hero,logo,banner,box"
    private const val FRESH_MS = 6L * 60 * 60 * 1000
    private const val FIRST_WAIT_MS = 25_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var byKey: Map<String, GameArtEntry>? = if (appCatalogue.release) emptyMap() else null
    @Volatile
    private var etag: String? = null
    @Volatile
    private var checkedAt = 0L
    private var fetching: Deferred<Boolean>? = null

    /** The index without loading it: null while it is not in memory yet. */
    internal fun loadedForKeys(keys: List<String>): GameArtEntry? = byKey?.let { db -> keys.firstNotNullOfOrNull { db[it] } }

    internal val loaded: Boolean get() = byKey != null

    fun forKeys(context: Context, keys: List<String>): GameArtEntry? {
        if (keys.isEmpty()) return null
        val db = byKey ?: synchronized(this) { byKey ?: loadFromDisk(context).also { byKey = it } }
        return db?.let { entries -> keys.firstNotNullOfOrNull { entries[it] } }
    }

    fun forRom(context: Context, rom: Rom): GameArtEntry? = forKeys(context, physicalArtworkKeys(rom.console, rom.productCode, rom.titleIdHex, rom.filename))

    /**
     * True once the index answers from memory. On disk, it answers at once and a check older than six hours runs
     * behind it; absent, it waits for the download up to 25 s, which then carries on and lands on its own. False
     * offline with nothing on disk, or past the wait.
     */
    suspend fun ensure(context: Context): Boolean {
        if (appCatalogue.release) return true
        val app = context.applicationContext
        val db = withContext(Dispatchers.IO) { byKey ?: synchronized(this@ArtDb) { byKey ?: loadFromDisk(app).also { byKey = it } } }
        if (db != null) {
            if (System.currentTimeMillis() - checkedAt > FRESH_MS) fetch(app, BuildConfig.COORDINATOR_BASE_URL)
            return true
        }
        return withTimeoutOrNull(FIRST_WAIT_MS) { fetch(app, BuildConfig.COORDINATOR_BASE_URL).await() } == true
    }

    /** Asks the coordinator now, with the stored ETag; the index on disk stays when anything fails. */
    suspend fun refresh(context: Context, baseUrl: String = BuildConfig.COORDINATOR_BASE_URL) {
        if (appCatalogue.release) return
        fetch(context.applicationContext, baseUrl).await()
    }

    private fun fetch(app: Context, baseUrl: String): Deferred<Boolean> = synchronized(this) {
        fetching?.takeIf { it.isActive } ?: scope.async { download(app, baseUrl) }.also { fetching = it }
    }

    private fun download(app: Context, baseUrl: String): Boolean {
        val part = File(app.cacheDir, partial)
        val known = byKey ?: synchronized(this) { byKey ?: loadFromDisk(app).also { byKey = it } }
        return runCatching {
            val conn = coordinatorGet("$baseUrl/art?fields=$FIELDS").apply {
                connectTimeout = 5000
                readTimeout = 15000
                // Asked for by hand, Android leaves the body compressed: it is gunzipped below, after the ETag is read.
                setRequestProperty("Accept-Encoding", "gzip")
                etag?.takeIf { known != null }?.let { setRequestProperty("If-None-Match", it) }
            }
            try {
                when (conn.responseCode) {
                    HttpURLConnection.HTTP_NOT_MODIFIED -> {
                        checkedAt = System.currentTimeMillis()
                        File(app.filesDir, fileName).setLastModified(checkedAt)
                        return@runCatching true
                    }
                    HttpURLConnection.HTTP_OK -> Unit
                    else -> return@runCatching false
                }
                if (!appCatalogue.accepts(conn.getHeaderField("X-Emufii-Catalogue"))) return@runCatching false
                val gzipped = conn.contentEncoding.equals("gzip", ignoreCase = true)
                conn.inputStream.use { input -> part.outputStream().use { input.copyTo(it, 1 shl 16) } }
                val tag = conn.getHeaderField("ETag")
                val parsed = open(part, gzipped).use { read(it.reader(Charsets.UTF_8)) }
                install(app, parsed, tag)
                true
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false).also { part.delete() }
    }

    private fun open(file: File, gzipped: Boolean): InputStream =
        file.inputStream().buffered(1 shl 16).let { if (gzipped) GZIPInputStream(it, 1 shl 16) else it }

    private fun install(app: Context, parsed: Map<String, GameArtEntry>, tag: String?) {
        val changed = synchronized(this) {
            val before = byKey.orEmpty()
            write(File(app.filesDir, fileName), parsed, tag)
            if (!appCatalogue.release) File(app.filesDir, LEGACY).delete()
            byKey = parsed
            etag = tag
            checkedAt = System.currentTimeMillis()
            before != parsed
        }
        if (changed) GameArt.indexChanged()
    }

    private fun loadFromDisk(context: Context): Map<String, GameArtEntry>? {
        val file = File(context.filesDir, fileName)
        runCatching { readStage(file) }.getOrNull()?.let { (tag, map) ->
            etag = tag
            checkedAt = file.lastModified()
            return map
        }
        if (appCatalogue.release) return null
        val legacy = File(context.filesDir, LEGACY)
        if (!legacy.exists()) return null
        val map = runCatching { legacy.bufferedReader(Charsets.UTF_8, 1 shl 16).use { read(it) } }.getOrNull()
        if (map != null) runCatching { write(file, map, null); file.setLastModified(0L) }
        legacy.delete()
        return map
    }

    /** One game per line: its keys, then hero, logo, banner and box, empty when absent. */
    internal fun write(target: File, map: Map<String, GameArtEntry>, tag: String?) {
        val tmp = File(target.path + ".tmp")
        tmp.bufferedWriter(Charsets.UTF_8, 1 shl 16).use { out ->
            out.write(HEADER); out.write("\t"); out.write(tag.orEmpty()); out.write("\n")
            map.entries.groupBy({ it.value }, { it.key }).forEach { (entry, keys) ->
                out.write(keys.joinToString(KEY_SEPARATOR))
                for (value in listOf(entry.hero, entry.logo, entry.banner, entry.box)) { out.write("\t"); out.write(value.orEmpty()) }
                out.write("\n")
            }
        }
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) error("cannot replace $target")
        }
    }

    internal fun readStage(file: File): Pair<String?, Map<String, GameArtEntry>>? {
        if (!file.exists()) return null
        return file.bufferedReader(Charsets.UTF_8, 1 shl 16).use { input ->
            val head = input.readLine()?.split('\t') ?: return null
            if (head.first() != HEADER) return null
            val strings = HashMap<String, String>()
            fun shared(value: String) = sharedArtworkUrl(value)?.let { strings.getOrPut(it) { it } }
            val map = HashMap<String, GameArtEntry>()
            while (true) {
                val line = input.readLine() ?: break
                val parts = line.split('\t')
                if (parts.size < 5) continue
                val entry = GameArtEntry(hero = shared(parts[1]), logo = shared(parts[2]), banner = shared(parts[3]), box = shared(parts[4]))
                if (entry.hero != null || entry.logo != null || entry.banner != null || entry.box != null)
                    parts[0].split(KEY_SEPARATOR).forEach { if (it.isNotEmpty()) map[it] = entry }
            }
            head.getOrNull(1)?.takeIf { it.isNotEmpty() } to map
        }
    }

    /** Streams the index: of each game only its keys and the four stage addresses are kept, the rest is skipped unread. */
    internal fun read(reader: Reader): Map<String, GameArtEntry> {
        val json = JsonStream(reader)
        val map = HashMap<String, GameArtEntry>()
        val strings = HashMap<String, String>()
        fun shared(value: String?) = value?.let { strings.getOrPut(it) { it } }
        var hasGames = false
        json.beginObject()
        while (json.hasNext()) {
            if (json.nextName() != "games") { json.skipValue(); continue }
            json.beginArray()
            hasGames = true
            while (json.hasNext()) {
                if (json.peek() != '{') { json.skipValue(); continue }
                val keys = ArrayList<String>(2)
                var hero: String? = null
                var logo: String? = null
                var banner: String? = null
                var box: String? = null
                json.beginObject()
                while (json.hasNext()) {
                    when (json.nextName()) {
                        "keys" -> if (json.peek() == '[') {
                            json.beginArray()
                            while (json.hasNext()) json.nextStringOrNull()?.takeIf(::usableKey)?.let(keys::add)
                            json.endArray()
                        } else json.skipValue()
                        "hero" -> hero = sharedArtworkUrl(json.nextStringOrNull())
                        "logo" -> logo = sharedArtworkUrl(json.nextStringOrNull())
                        "banner" -> banner = sharedArtworkUrl(json.nextStringOrNull())
                        "box" -> box = sharedArtworkUrl(json.nextStringOrNull())
                        else -> json.skipValue()
                    }
                }
                json.endObject()
                if (keys.isEmpty() || (hero == null && logo == null && banner == null && box == null)) continue
                val entry = GameArtEntry(hero = shared(hero), logo = shared(logo), banner = shared(banner), box = shared(box))
                keys.forEach { map[it] = entry }
            }
            json.endArray()
        }
        json.endObject()
        require(hasGames) { "Missing artwork index games" }
        return map
    }

    private fun usableKey(key: String) = key.isNotBlank() && key.none { it == '\t' || it == '\n' || it == '\r' || it == KEY_SEPARATOR[0] }

    private fun sharedArtworkUrl(value: String?): String? {
        if (value == null || !physicalHttpsUrl(value) || SteamGridDb.isArtworkUrl(value)) return null
        val host = URI(value).host.lowercase().trimEnd('.')
        return value.takeUnless { sharedProviders.containsMatchIn(host) }
    }

    private val sharedProviders = Regex("""(?:^|\.)(?:launchbox-app\.com|gametdb\.com)$""")

    private const val KEY_SEPARATOR = "\u001f"

    internal fun entry(obj: JSONObject): GameArtEntry {
        fun url(name: String) = obj.optString(name).takeIf(::physicalHttpsUrl)
        return GameArtEntry(
            box = url("box"), back = url("back"), spine = url("spine"), full = url("full"), media = url("media"),
            logo = url("logo"), hero = url("hero"), banner = url("banner"), icon = url("icon"), grid = url("grid"),
            candidates = obj.optJSONObject("candidates")?.let { candidate ->
                listOf("front", "back", "spine", "full", "media").associateWith { slot ->
                    candidate.optJSONArray(slot)?.let { values ->
                        (0 until values.length()).mapNotNull { values.optJSONObject(it)?.let(::parsePhysicalAsset) }
                    } ?: emptyList()
                }
            } ?: emptyMap(),
            manuals = obj.optJSONArray("manuals")?.let { values ->
                (0 until values.length()).mapNotNull { values.optJSONObject(it)?.let { item -> parsePhysicalManual(item) } }
            } ?: emptyList(),
        )
    }
}

/**
 * The few calls the index needs from a JSON pull reader. Android's `JsonReader` does not run in the JVM unit tests,
 * and this one holds nothing but its 64 KB buffer.
 */
internal class JsonStream(private val reader: Reader) {
    private val buffer = CharArray(1 shl 16)
    private var pos = 0
    private var limit = 0
    private val text = StringBuilder()

    private fun fill(): Boolean {
        limit = reader.read(buffer)
        pos = 0
        return limit > 0
    }

    private fun next(): Char {
        if (pos >= limit && !fill()) error("unexpected end")
        return buffer[pos++]
    }

    /** The next meaningful character, not consumed; commas and colons between values are passed over. */
    fun peek(): Char {
        while (true) {
            if (pos >= limit && !fill()) return '\u0000'
            val c = buffer[pos]
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == ',' || c == ':') pos++ else return c
        }
    }

    private fun expect(c: Char) {
        if (peek() != c) error("expected $c")
        pos++
    }

    fun beginObject() = expect('{')
    fun endObject() = expect('}')
    fun beginArray() = expect('[')
    fun endArray() = expect(']')

    fun hasNext(): Boolean = peek().let { it != '}' && it != ']' && it != '\u0000' }

    fun nextName(): String {
        if (peek() != '"') error("expected a name")
        return string()
    }

    fun nextStringOrNull(): String? = if (peek() == '"') string() else { skipValue(); null }

    private fun string(): String {
        pos++
        text.setLength(0)
        while (true) {
            val c = next()
            when (c) {
                '"' -> return text.toString()
                '\\' -> when (val e = next()) {
                    'n' -> text.append('\n')
                    't' -> text.append('\t')
                    'r' -> text.append('\r')
                    'b' -> text.append('\b')
                    'f' -> text.append('\u000c')
                    'u' -> text.append(String(CharArray(4) { next() }).toInt(16).toChar())
                    else -> text.append(e)
                }
                else -> text.append(c)
            }
        }
    }

    fun skipValue() {
        when (peek()) {
            '"' -> { pos++; skipString() }
            '{', '[' -> {
                var depth = 0
                do {
                    when (next()) {
                        '{', '[' -> depth++
                        '}', ']' -> depth--
                        '"' -> skipString()
                    }
                } while (depth > 0)
            }
            else -> while (pos < limit || fill()) {
                val c = buffer[pos]
                if (c == ',' || c == '}' || c == ']' || c.isWhitespace()) break
                pos++
            }
        }
    }

    private fun skipString() {
        while (true) {
            when (next()) {
                '"' -> return
                '\\' -> next()
            }
        }
    }
}
