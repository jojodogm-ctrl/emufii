package eu.emufii.app.artwork

import android.content.Context
import androidx.collection.LruCache
import androidx.core.content.edit
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

internal object IiDb {
    enum class Slot(vararg val types: String) {
        TILE("icon", "boxart", "iisu_boxart"),
        COVER("boxart", "iisu_boxart"),
        BACKGROUND("banner", "hero"),
        LOGO("logo"),
        SCREENSHOTS("screenshot"),
    }

    private val types = Slot.entries.flatMap { it.types.toList() }.distinct()
    private val client = OkHttpClient.Builder().followRedirects(false).callTimeout(8, TimeUnit.SECONDS).build()
    private val requests = Mutex()
    private val misses = LruCache<String, Long>(256)
    private var retryAt = 0L
    private var rejectedKey: String? = null
    private var rejectedUntil = 0L
    @Volatile private var key: String? = null
    private val _keyRevision = MutableStateFlow(0)
    val keyRevision = _keyRevision.asStateFlow()

    internal fun <T> withCurrentKeyRevision(revision: Int, action: () -> T): T? = synchronized(this) {
        if (_keyRevision.value == revision) action() else null
    }

    @Synchronized
    private fun apiKey(context: Context): String = key ?: IiDbKey(context).read().also { key = it }

    fun enabled(context: Context): Boolean = apiKey(context).isNotEmpty()

    @Synchronized
    fun setKey(context: Context, value: String): Boolean {
        val clean = value.trim()
        if (clean == apiKey(context)) return true
        if (!IiDbKey(context).write(clean)) return false
        key = clean
        misses.evictAll()
        _keyRevision.update { it + 1 }
        return true
    }

    fun known(context: Context, rom: Rom, slot: Slot): List<String> =
        if (enabled(context)) cached(context, Lookup.of(rom))?.urls(slot).orEmpty() else emptyList()

    fun freshMedia(context: Context, rom: Rom, slot: Slot): List<String> =
        if (enabled(context)) cached(context, Lookup.of(rom))
            ?.takeIf { it.optLong("expires") > System.currentTimeMillis() }
            ?.urls(slot).orEmpty() else emptyList()

    suspend fun tile(context: Context, rom: Rom): String? {
        val revision = _keyRevision.value
        val candidates = media(context, rom, Slot.TILE)
        if (candidates.isEmpty()) return null
        val loader = SingletonImageLoader.get(context)
        return withTimeoutOrNull(5_000) {
            candidates.firstOrNull { url ->
                if (_keyRevision.value != revision) return@withTimeoutOrNull null
                val request = ImageRequest.Builder(context).data(url).size(192).build()
                loader.execute(request) is SuccessResult
            }
        }?.takeIf { _keyRevision.value == revision }
    }

    suspend fun media(context: Context, rom: Rom, slot: Slot): List<String> =
        media(context, Lookup.of(rom), slot)

    suspend fun media(context: Context, title: String, console: Console, slot: Slot): List<String> =
        media(context, Lookup(console, SteamGridDb.searchTerm(title)), slot)

    private suspend fun media(context: Context, lookup: Lookup, slot: Slot): List<String> {
        val revision = _keyRevision.value
        val credential = apiKey(context)
        if (credential.isBlank() || lookup.title.isBlank()) return emptyList()
        return withContext(Dispatchers.IO) {
            val kept = cached(context, lookup)
            if (kept != null && kept.optLong("expires") > System.currentTimeMillis()) {
                return@withContext withCurrentKeyRevision(revision) { kept.urls(slot) }.orEmpty()
            }
            requests.withLock {
                if (_keyRevision.value != revision) return@withLock emptyList()
                val stored = cached(context, lookup)
                val now = System.currentTimeMillis()
                cachedAnswer(stored, slot, now, retryAfter(lookup, credential))?.let {
                    return@withLock withCurrentKeyRevision(revision) { it }.orEmpty()
                }
                val result = try {
                    resolve(lookup, credential, revision)
                } catch (_: IOException) {
                    withCurrentKeyRevision(revision) { retryAt = System.currentTimeMillis() + ERROR_TTL }
                    null
                } catch (_: JSONException) {
                    withCurrentKeyRevision(revision) { retryAt = System.currentTimeMillis() + ERROR_TTL }
                    null
                }
                withCurrentKeyRevision(revision) {
                    if (result == null) return@withCurrentKeyRevision stored?.urls(slot).orEmpty()
                    if (result.length() == 0) {
                        misses.put(lookup.cacheKey, now + MISS_TTL)
                        prefs(context).edit { remove(lookup.cacheKey) }
                    } else {
                        result.put("expires", now + ASSET_TTL)
                        prefs(context).edit { putString(lookup.cacheKey, result.toString()) }
                    }
                    result.urls(slot)
                }.orEmpty()
            }
        }
    }

