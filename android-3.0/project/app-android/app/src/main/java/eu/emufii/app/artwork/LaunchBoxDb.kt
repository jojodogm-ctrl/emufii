package eu.emufii.app.artwork

import eu.emufii.app.appCatalogue

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Xml
import coil3.request.allowHardware
import coil3.toBitmap
import eu.emufii.app.library.Console
import eu.emufii.app.library.GameInfo
import eu.emufii.app.library.Rom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.zip.ZipInputStream

sealed interface LaunchBoxState {
    data object Missing : LaunchBoxState
    data class Downloading(val done: Long, val total: Long) : LaunchBoxState
    data class Indexing(val games: Int) : LaunchBoxState
    data class Ready(val games: Int, val at: Long) : LaunchBoxState
    data class Failed(val reason: String) : LaunchBoxState
}

class LbGame(
    val id: Long,
    val name: String,
    val released: String?,
    val overview: String?,
    val developer: String?,
    val publisher: String?,
    val genres: String?,
    val video: String?,
)

/**
 * The LaunchBox games database, kept on the device: its public dump (one zip, a 500 MB XML) is downloaded once,
 * read in a single streaming pass, and only Emufii's consoles and the useful image kinds are kept, some
 * tens of megabytes of SQLite. No account, no key; asked offline after that.
 */
object LaunchBoxDb {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var db: SQLiteDatabase? = null

    private val _state = MutableStateFlow<LaunchBoxState>(LaunchBoxState.Missing)
    val state: StateFlow<LaunchBoxState> = _state.asStateFlow()

    fun init(context: Context) {
        if (appCatalogue.release || db != null || job?.isActive == true) return
        val file = dbFile(context)
        if (!file.exists()) return
        runCatching { open(file) }.onSuccess {
            db = it
            _state.value = LaunchBoxState.Ready(count(it), file.lastModified())
        }
    }

    val ready: Boolean get() = db != null
    internal val packagingReady: Boolean get() = (db?.version ?: 0) >= PACKAGING_INDEX_VERSION

    /** Downloads and indexes, or refreshes; a second call while one runs does nothing. */
    fun update(context: Context) {
        if (appCatalogue.release || job?.isActive == true) return
        val app = context.applicationContext
        _state.value = LaunchBoxState.Downloading(0, 0)
        job = scope.launch {
            val zip = File(app.cacheDir, "launchbox-metadata.zip")
            val fresh = File(app.filesDir, "launchbox.db.new")
            try {
                download(zip)
                fresh.delete()
                val built = open(fresh)
                val games = index(zip, built)
                built.close()
                db?.close()
                db = null
                val file = dbFile(app)
                file.delete()
                fresh.renameTo(file)
                File(fresh.path + "-journal").delete()
                val opened = open(file)
                db = opened
                _state.value = LaunchBoxState.Ready(games, file.lastModified())
                // What the old index did not have is asked again.
                ArtworkStore.forgetMisses(app)
                GameArt.forgetMisses(app)
            } catch (e: Exception) {
                fresh.delete()
                _state.value = db?.let { LaunchBoxState.Ready(count(it), dbFile(app).lastModified()) }
                    ?: LaunchBoxState.Failed(e.message ?: e.javaClass.simpleName)
            } finally {
                zip.delete()
            }
        }
    }

    fun find(rom: Rom): LbGame? = find(rom.console, rom.artworkTitles)

    internal fun find(console: Console, titles: List<String>): LbGame? = titles.firstNotNullOfOrNull { find(console, it) }

    fun find(console: Console, title: String): LbGame? {
        return find(console, title, exactOnly = false)
    }

    internal fun regionalTitles(console: Console, title: String): List<String> {
        val d = db ?: return emptyList()
        val platform = platformOf(console) ?: return emptyList()
        fun owner(key: String): Long? = d.rawQuery(
            """SELECT id FROM games WHERE platform = ? AND norm = ?
               UNION SELECT n.id FROM names n JOIN games g ON g.id = n.id WHERE g.platform = ? AND n.norm = ?
               LIMIT 2""", arrayOf(platform, key, platform, key)
        ).use { c -> if (c.count == 1 && c.moveToFirst()) c.getLong(0) else null }

        return runCatching {
            val originalNames = d.version >= REGIONAL_NAMES_VERSION
            val keyOf: (String) -> String? = if (originalNames) ::regionalNameKey else ::legacyRegionalKey
            val wanted = keyOf(title).takeUnless { it.isNullOrEmpty() } ?: return emptyList()
            val id = owner(wanted) ?: return emptyList()
            val query = if (originalNames) "SELECT name FROM games WHERE id = ?1 UNION ALL SELECT name FROM names WHERE id = ?1"
                else "SELECT name FROM games WHERE id = ?1"
            val titles = d.rawQuery(query, arrayOf(id.toString())).use { c ->
                buildList { while (c.moveToNext()) add(c.getString(0)) }
            }
            titles.distinct().filter { candidate ->
                val key = keyOf(candidate)
                !key.isNullOrEmpty() && (key == wanted || owner(key) == id)
            }
        }.getOrDefault(emptyList())
    }

