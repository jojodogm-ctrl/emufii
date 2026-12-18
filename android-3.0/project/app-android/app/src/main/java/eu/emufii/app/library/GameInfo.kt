package eu.emufii.app.library

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class InfoField { DESCRIPTION, DEVELOPER, PUBLISHER, RELEASED, GENRE, SCREENSHOTS, VIDEO }

/** One game's own information, over the shared catalogue: what a scrape found and what the player typed. */
data class GameInfo(
    val description: String? = null,
    val developer: String? = null,
    val publisher: String? = null,
    /** ISO date, or a year alone. */
    val released: String? = null,
    val genre: String? = null,
    val screenshots: List<String> = emptyList(),
    val video: String? = null,
    /** Fields the player wrote by hand: a scrape leaves them alone unless told to redo everything. */
    val edited: Set<InfoField> = emptySet(),
) {
    fun has(field: InfoField): Boolean = when (field) {
        InfoField.DESCRIPTION -> !description.isNullOrBlank()
        InfoField.DEVELOPER -> !developer.isNullOrBlank()
        InfoField.PUBLISHER -> !publisher.isNullOrBlank()
        InfoField.RELEASED -> !released.isNullOrBlank()
        InfoField.GENRE -> !genre.isNullOrBlank()
        InfoField.SCREENSHOTS -> screenshots.isNotEmpty()
        InfoField.VIDEO -> !video.isNullOrBlank()
    }

    fun with(field: InfoField, value: Any?): GameInfo = when (field) {
        InfoField.DESCRIPTION -> copy(description = value as String?)
        InfoField.DEVELOPER -> copy(developer = value as String?)
        InfoField.PUBLISHER -> copy(publisher = value as String?)
        InfoField.RELEASED -> copy(released = value as String?)
        InfoField.GENRE -> copy(genre = value as String?)
        @Suppress("UNCHECKED_CAST")
        InfoField.SCREENSHOTS -> copy(screenshots = (value as List<String>?).orEmpty())
        InfoField.VIDEO -> copy(video = value as String?)
    }
}

internal fun gameScreenshots(info: GameInfo?, catalogue: List<String>): List<String> {
    val stored = info?.screenshots.orEmpty()
    if (InfoField.SCREENSHOTS in info?.edited.orEmpty()) return stored
    return (stored + catalogue).distinct()
}

object GameInfoStore {
    private var prefs: SharedPreferences? = null
    private val cache = HashMap<String, GameInfo?>()

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun init(context: Context) {
        if (prefs == null) prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun get(rom: Rom): GameInfo? = get(GameOverrides.keyOf(rom))

    @Synchronized
    fun get(key: String): GameInfo? = cache.getOrPut(key) { prefs?.getString(key, null)?.let(::decode) }

    @Synchronized
    fun adopt(from: String, to: String) {
        val p = prefs ?: return
        val info = p.getString(from, null) ?: return
        if (p.contains(to)) return
        cache.remove(to)
        p.edit { putString(to, info) }
        _revision.value++
    }

    /** What a scrape found; [force] also replaces what the player wrote. */
    fun fill(rom: Rom, found: GameInfo, fields: Set<InfoField>, onlyMissing: Boolean, force: Boolean) {
        val key = GameOverrides.keyOf(rom)
        var info = get(key) ?: GameInfo()
        for (field in fields) {
            if (!found.has(field)) continue
            if (field in info.edited && !force) continue
            if (onlyMissing && info.has(field)) continue
            info = info.with(field, value(found, field)).copy(edited = info.edited - field)
        }
        save(key, info)
    }

    private fun value(info: GameInfo, field: InfoField): Any? = when (field) {
        InfoField.DESCRIPTION -> info.description
        InfoField.DEVELOPER -> info.developer
        InfoField.PUBLISHER -> info.publisher
        InfoField.RELEASED -> info.released
        InfoField.GENRE -> info.genre
        InfoField.SCREENSHOTS -> info.screenshots
        InfoField.VIDEO -> info.video
    }

    @Synchronized
    private fun save(key: String, info: GameInfo) {
        cache[key] = info
        prefs?.edit { putString(key, encode(info)) }
        _revision.value++
    }

    private fun encode(info: GameInfo): String = JSONObject().apply {
        info.description?.let { put("description", it) }
        info.developer?.let { put("developer", it) }
        info.publisher?.let { put("publisher", it) }
        info.released?.let { put("released", it) }
        info.genre?.let { put("genre", it) }
        if (info.screenshots.isNotEmpty()) put("screenshots", JSONArray(info.screenshots))
        info.video?.let { put("video", it) }
        if (info.edited.isNotEmpty()) put("edited", JSONArray(info.edited.map { it.name }))
    }.toString()

    private fun decode(json: String): GameInfo? = runCatching {
        val o = JSONObject(json)
        fun str(name: String) = o.optString(name).takeIf { it.isNotBlank() }
        fun list(name: String) = o.optJSONArray(name)?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) } }.orEmpty()
        GameInfo(
            description = str("description"),
            developer = str("developer"),
            publisher = str("publisher"),
            released = str("released"),
            genre = str("genre"),
            screenshots = list("screenshots"),
            video = str("video"),
            edited = list("edited").mapNotNull { n -> InfoField.entries.firstOrNull { it.name == n } }.toSet(),
        )
    }.getOrNull()

    private const val PREFS = "game_info"
}
