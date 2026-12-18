package eu.emufii.app.artwork

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.zip.GZIPInputStream

/**
 * Only the library's own games are kept, read off the bundled index as it streams past. The whole PS2 index held as
 * JSON (13 MB of text) put 200 MB on the Java heap: each young GC then took 120 ms, and the frame that allocated
 * during one waited for it. Call on IO, never while composing a frame.
 */
internal object PhysicalMediaCatalogue {
    private val found = java.util.concurrent.ConcurrentHashMap<String, GameArtEntry>()
    private val looked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    // One lock per console: the keys carry their console, so two consoles' indexes are read side by side.
    private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()

    private val indexes = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    private val scans = Dispatchers.IO.limitedParallelism(2)
    @Volatile private var catalogueRevision: String? = null

    fun cacheStamp(context: Context, format: String): String {
        return "$format|${physicalLanguage(context)}|${physicalCountry().orEmpty()}|${revision(context)}"
    }

    fun revision(context: Context): String =
        catalogueRevision ?: runCatching {
            context.assets.open("physical-media/catalogue/revision.txt").bufferedReader().use { it.readLine() }
                .also { require(it?.length == 64) }
        }.getOrElse {
            "install-" + context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        }.also { catalogueRevision = it }

    fun forRom(context: Context, rom: Rom): GameArtEntry? {
        val keys = physicalArtworkKeys(rom.console, rom.productCode, rom.titleIdHex, rom.filename, rom.artworkTitle)
        return forKeys(context, physicalConsole(rom.console), keys)
    }

    fun forProduct(context: Context, console: Console, code: String): GameArtEntry? =
        forKeys(context, physicalConsole(console), physicalArtworkKeys(console, code, null))

    private fun forKeys(context: Context, console: String, keys: List<String>): GameArtEntry? {
        if (!looked.containsAll(keys)) synchronized(locks.getOrPut(console) { Any() }) {
            if (!looked.containsAll(keys)) scan(context, console, keys.toSet())
        }
        return keys.firstNotNullOfOrNull { found[it] }
    }

    suspend fun prefetch(context: Context, roms: List<Rom>) = withContext(scans) {
        roms.groupBy { physicalConsole(it.console) }.entries.toList().forEachArtwork(2) { (console, games) ->
            synchronized(locks.getOrPut(console) { Any() }) {
                val keys = games.flatMap { physicalArtworkKeys(it.console, it.productCode, it.titleIdHex, it.filename, it.artworkTitle) }
                    .filterNot { it in looked }.toSet()
                if (keys.isNotEmpty()) scan(context, console, keys)
            }
        }
    }

    private fun open(context: Context, console: String): InputStream =
        // AGP expands .gz assets and removes the suffix when packaging the APK; other packagers may keep it.
        runCatching { context.assets.open("physical-media/catalogue/$console.json") }
            .getOrElse { GZIPInputStream(context.assets.open("physical-media/catalogue/$console.json.gz")) }

    private fun scan(context: Context, console: String, wanted: Set<String>) {
        val indexed = runCatching {
            val index = indexes.getOrPut(console) {
                context.assets.open("physical-media/catalogue/$console.idx").use { it.readBytes() }
            }
            readIndexedGames(index, wanted, { open(context, console) }) { keys, game ->
                val entry = ArtDb.entry(game)
                keys.forEach { found[it] = entry }
            }
        }.isSuccess
        if (!indexed) runCatching {
            JsonReader(open(context, console).buffered().reader()).use { reader ->
                reader.beginObject()
                while (reader.hasNext()) {
                    if (reader.nextName() != "games") { reader.skipValue(); continue }
                    reader.beginArray()
                    while (reader.hasNext()) readGame(reader, wanted)
                    reader.endArray()
                }
                reader.endObject()
            }
        }
        looked += wanted
    }

    private fun readGame(reader: JsonReader, wanted: Set<String>) {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) { reader.skipValue(); return }
        var keys: List<String>? = null
        val game = JSONObject()
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            when {
                name == "keys" -> keys = (readValue(reader) as? JSONArray)?.let { array -> (0 until array.length()).map { array.optString(it) } }
                // The index writes "keys" first: the rest of a game nobody has is skipped unread.
                keys != null && keys.none { it in wanted } -> reader.skipValue()
                else -> game.put(name, readValue(reader))
            }
        }
        reader.endObject()
        val own = keys?.filter { it.isNotBlank() } ?: return
        if (own.none { it in wanted }) return
        game.put("keys", JSONArray(own))
        val entry = ArtDb.entry(game)
        own.forEach { found[it] = entry }
    }

    private fun readValue(reader: JsonReader): Any = when (reader.peek()) {
        JsonToken.BEGIN_OBJECT -> JSONObject().also { obj ->
            reader.beginObject()
            while (reader.hasNext()) obj.put(reader.nextName(), readValue(reader))
            reader.endObject()
        }
        JsonToken.BEGIN_ARRAY -> JSONArray().also { array ->
            reader.beginArray()
            while (reader.hasNext()) array.put(readValue(reader))
            reader.endArray()
        }
        JsonToken.STRING -> reader.nextString()
        JsonToken.NUMBER -> reader.nextString().let { it.toLongOrNull() ?: it.toDouble() }
        JsonToken.BOOLEAN -> reader.nextBoolean()
        else -> { reader.nextNull(); JSONObject.NULL }
    }
}

internal fun readIndexedGames(
    index: ByteArray,
    wanted: Set<String>,
    open: () -> InputStream,
    accept: (List<String>, JSONObject) -> Unit,
) {
    val rows = ByteBuffer.wrap(index).asIntBuffer()
    require(index.size % 12 == 0)
    val hashes = wanted.map(String::hashCode).sorted().toIntArray()
    var position = 0
    var input: DataInputStream? = null
    try {
        while (rows.hasRemaining()) {
            val hash = rows.get()
            val offset = rows.get()
            val length = rows.get()
            if (hashes.binarySearch(hash) < 0 || offset < position) continue
            val stream = input ?: DataInputStream(open().buffered()).also { input = it }
            while (position < offset) {
                val skipped = stream.skip((offset - position).toLong()).toInt()
                if (skipped <= 0) throw EOFException()
                position += skipped
            }
            val bytes = ByteArray(length)
            stream.readFully(bytes)
            position += length
            val game = JSONObject(bytes.toString(Charsets.UTF_8))
            val keys = game.getJSONArray("keys")
            val aliases = (0 until keys.length()).map { keys.getString(it) }
            if (aliases.any { it in wanted }) accept(aliases, game)
        }
    } finally {
        input?.close()
    }
}

internal fun physicalConsole(console: Console): String = when (console) {
    Console.THREE_DS -> "3ds"
    Console.DS -> "ds"
    Console.PS2 -> "ps2"
    Console.PSP -> "psp"
    Console.GAMECUBE -> "gc"
    Console.WII -> "wii"
    Console.SWITCH -> "switch"
    Console.NES -> "nes"
    Console.SNES -> "snes"
    Console.N64 -> "n64"
    else -> console.wireName
}
