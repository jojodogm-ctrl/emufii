package eu.emufii.app.artwork

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

data class SgdbGame(val id: Int, val name: String)

data class SgdbIcon(val url: String, val thumb: String, val px: Int, val width: Int = 0, val height: Int = 0, val score: Int = 0)

internal class SteamGridDbHttpError(val status: Int) : IOException("SteamGridDB HTTP $status")

object SteamGridDb {

    const val API_KEY_URL = "https://www.steamgriddb.com/profile/preferences/api"
    private const val BASE = "https://www.steamgriddb.com/api/v2"
    private const val TIMEOUT_MS = 6000
    private const val FILTERS = "types=static&nsfw=false&humor=false&epilepsy=false"
    private const val COVERS = "&dimensions=600x900,342x482,660x930,512x512,1024x1024"
    private const val BANNERS = "&dimensions=460x215,920x430"

    private const val MIN_PX = 128
    private val matches = object : LinkedHashMap<String, Int>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>) = size > 512
    }
    private val searches = Array(32) { Mutex() }

    internal suspend fun coverUrl(titles: List<String>, apiKey: String, available: (String) -> Boolean): String? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext null
        val gameId = searchGameId(titles, apiKey) ?: return@withContext null
        clean(assetItems("grids", gameId, apiKey, COVERS)).firstOrNull(available) ?: bestIconUrl(gameId, apiKey, available)
    }

    suspend fun searchGames(titles: List<String>, apiKey: String): List<SgdbGame> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) return@withContext emptyList()
            var suggestions = emptyList<SgdbGame>()
            for (title in titles.filter { it.isNotBlank() }.distinctBy(::normalizedTitle)) {
                val games = search(title, apiKey)
                val match = matchGame(title, games)
                if (match != null) return@withContext listOf(match) + games.filter { it.id != match.id }
                if (suggestions.isEmpty()) suggestions = games
            }
            suggestions
        }

    private suspend fun iconImages(gameId: Int, apiKey: String): List<SgdbIcon> =
        assets("icons", gameId, apiKey).sortedByDescending { it.px }

    suspend fun icons(gameId: Int, apiKey: String): List<SgdbIcon> =
        iconImages(gameId, apiKey).ifEmpty { assets("grids", gameId, apiKey, COVERS) }

    suspend fun covers(gameId: Int, apiKey: String): List<SgdbIcon> =
        assets("grids", gameId, apiKey, COVERS).ifEmpty { iconImages(gameId, apiKey) }

    /** Heroes and logos for the image studio, in the API's order, English or wordless ones first. */
    suspend fun heroes(gameId: Int, apiKey: String): List<SgdbIcon> {
        val heroes = assets("heroes", gameId, apiKey)
        val banners = try {
            assets("grids", gameId, apiKey, BANNERS)
        } catch (error: IOException) {
            if (heroes.isEmpty()) throw error
            return heroes
        }
        return (heroes + banners).distinctBy { it.url }
    }

    suspend fun logos(gameId: Int, apiKey: String): List<SgdbIcon> = assets("logos", gameId, apiKey)

    private fun assetItems(kind: String, gameId: Int, apiKey: String, dimensions: String = ""): List<JSONObject> =
        get("$BASE/$kind/game/$gameId?$FILTERS$dimensions", apiKey)?.getJSONArray("data")?.let(::items).orEmpty()

    private suspend fun assets(kind: String, gameId: Int, apiKey: String, dimensions: String = ""): List<SgdbIcon> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) return@withContext emptyList()
            assetItems(kind, gameId, apiKey, dimensions).filterNot(::flagged).sortedBy { !english(it) }.mapNotNull(::icon)
        }

    /**
     * The stage's heroes or logos for a title, best first, empty when SteamGridDB has none fit to show. Throws
     * [IOException] when it could not be asked, so the caller does not record a miss for a game it never looked up.
     */
    internal suspend fun stageUrl(kind: String, titles: List<String>, apiKey: String, select: suspend (List<String>) -> String?): String? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext null
        val gameId = searchGameId(titles, apiKey) ?: return@withContext null
        select(clean(assetItems(kind, gameId, apiKey))) ?:
            if (kind == "heroes") select(clean(assetItems("grids", gameId, apiKey, BANNERS))) else null
    }

    internal fun clean(items: List<JSONObject>): List<String> =
        items.asSequence()
            .filter { english(it) && !flagged(it) }
            .sortedBy { it.isNull("language") || it.optString("language").isBlank() }
            .map { it.optString("url") }
            .filter { it.startsWith("https://") }
            .toList()

    /**
     * English art first, then untagged art, in the API's order and without flagged assets. Every score and vote read 0 on 2026-11-06, so ranking by
     * score fell through to the largest picture: on the Thor's 76 matched games that picked a Russian, Japanese,
     * Portuguese, French or DMCA-removed logo for 10, the API's own order for 3, none removed.
     */
    internal fun pick(items: List<JSONObject>): String? = clean(items).firstOrNull()

    /** "en", or no language given. */
    internal fun english(item: JSONObject): Boolean = item.isNull("language") ||
        item.optString("language").trim().let { it.isEmpty() || it.equals("en", ignoreCase = true) }

    /**
     * A DMCA takedown keeps the asset listed, `lock` true and its URL ending in "?", and the CDN answers 200 with a
     * black "This asset has been removed" picture (31 of 499 heroes and logos sampled, every one locked that way).
     */
    internal fun flagged(item: JSONObject): Boolean =
        item.optBoolean("nsfw") || item.optBoolean("humor") || item.optBoolean("epilepsy") || item.optBoolean("lock") ||
            item.optString("url").endsWith("?")

    private fun items(data: JSONArray): List<JSONObject> = (0 until data.length()).mapNotNull { data.optJSONObject(it) }

    private fun icon(item: JSONObject): SgdbIcon? {
        val link = item.optString("url").takeIf { it.startsWith("https://") } ?: return null
        val w = item.optInt("width", 0)
        val h = item.optInt("height", 0)
        val thumb = item.optString("thumb").takeIf { it.startsWith("https://") } ?: link
        return SgdbIcon(url = link, thumb = thumb, px = minOf(w, h), width = w, height = h, score = item.optInt("score", 0))
    }

    private fun search(title: String, apiKey: String): List<SgdbGame> {
        val query = URLEncoder.encode(searchTerm(title), "UTF-8").replace("+", "%20")
        val data = get("$BASE/search/autocomplete/$query", apiKey)?.optJSONArray("data") ?: return emptyList()
        return items(data).mapNotNull { item ->
            val id = item.optInt("id").takeIf { it != 0 } ?: return@mapNotNull null
            SgdbGame(id, item.optString("name").ifBlank { "#$id" })
        }
    }

    private suspend fun searchGameId(titles: List<String>, apiKey: String): Int? =
        titles.filter { it.isNotBlank() }.distinctBy(::normalizedTitle).firstNotNullOfOrNull { title ->
            val name = normalizedTitle(title)
            searches[Math.floorMod(name.hashCode(), searches.size)].withLock {
                synchronized(matches) { matches[name] } ?: matchGame(title, search(title, apiKey))?.id?.also {
                    synchronized(matches) { matches[name] = it }
                }
            }
        }

    /**
     * The game named exactly as the title, accents and punctuation aside, or none: the other answers are fan hacks and
     * neighbours ("Pokémon Sun Ruby", "Pokémon Photonic Sun"), and a wrong game's art is worse than the title in letters.
     */
    internal fun matchGame(title: String, games: List<SgdbGame>): SgdbGame? {
        val wanted = normalizedTitle(title)
        games.firstOrNull { normalizedTitle(it.name) == wanted }?.let { return it }
        // A dump named by the subtitle alone ("The Wind Waker HD" for "The Legend of Zelda: The Wind Waker HD"):
        // taken when one game only ends with it after its series, never among several.
        if (!distinctive(wanted)) return null
        return games.filter { game -> subtitles(game.name).any { normalizedTitle(it).removePrefix("the ") == wanted.removePrefix("the ") } }
            .singleOrNull()
    }

    /** What follows each `: ` or ` - ` of a name: the subtitles a dump may be named by. */
    internal fun subtitles(name: String): List<String> =
        Regex(""":\s+|\s+-\s+""").findAll(name).map { name.substring(it.range.last + 1).trim() }.filter { it.isNotEmpty() }.toList()

    /** Two words at least, or a long one: "Gold" or "2" would match half a series. */
    internal fun distinctive(normalized: String): Boolean =
        normalized.removePrefix("the ").let { it.length >= 8 && (it.contains(' ') || it.length >= 12) }

    /** Size first, rating breaks ties; English or wordless only. */
    private fun bestIconUrl(gameId: Int, apiKey: String, available: (String) -> Boolean): String? {
        return assetItems("icons", gameId, apiKey).filter { english(it) && !flagged(it) }.mapNotNull(::icon).filter { it.px >= MIN_PX }
            .sortedWith(compareByDescending<SgdbIcon> { it.px }.thenByDescending { it.score })
            .firstOrNull { available(it.url) }?.url
    }

    /**
     * Strips dump tags like (USA), [!], (Rev 1); keeps console suffixes such as 3D. A dump sorts on the name and
     * writes the article after it ("Legend of Zelda, The - The Minish Cap"): no source lists the game that way.
     */
    internal fun searchTerm(title: String): String =
        title
            .replace(Regex("""[\(\[][^)\]]*[\)\]]"""), " ")
            .replace(Regex("""[._]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .replace(TRAILING_ARTICLE) { "${it.groupValues[2]} ${it.groupValues[1]}" }

    private val TRAILING_ARTICLE = Regex("""^(.+?), (The|A|An|Le|La|Les|Der|Die|Das|El|Los|Las|Il)(?= - |$)""")

    internal fun normalizedTitle(title: String): String = Normalizer
        .normalize(searchTerm(title), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase()
        .replace("&", " and ")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

    internal fun isArtworkUrl(url: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull()?.trimEnd('.') ?: return false
        return host.equals("steamgriddb.com", ignoreCase = true) || host.endsWith(".steamgriddb.com", ignoreCase = true)
    }

    internal fun response(code: Int, readBody: () -> String): JSONObject? {
        if (code == HttpURLConnection.HTTP_NOT_FOUND) return null
        if (code != HttpURLConnection.HTTP_OK) throw SteamGridDbHttpError(code)
        val result = try {
            JSONObject(readBody())
        } catch (error: JSONException) {
            throw IOException("Invalid SteamGridDB response", error)
        }
        if (!result.optBoolean("success", true) || result.optJSONArray("data") == null) {
            throw IOException("Invalid SteamGridDB response")
        }
        return result
    }

    /** Null means the API confirmed there is no match. */
    private fun get(url: String, apiKey: String): JSONObject? {
        if (apiKey.any { it !in '!'..'~' }) throw IOException("Invalid SteamGridDB API key")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", ART_USER_AGENT)
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        return try {
            response(conn.responseCode) { conn.inputStream.bufferedReader().use { it.readText() } }
        } finally {
            conn.disconnect()
        }
    }
}
