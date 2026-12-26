package eu.emufii.app.library

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import eu.emufii.app.session.RomRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the player set on one game: favourite, playtime counted or not, the emulator build for this game alone,
 * its place in the manual order. Keyed like a rename and a hide, never by the displayed name.
 */
object GameOverrides {
    private var prefs: SharedPreferences? = null

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun init(context: Context) {
        if (prefs == null) prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun keyOf(rom: Rom): String = rom.preferenceKey

    fun keyOf(rom: RomRef): String = rom.titleIdHex ?: rom.productCode ?: rom.filename ?: rom.displayName

    fun isFavorite(rom: Rom): Boolean = prefs?.getBoolean(FAVORITE + keyOf(rom), false) ?: false

    fun setFavorite(rom: Rom, on: Boolean) = write { if (on) putBoolean(FAVORITE + keyOf(rom), true) else remove(FAVORITE + keyOf(rom)) }

    fun tracksPlaytime(key: String): Boolean = prefs?.getBoolean(NO_PLAYTIME + key, false) != true

    fun tracksPlaytime(rom: Rom): Boolean = tracksPlaytime(keyOf(rom))

    fun setTracksPlaytime(rom: Rom, on: Boolean) = write { if (on) remove(NO_PLAYTIME + keyOf(rom)) else putBoolean(NO_PLAYTIME + keyOf(rom), true) }

    fun emulator(key: String): String? = prefs?.getString(EMULATOR + key, null)

    // A native pack and a conventional dump can share a title ID but use different players.
    private fun emulatorKey(rom: Rom) = if (rom.isNup) rom.filename else keyOf(rom)

    fun emulator(rom: Rom): String? = emulator(emulatorKey(rom))

    /** Null goes back to the console's own choice. */
    fun setEmulator(rom: Rom, pkg: String?) = write { if (pkg == null) remove(EMULATOR + emulatorKey(rom)) else putString(EMULATOR + emulatorKey(rom), pkg) }

    fun music(rom: Rom): android.net.Uri? = prefs?.getString(MUSIC + keyOf(rom), null)?.let(android.net.Uri::parse)

    fun setMusic(rom: Rom, uri: android.net.Uri?) = write { if (uri == null) remove(MUSIC + keyOf(rom)) else putString(MUSIC + keyOf(rom), uri.toString()) }

    /** The manual order, keys first to last; a game not in it goes after, by name. */
    fun manualOrder(): List<String> = prefs?.getString(ORDER, null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()

    fun setManualOrder(keys: List<String>) = write { putString(ORDER, keys.joinToString("\n")) }

    /** The dump Play launches among a game's versions, by [DumpGroups.key]: its uri. */
    fun version(group: String): String? = prefs?.getString(VERSION + group, null)

    fun setVersion(group: String, uri: String) = write { putString(VERSION + group, uri) }

    /** False when [from] was already copied to [to]: a copy made once is not made again after the player undoes it. */
    @Synchronized
    fun markAdopted(from: String, to: String): Boolean {
        val p = prefs ?: return false
        val mark = ADOPTED + to + "\n" + from
        if (p.contains(mark)) return false
        p.edit { putBoolean(mark, true) }
        return true
    }

    fun adopt(from: String, to: String) {
        val p = prefs ?: return
        write {
            if (p.getBoolean(FAVORITE + from, false) && !p.contains(FAVORITE + to)) putBoolean(FAVORITE + to, true)
            if (p.getBoolean(NO_PLAYTIME + from, false) && !p.contains(NO_PLAYTIME + to)) putBoolean(NO_PLAYTIME + to, true)
            for (prefix in listOf(EMULATOR, MUSIC)) {
                val value = p.getString(prefix + from, null)
                if (value != null && !p.contains(prefix + to)) putString(prefix + to, value)
            }
            val order = manualOrder()
            val at = order.indexOf(from)
            if (at >= 0 && to !in order) putString(ORDER, (order.take(at + 1) + to + order.drop(at + 1)).joinToString("\n"))
        }
    }

    private fun write(block: SharedPreferences.Editor.() -> Unit) {
        prefs?.edit(action = block) ?: return
        _revision.value++
    }

    private const val PREFS = "game_overrides"
    private const val FAVORITE = "fav:"
    private const val NO_PLAYTIME = "noplay:"
    private const val EMULATOR = "emu:"
    private const val ORDER = "order"
    private const val MUSIC = "music:"
    private const val VERSION = "version:"
    private const val ADOPTED = "adopted:"
}
