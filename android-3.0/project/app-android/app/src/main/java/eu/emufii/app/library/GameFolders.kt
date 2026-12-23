package eu.emufii.app.library

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A folder the player made: its [games] by the key their settings follow, and the one that stands in [front]. */
data class GameFolder(val id: String, val name: String, val games: List<String> = emptyList(), val front: String? = null) {
    fun with(key: String): GameFolder = if (key in games) this else copy(games = games + key)

    fun without(key: String): GameFolder = copy(games = games - key, front = front.takeIf { it != key })

    /** Null goes back to the first game of the folder's row. */
    fun fronting(key: String?): GameFolder = copy(front = key?.takeIf { it in games })

    /** [to] comes in beside [from], and in front when [from] was. */
    fun adopting(from: String, to: String): GameFolder {
        val at = games.indexOf(from)
        if (at < 0 || to in games) return this
        return copy(games = games.take(at + 1) + to + games.drop(at + 1), front = if (front == from) to else front)
    }
}

/**
 * The player's own folders, in the order they were made. A game is held like a favourite, never by its displayed
 * name, and can be in several.
 */
object GameFolders {
    private var prefs: SharedPreferences? = null

    private val _folders = MutableStateFlow(emptyList<GameFolder>())
    val folders: StateFlow<List<GameFolder>> = _folders.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _folders.value = decode(p.getString(FOLDERS, null))
    }

    /** Null when [name] is blank. */
    @Synchronized
    fun create(name: String): GameFolder? {
        val all = _folders.value
        val folder = GameFolder(newId(all), cleanName(name) ?: return null)
        store(all + folder)
        return folder
    }

    /** A blank [name] keeps the one the folder has. */
    fun rename(id: String, name: String) {
        val cleaned = cleanName(name) ?: return
        change(id) { it.copy(name = cleaned) }
    }

    @Synchronized
    fun delete(id: String) = store(_folders.value.filter { it.id != id })

    fun add(id: String, rom: Rom) = change(id) { it.with(rom.preferenceKey) }

    fun remove(id: String, rom: Rom) = change(id) { it.without(rom.preferenceKey) }

    fun setFront(id: String, rom: Rom?) = change(id) { it.fronting(rom?.preferenceKey) }

    @Synchronized
    fun adopt(from: String, to: String) = store(_folders.value.map { it.adopting(from, to) })

    @Synchronized
    private fun change(id: String, block: (GameFolder) -> GameFolder) =
        store(_folders.value.map { if (it.id == id) block(it) else it })

    private fun store(next: List<GameFolder>) {
        if (next == _folders.value) return
        _folders.value = next
        prefs?.edit { putString(FOLDERS, encode(next)) }
    }

    private fun newId(taken: List<GameFolder>): String {
        while (true) {
            val id = java.util.UUID.randomUUID().toString().take(8)
            if (taken.none { it.id == id }) return id
        }
    }

    internal fun cleanName(name: String): String? = name.trim().take(NAME_MAX).trim().takeIf { it.isNotEmpty() }

    internal fun encode(folders: List<GameFolder>): String = JSONArray().apply {
        for (folder in folders) put(
            JSONObject().put("id", folder.id).put("name", folder.name).put("games", JSONArray(folder.games)).apply {
                folder.front?.let { put("front", it) }
            }
        )
    }.toString()

    /** Folder by folder: a damaged one costs itself, not the others. */
    internal fun decode(text: String?): List<GameFolder> {
        val stored = runCatching { JSONArray(text ?: return emptyList()) }.getOrNull() ?: return emptyList()
        val seen = HashSet<String>()
        return (0 until stored.length()).mapNotNull { i ->
            val folder = stored.optJSONObject(i) ?: return@mapNotNull null
            val id = folder.optString("id").takeIf { isId(it) && seen.add(it) } ?: return@mapNotNull null
            val name = cleanName(folder.optString("name")) ?: return@mapNotNull null
            val held = folder.optJSONArray("games")
            val games = (0 until (held?.length() ?: 0)).mapNotNull { g -> held?.optString(g)?.takeIf { it.isNotEmpty() } }.distinct()
            GameFolder(id, name, games, folder.optString("front").takeIf { it in games })
        }
    }

    /** Plain enough to be stored in a joined list, like a tab's token. */
    private fun isId(id: String): Boolean =
        id.length in 1..ID_MAX && id.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }

    const val NAME_MAX = 40
    private const val ID_MAX = 36
    private const val PREFS = "game_folders"
    private const val FOLDERS = "folders"
}