    // Older indexes kept only ASCII for aliases. A Japanese sequel could be indexed as just its number.
    internal fun legacyRegionalKey(title: String): String? {
        val letters = Normalizer.normalize(title, Normalizer.Form.NFD)
        if (letters.codePoints().anyMatch { it > 127 && Character.isLetterOrDigit(it) }) return null
        return norm(title).takeIf { key -> key.any { it in 'a'..'z' } }
    }

    private fun find(console: Console, title: String, exactOnly: Boolean): LbGame? {
        val d = db ?: return null
        val platform = platformOf(console) ?: return null
        val keyOf = if (d.version >= REGIONAL_NAMES_VERSION) ::regionalNameKey else ::norm
        val term = SteamGridDb.searchTerm(title)
        val wanted = keyOf(term)
        if (wanted.isEmpty()) return null
        val short = keyOf(term.split(" - ", ": ").first()).takeIf { !exactOnly && it != wanted && it.length >= 4 }
        // The exact name, then an alternate name, then both without the subtitle.
        val id = listOfNotNull(wanted, short).firstNotNullOfOrNull { n ->
            idWhere(d, "SELECT id FROM games WHERE platform = ? AND norm = ? LIMIT 1", platform, n)
                ?: idWhere(d, "SELECT g.id FROM names n JOIN games g ON g.id = n.id WHERE g.platform = ? AND n.norm = ? LIMIT 1", platform, n)
        } ?: (if (exactOnly) null else bySubtitle(d, platform, wanted, keyOf)) ?: return null
        d.rawQuery("SELECT name, released, overview, developer, publisher, genres, video FROM games WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (!c.moveToFirst()) return null
            return LbGame(id, c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5), c.getString(6))
        }
    }

    /** Image addresses of [kind] for the game, the player's region first when one is given. */
    fun images(game: LbGame, kind: String): List<String> {
        val d = db ?: return emptyList()
        return d.rawQuery("SELECT file FROM images WHERE id = ? AND type = ? ORDER BY CASE WHEN region IS NULL THEN 0 ELSE 1 END", arrayOf(game.id.toString(), kind)).use { c ->
            buildList { while (c.moveToNext()) add(IMAGE_BASE + c.getString(0)) }
        }
    }

    internal fun stageImages(game: LbGame, kind: String): List<String> {
        val d = db ?: return emptyList()
        return d.rawQuery("SELECT file, region FROM images WHERE id = ? AND type = ? ORDER BY rowid", arrayOf(game.id.toString(), kind)).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val file = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: continue
                    val rank = stageRegionRank(cursor.getString(1)) ?: continue
                    add(rank to IMAGE_BASE + file)
                }
            }.sortedBy { it.first }.map { it.second }
        }
    }

    internal fun stageRegionRank(region: String?): Int? = when (region.orEmpty().trim().lowercase()) {
        "" -> 0
        "europe", "eur", "eu" -> 1
        "united kingdom", "uk", "gb" -> 2
        "world", "worldwide", "ww" -> 3
        "north america", "united states", "usa", "us", "ntsc-u" -> 4
        "australia", "au", "canada", "ca", "oceania" -> 5
        else -> null
    }

    /** Preserve the original cartridge photograph and provenance; it is not a label scan. */
    internal fun physicalCandidates(rom: Rom): Map<String, List<PhysicalAsset>> {
        val d = db ?: return emptyMap()
        val game = rom.artworkTitles.firstNotNullOfOrNull { find(rom.console, it, exactOnly = true) } ?: return emptyMap()
        val types = mapOf("Box - Front" to ("front" to "box-front"), "Box - Back" to ("back" to "box-back"),
            "Box - Spine" to ("spine" to "box-spine"), "Box - Full" to ("full" to "box-full"),
            "Cart - Front" to ("media" to "cartridge-photo"), "Disc" to ("media" to "disc-scan"))
        val cartridge = rom.console in setOf(Console.DS, Console.THREE_DS, Console.SWITCH)
        val results = mutableMapOf<String, MutableList<PhysicalAsset>>()
        d.rawQuery("SELECT type, file, region FROM images WHERE id = ? ORDER BY type, region, file", arrayOf(game.id.toString())).use { cursor ->
            while (cursor.moveToNext()) {
                val (slot, type) = types[cursor.getString(0)] ?: continue
                if (slot == "media" && (type == "cartridge-photo") != cartridge) continue
                val file = cursor.getString(1) ?: continue
                if (file.isBlank() || '/' in file || '\\' in file || ':' in file) continue
                results.getOrPut(slot) { mutableListOf() }.add(PhysicalAsset(IMAGE_BASE + file, type, cursor.getString(2),
                    source = org.json.JSONObject().put("provider", "launchbox").put("id", game.id)
                        .put("pageUrl", "https://gamesdb.launchbox-app.com/games/details/${game.id}")))
            }
        }
        return results
    }

    fun info(game: LbGame): GameInfo = GameInfo(
        description = game.overview,
        developer = game.developer,
        publisher = game.publisher,
        released = game.released,
        genre = game.genres?.split(';')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() },
        screenshots = images(game, SCREENSHOT).take(SCREENSHOTS_KEPT),
        video = game.video,
    )

    private fun platformOf(console: Console): String? = when (console) {
        Console.THREE_DS -> "Nintendo 3DS"
        Console.DS -> "Nintendo DS"
        Console.PSP -> "Sony PSP"
        Console.PS2 -> "Sony Playstation 2"
        Console.SWITCH -> "Nintendo Switch"
        Console.GAMECUBE -> "Nintendo GameCube"
        Console.WII -> "Nintendo Wii"
        Console.NES -> "Nintendo Entertainment System"
        Console.SNES -> "Super Nintendo Entertainment System"
        Console.N64 -> "Nintendo 64"
        Console.GB -> "Nintendo Game Boy"
        Console.GBC -> "Nintendo Game Boy Color"
        Console.GBA -> "Nintendo Game Boy Advance"
        Console.PS1 -> "Sony Playstation"
        Console.MASTER_SYSTEM -> "Sega Master System"
        Console.MEGA_DRIVE -> "Sega Genesis"
        Console.GAME_GEAR -> "Sega Game Gear"
        Console.SATURN -> "Sega Saturn"
        Console.DREAMCAST -> "Sega Dreamcast"
        Console.NEO_GEO -> "SNK Neo Geo AES"
        Console.FDS -> "Nintendo Famicom Disk System"
        Console.WII_U -> "Nintendo Wii U"
        Console.PS3 -> "Sony Playstation 3"
        Console.SEGA_CD -> "Sega CD"
        Console.SEGA_32X -> "Sega 32X"
        Console.NGP -> "SNK Neo Geo Pocket"
        Console.NGPC -> "SNK Neo Geo Pocket Color"
        Console.NEO_GEO_CD -> "SNK Neo Geo CD"
        Console.ARCADE -> "Arcade"
        Console.NAOMI -> "Sega Naomi"
        Console.ATOMISWAVE -> "Sammy Atomiswave"
        Console.XBOX -> "Microsoft Xbox"
        Console.XBOX_360 -> "Microsoft Xbox 360"
        Console.PS_VITA -> "Sony Playstation Vita"
        Console.DOS -> "MS-DOS"
        Console.SCUMMVM -> "ScummVM"
        Console.WINDOWS -> "Windows"
    }

    private fun download(target: File) {
        val conn = (URL(SOURCE).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
        }
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            var done = 0L
            var shown = 0L
            conn.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (done - shown > (1 shl 20)) {
                            shown = done
                            _state.value = LaunchBoxState.Downloading(done, total)
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    /** One pass: games come first in the dump, then alternate names, then images; ids not kept are skipped. */
    private fun index(zip: File, d: SQLiteDatabase): Int {
        val platforms = Console.entries.mapNotNull(::platformOf).toSet()
        val kept = HashSet<Long>()
        _state.value = LaunchBoxState.Indexing(0)
        ZipInputStream(zip.inputStream().buffered(1 shl 16)).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: error("Metadata.xml missing")
                if (entry.name == "Metadata.xml") break
            }
            val parser = Xml.newPullParser().apply { setInput(zin, "UTF-8") }
            val fields = HashMap<String, String>()
            var record: String? = null
            var field: String? = null
            d.beginTransaction()
            try {
                while (true) {
                    when (parser.next()) {
                        XmlPullParser.END_DOCUMENT -> break
                        XmlPullParser.START_TAG -> when {
                            parser.depth == 2 -> { record = parser.name; fields.clear() }
                            parser.depth == 3 -> field = parser.name
                        }
                        XmlPullParser.TEXT -> field?.let { fields[it] = (fields[it] ?: "") + parser.text }
                        XmlPullParser.END_TAG -> when (parser.depth) {
                            3 -> field = null
                            2 -> {
                                when (record) {
                                    "Game" -> if (fields["Platform"] in platforms) addGame(d, fields, kept)
                                    "GameAlternateName" -> addName(d, fields, kept)
                                    "GameImage" -> addImage(d, fields, kept)
                                }
                                record = null
                            }
                        }
                    }
                }
                d.version = REGIONAL_NAMES_VERSION
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
        return kept.size
    }

    private fun addGame(d: SQLiteDatabase, f: Map<String, String>, kept: MutableSet<Long>) {
        val id = f["DatabaseID"]?.trim()?.toLongOrNull() ?: return
        val name = f["Name"]?.trim().orEmpty()
        if (name.isEmpty()) return
        d.insert("games", null, ContentValues().apply {
            put("id", id)
            put("platform", f["Platform"]?.trim())
            put("name", name)
            put("norm", regionalNameKey(name))
            put("released", (f["ReleaseDate"] ?: f["ReleaseYear"])?.trim()?.take(10))
            put("overview", f["Overview"]?.trim())
            put("developer", f["Developer"]?.trim())
            put("publisher", f["Publisher"]?.trim())
            put("genres", f["Genres"]?.trim())
            put("video", f["VideoURL"]?.trim())
        })
        kept += id
        if (kept.size % 500 == 0) _state.value = LaunchBoxState.Indexing(kept.size)
    }

    private fun addName(d: SQLiteDatabase, f: Map<String, String>, kept: Set<Long>) {
        val id = f["DatabaseID"]?.trim()?.toLongOrNull() ?: return
        if (id !in kept) return
        val name = f["AlternateName"]?.trim()?.takeIf { it.isNotEmpty() } ?: return
        d.insert("names", null, ContentValues().apply {
            put("id", id)
            put("name", name)
            put("norm", regionalNameKey(name))
        })
    }

    private fun addImage(d: SQLiteDatabase, f: Map<String, String>, kept: Set<Long>) {
        val id = f["DatabaseID"]?.trim()?.toLongOrNull() ?: return
        if (id !in kept) return
        val type = f["Type"]?.trim() ?: return
        if (type !in KINDS) return
        d.insert("images", null, ContentValues().apply {
            put("id", id)
            put("type", type)
            put("file", f["FileName"]?.trim())
            put("region", f["Region"]?.trim())
        })
    }

    private fun open(file: File): SQLiteDatabase = SQLiteDatabase.openOrCreateDatabase(file, null).apply {
        execSQL("CREATE TABLE IF NOT EXISTS games (id INTEGER PRIMARY KEY, platform TEXT, name TEXT, norm TEXT, released TEXT, overview TEXT, developer TEXT, publisher TEXT, genres TEXT, video TEXT)")
        execSQL("CREATE INDEX IF NOT EXISTS games_norm ON games (platform, norm)")
        execSQL("CREATE TABLE IF NOT EXISTS names (id INTEGER, norm TEXT, name TEXT)")
        execSQL("CREATE INDEX IF NOT EXISTS names_norm ON names (norm)")
        if (version == 0) execSQL("CREATE INDEX IF NOT EXISTS names_id ON names (id)")
        execSQL("CREATE TABLE IF NOT EXISTS images (id INTEGER, type TEXT, file TEXT, region TEXT)")
        execSQL("CREATE INDEX IF NOT EXISTS images_id ON images (id, type)")
    }

    private fun count(d: SQLiteDatabase): Int = d.rawQuery("SELECT COUNT(*) FROM games", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** The one game of the platform whose name ends, after its series, with the title a dump was named by. */
    private fun bySubtitle(d: SQLiteDatabase, platform: String, wanted: String, keyOf: (String) -> String): Long? {
        if (!SteamGridDb.distinctive(wanted)) return null
        val found = ArrayList<Long>()
        d.rawQuery("SELECT id, name FROM games WHERE platform = ? AND norm LIKE ? LIMIT 20", arrayOf(platform, "% $wanted")).use { c ->
            while (c.moveToNext()) if (SteamGridDb.subtitles(c.getString(1)).any { keyOf(it) == wanted }) found += c.getLong(0)
        }
        return found.singleOrNull()
    }

    private fun idWhere(d: SQLiteDatabase, sql: String, vararg args: String): Long? =
        d.rawQuery(sql, args).use { if (it.moveToFirst()) it.getLong(0) else null }

    private fun dbFile(context: Context) = File(context.applicationContext.filesDir, "launchbox.db")

    /**
     * A hero that is a render on a white page: the stage cropped it into a white screen with a figure on it. Of 160
     * LaunchBox fan arts in the index sampled on 2026-11-06, 7 had half their border white, all 7 such renders;
     * SteamGridDB has them too (Final Fantasy Crystal Chronicles: Echoes of Time). Unreadable or offline reads as a
     * real background.
     */
    suspend fun isWhitePage(context: Context, url: String): Boolean = runCatching {
        val request = coil3.request.ImageRequest.Builder(context.applicationContext).data(url).size(WHITE_W * 4, WHITE_H * 4)
            .allowHardware(false).memoryCachePolicy(coil3.request.CachePolicy.DISABLED).build()
        val result = coil3.SingletonImageLoader.get(context.applicationContext).execute(request) as? coil3.request.SuccessResult
            ?: return@runCatching false
        val small = android.graphics.Bitmap.createScaledBitmap(result.image.toBitmap(), WHITE_W, WHITE_H, true)
        val pixels = IntArray(WHITE_W * WHITE_H)
        small.getPixels(pixels, 0, WHITE_W, 0, 0, WHITE_W, WHITE_H)
        whiteBorder(pixels, WHITE_W, WHITE_H)
    }.getOrDefault(false)

    /** Half the two outer rings near white, every channel at 235 or more. */
    internal fun whiteBorder(pixels: IntArray, width: Int, height: Int): Boolean {
        var border = 0
        var white = 0
        for (y in 0 until height) for (x in 0 until width) {
            if (x in 2 until width - 2 && y in 2 until height - 2) continue
            border++
            val p = pixels[y * width + x]
            if (minOf(p shr 16 and 0xFF, p shr 8 and 0xFF, p and 0xFF) >= 235) white++
        }
        return border > 0 && white * 2 >= border
    }

    /** Accents, case and punctuation out, "&" read as "and": "Pokémon: Black & White" and "pokemon black and white" meet. */
    internal fun norm(name: String): String =
        Normalizer.normalize(name, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .replace("&", " and ")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .removePrefix("the ")

    private val latinMarks = Regex("""(\p{sc=Latin})\p{M}+""")
    private val nameSeparators = Regex("""[^\p{L}\p{M}\p{N}]+""")

    internal fun regionalNameKey(name: String): String {
        val decomposed = Normalizer.normalize(name, Normalizer.Form.NFD)
        return Normalizer.normalize(latinMarks.replace(decomposed, "$1"), Normalizer.Form.NFC)
            .lowercase()
            .replace("&", " and ")
            .replace(nameSeparators, " ")
            .trim()
            .removePrefix("the ")
    }

    const val HERO = "Fanart - Background"
    const val LOGO = "Clear Logo"
    const val COVER = "Box - Front"
    const val SCREENSHOT = "Screenshot - Gameplay"
    private val KINDS = setOf(HERO, LOGO, COVER, SCREENSHOT, "Square", "Icon", "Screenshot - Game Title",
        "Box - Back", "Box - Spine", "Box - Full", "Disc", "Cart - Front")

    private const val SOURCE = "https://gamesdb.launchbox-app.com/Metadata.zip"
    private const val IMAGE_BASE = "https://images.launchbox-app.com/"
    private const val SCREENSHOTS_KEPT = 6
    // 2: ten more platforms; 3: thirteen more; 4: three more; 5: Windows. The index keeps only the games of the consoles known when it is built, so one built
    // before a console was added holds none of its games, and every search for them is a miss.
    private const val PACKAGING_INDEX_VERSION = 5
    private const val REGIONAL_NAMES_VERSION = 6
    private const val WHITE_W = 32
    private const val WHITE_H = 18
}