    private fun resolve(lookup: Lookup, key: String, revision: Int): JSONObject? {
        val base = JSONObject()
            .put("title", lookup.title.take(500))
            .put("title_match", "exact")
            .put("preferred_console", lookup.console.wireName)
            .put("preferred_artwork_console", lookup.console.wireName)
            .put("artwork", "recommended")
            .put("slots", JSONArray(types))
            .put("candidates_per_slot", 3)
            .put("include", JSONArray(listOf("game", "parent_metadata")))
        lookup.region?.let { base.put("preferred_region", it) }
        val identity = lookup.identity
        if (identity != null) base.put("identity", identity)
        val matched = post(base, key, revision) ?: return null
        return if (identity != null && matched.optJSONObject("match")?.optString("status") == "not_found") {
            post(base.apply { remove("identity") }, key, revision)?.let { select(it, lookup.console) }
        } else select(matched, lookup.console)
    }

    private fun post(payload: JSONObject, key: String, revision: Int): JSONObject? {
        if (_keyRevision.value != revision) return null
        val request = Request.Builder()
            .url("https://iidb-api.iisu.network/api/v1/resolve")
            .header("X-API-Key", key)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return client.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
                val body = response.body ?: throw IOException("Missing iiDB response")
                return@use JSONObject(body.string())
            }
            withCurrentKeyRevision(revision) {
                when (response.code) {
                    401, 403 -> {
                        rejectedKey = key
                        rejectedUntil = System.currentTimeMillis() + ERROR_TTL
                    }
                    429 -> retryAt = System.currentTimeMillis() +
                        (response.header("Retry-After")?.toLongOrNull() ?: 60L).coerceIn(1L, 86_400L) * 1000
                    else -> retryAt = System.currentTimeMillis() + ERROR_TTL
                }
            }
            null
        }
    }

    internal fun select(response: JSONObject, console: Console): JSONObject? {
        val match = response.optJSONObject("match") ?: return null
        when (match.optString("status")) {
            "needs_choice", "not_found" -> return JSONObject()
            "matched" -> Unit
            else -> return null
        }
        val parent = match.optJSONObject("parent") ?: return null
        if (parent.optInt("id") <= 0) return null
        if (response.optString("artwork_status") == "blocked") return null
        val game = match.optJSONObject("game")
        val releasePlatform = listOfNotNull(game?.text("console_id"), game?.text("platform_name"))
        val platforms = releasePlatform.ifEmpty { listOfNotNull(parent.text("primary_platform")) }
        val samePlatform = platforms.any { matches(console, it) }
        val artwork = response.optJSONObject("artwork") ?: return JSONObject()
        val out = JSONObject()
        for (type in types) {
            val options = artwork.optJSONArray(type) ?: continue
            val urls = (0 until options.length()).mapNotNull { index ->
                val asset = options.optJSONObject(index) ?: return@mapNotNull null
                if (asset.text("type") != type) return@mapNotNull null
                val platform = asset.text("console_id")
                if (!(platform?.let { matches(console, it) } ?: samePlatform)) return@mapNotNull null
                asset.text("url")?.let(::artworkUrl)
            }.distinct()
            if (urls.isNotEmpty()) out.put(type, JSONArray(urls))
        }
        return out
    }

    private fun matches(console: Console, value: String): Boolean {
        fun compact(name: String) = name.lowercase().filter(Char::isLetterOrDigit)
        val id = compact(value)
        if (id == compact(console.wireName) || id == compact(console.label)) return true
        return id in when (console) {
            Console.DS -> setOf("nintendods", "nintendonds", "nds")
            Console.THREE_DS -> setOf("nintendo3ds", "newnintendo3ds", "n3ds")
            Console.SWITCH -> setOf("nintendoswitch", "nsw")
            Console.GAMECUBE -> setOf("nintendogamecube", "gc", "ngc")
            Console.WII -> setOf("nintendowii")
            Console.WII_U -> setOf("nintendowiiu")
            Console.PSP -> setOf("playstationportable", "sonyplaystationportable")
            Console.PS1 -> setOf("playstation1", "sonyplaystation", "ps1")
            Console.PS2 -> setOf("playstation2", "sonyplaystation2")
            Console.PS3 -> setOf("playstation3", "sonyplaystation3")
            Console.PS_VITA -> setOf("playstationvita", "sonyplaystationvita", "psvita")
            Console.NES -> setOf("nintendoentertainmentsystem", "nintendones", "famicom")
            Console.SNES -> setOf("supernintendoentertainmentsystem", "nintendosnes", "snesna", "superfamicom")
            Console.GBA -> setOf("nintendogba", "nintendogameboyadvance", "gameboyadvance")
            Console.GB -> setOf("nintendogb", "nintendogameboy")
            Console.GBC -> setOf("nintendogbc", "nintendogameboycolor")
            Console.N64 -> setOf("nintendon64")
            Console.MASTER_SYSTEM -> setOf("segamastersystem", "sms")
            Console.MEGA_DRIVE -> setOf("segamegadrive", "segagenesis", "genesis")
            Console.SATURN -> setOf("segasaturn")
            Console.DREAMCAST -> setOf("segadreamcast", "dc")
            Console.GAME_GEAR -> setOf("segagamegear", "gg")
            Console.SEGA_CD -> setOf("segacd", "segamegacd")
            Console.WINDOWS -> setOf("pc", "desktop", "microsoftwindows")
            else -> emptySet()
        }
    }

    internal data class Lookup(
        val console: Console,
        val title: String,
        val region: String? = null,
        val identity: JSONObject? = null,
    ) {
        val cacheKey get() = JSONArray(listOf(console.wireName, title, region, identity)).toString()

        companion object {
            fun of(rom: Rom): Lookup {
                val title = if (rom.ownName) rom.displayName.trim() else SteamGridDb.searchTerm(rom.artworkTitle)
                val region = physicalRegion(physicalRomRegion(rom))?.let {
                    when (it) {
                        "WORLD", "US", "EU", "JP", "AU", "ASIA", "BR", "CA", "CN", "FR", "DE", "IT", "KR", "MX", "NL", "ES", "SE", "TW" -> it
                        "UK" -> "United Kingdom"
                        else -> null
                    }
                }
                return Lookup(rom.console, title, region,
                    if (rom.ownName) null else identityOf(rom.console, rom.productCode, rom.titleIdHex))
            }

            internal fun identityOf(console: Console, productCode: String?, titleIdHex: String?): JSONObject? {
                fun identity(kind: String, namespace: String, value: String?) = value?.let {
                    JSONObject().put("kind", kind).put("namespace", namespace).put("value", it)
                }
                val code = productCode?.trim()?.uppercase()
                val serial = code?.removePrefix("PSP-")?.takeIf { it.matches(Regex("[A-Z]{4}[-_ ]?[0-9]{3}[.]?[0-9]{2}")) }
                return when (console) {
                    Console.DS -> identity("game_code", "nintendo-nds.header-game-code",
                        code?.removePrefix("NDS-")?.substringBefore('-')?.takeIf { it.matches(Regex("[A-Z0-9]{4}")) })
                    Console.PSP -> identity("disc_serial", "playstation-portable.disc-serial", serial)
                    Console.PS1 -> identity("disc_serial", "playstation.disc-serial", serial)
                    Console.PS2 -> identity("disc_serial", "playstation-2.disc-serial", serial)
                    Console.GAMECUBE, Console.WII, Console.WII_U -> identity("product_code",
                        if (console == Console.WII_U) "nintendo-wii-u.disc-id" else "nintendo-${console.wireName}.disc-id",
                        code?.takeIf { it.matches(Regex("[A-Z0-9]{6}")) })
                    Console.THREE_DS, Console.SWITCH -> identity("title_id",
                        if (console == Console.THREE_DS) "nintendo-3ds.program-id" else "nintendo-switch.title-id",
                        titleIdHex?.takeIf { it.matches(Regex("[0-9a-fA-F]{16}")) })
                    else -> null
                }
            }
        }
    }

    private fun retryAfter(lookup: Lookup, credential: String): Long =
        maxOf(retryAt, misses[lookup.cacheKey] ?: 0L, if (credential == rejectedKey) rejectedUntil else 0L)

    // A null answer allows a lookup. An empty answer keeps a known miss out of the background queue.
    internal fun cachedAnswer(stored: JSONObject?, slot: Slot, now: Long, retryAfter: Long): List<String>? {
        if (now < retryAfter || (stored?.optLong("expires") ?: 0L) > now) return stored?.urls(slot).orEmpty()
        return null
    }

    private fun JSONObject.text(name: String): String? =
        if (isNull(name)) null else optString(name).takeIf(String::isNotBlank)

    private fun artworkUrl(value: String): String? = value.toHttpUrlOrNull()
        ?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
        ?.toString()
        ?.takeIf(::physicalHttpsUrl)

    private fun JSONObject.urls(slot: Slot): List<String> = slot.types.flatMap { type ->
        val urls = optJSONArray(type) ?: return@flatMap emptyList()
        (0 until urls.length()).mapNotNull { artworkUrl(urls.optString(it)) }
    }

    private fun cached(context: Context, lookup: Lookup): JSONObject? =
        prefs(context).getString(lookup.cacheKey, null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("iidb_media", Context.MODE_PRIVATE)

    private const val ERROR_TTL = 30_000L
    private const val MISS_TTL = 60 * 60_000L
    private const val ASSET_TTL = 7 * 24 * 60 * 60_000L
}
