package eu.emufii.app.library

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import eu.emufii.app.session.RomRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

class PlayStats(val totalMs: Long, val lastAt: Long)

/** The game the emulator holds while Emufii is away, for the panel's Now Playing face. */
class NowPlaying(val key: String, val name: String?, val console: Console?, val since: Long)

/**
 * Time played, measured from Emufii's side: a launch arms the game, the time the app then spends in the
 * background is the emulator's, counted when Emufii comes back. Written to disk at each step, so the low-memory
 * killer taking Emufii while the game runs loses nothing.
 */
object PlayLog {
    private var prefs: SharedPreferences? = null
    private var journal: File? = null

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val _playing = MutableStateFlow<NowPlaying?>(null)
    val playing: StateFlow<NowPlaying?> = _playing.asStateFlow()

    fun init(context: Context) {
        if (prefs == null) prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (journal == null) journal = File(context.applicationContext.filesDir, JOURNAL)
    }

    fun keyOf(rom: Rom): String = keyOf(rom.console, rom.productCode, rom.titleIdHex, rom.displayName)

    fun keyOf(rom: RomRef): String = keyOf(rom.console, rom.productCode, rom.titleIdHex, rom.displayName)

    /** The compatibility key, so every regional dump of a game shares one count, as its badge does. */
    private fun keyOf(console: Console, productCode: String?, titleIdHex: String?, name: String): String =
        compatKeys(console, productCode, titleIdHex).firstOrNull() ?: "n:${console.name}:${name.lowercase()}"

    /** [sticky]: a session or an online screen, where the player goes back and forth to the emulator. */
    fun arm(key: String, sticky: Boolean, name: String? = null, console: Console? = null) {
        prefs?.edit {
            putString(ARMED, key)
            putBoolean(STICKY, sticky)
            if (name != null) putString(ARMED_NAME, name) else remove(ARMED_NAME)
            if (console != null) putString(ARMED_CONSOLE, console.name) else remove(ARMED_CONSOLE)
            remove(LEFT_AT)
        }
    }

    /** The session or online screen closed: nothing counts after it. */
    fun release() {
        val p = prefs ?: return
        if (p.getBoolean(STICKY, false)) p.edit { remove(ARMED); remove(ARMED_NAME); remove(STICKY); remove(LEFT_AT) }
    }

    fun left() {
        val p = prefs ?: return
        if (p.getString(ARMED, null) == null) return
        p.edit { putLong(LEFT_AT, System.currentTimeMillis()) }
        paused()
    }

    /**
     * Raised at `onPause`, ahead of the stop that times the game: the panel then keeps its window through the
     * switch instead of dropping it with the foreground and opening it again a moment later.
     */
    fun paused() {
        val p = prefs ?: return
        val key = p.getString(ARMED, null) ?: return
        if (_playing.value?.key == key) return
        val console = p.getString(ARMED_CONSOLE, null)?.let { c -> Console.entries.firstOrNull { it.name == c } }
        _playing.value = NowPlaying(key, p.getString(ARMED_NAME, null), console, System.currentTimeMillis())
    }

    /** A pause that was only a dialog over Emufii. */
    fun resumed() {
        _playing.value = null
    }

    fun back() {
        _playing.value = null
        val p = prefs ?: return
        val key = p.getString(ARMED, null) ?: return
        val name = p.getString(ARMED_NAME, null)
        val at = p.getLong(LEFT_AT, 0L)
        val now = System.currentTimeMillis()
        val span = now - at
        // A glance at the emulator is not a game, and a night with the screen off is not one either.
        val counted = at > 0L && span >= MIN_SPAN_MS
        p.edit {
            remove(LEFT_AT)
            if (!p.getBoolean(STICKY, false)) { remove(ARMED); remove(ARMED_NAME) }
            if (counted) {
                putLong(TOTAL + key, p.getLong(TOTAL + key, 0L) + span.coerceAtMost(MAX_SPAN_MS))
                putLong(LAST + key, now)
            }
        }
        if (counted) {
            record(PlaySession(now - span.coerceAtMost(MAX_SPAN_MS), now, key, name))
            _revision.value++
        }
    }

    fun stats(key: String): PlayStats? {
        val p = prefs ?: return null
        val last = p.getLong(LAST + key, 0L)
        if (last == 0L) return null
        return PlayStats(p.getLong(TOTAL + key, 0L), last)
    }

    fun lastAt(rom: Rom): Long = prefs?.getLong(LAST + keyOf(rom), 0L) ?: 0L

    fun totalMs(rom: Rom): Long = prefs?.getLong(TOTAL + keyOf(rom), 0L) ?: 0L

    /** Every key's total, the time counted before the journal existed included. */
    fun totals(): Map<String, Long> = prefs?.all.orEmpty().mapNotNull { (k, v) ->
        if (k.startsWith(TOTAL) && v is Long) k.removePrefix(TOTAL) to v else null
    }.toMap()

    /** One line per counted game, oldest first; written since the Log page, so older time is only in [totals]. */
    fun sessions(): List<PlaySession> = journal?.takeIf { it.exists() }?.let { file ->
        runCatching { file.readLines() }.getOrDefault(emptyList()).mapNotNull(PlaySession::parse)
    }.orEmpty()

    private fun record(session: PlaySession) {
        val file = journal ?: return
        runCatching { file.appendText(session.line() + "\n") }
    }

    private const val PREFS = "play_log"
    private const val JOURNAL = "play_journal.tsv"
    private const val ARMED = "armed"
    private const val ARMED_NAME = "armed_name"
    private const val ARMED_CONSOLE = "armed_console"
    private const val STICKY = "sticky"
    private const val LEFT_AT = "left_at"
    private const val TOTAL = "total:"
    private const val LAST = "last:"
    private const val MIN_SPAN_MS = 60_000L
    private const val MAX_SPAN_MS = 10L * 60 * 60 * 1000
}

class PlaySession(val start: Long, val end: Long, val key: String, val name: String?) {
    val ms: Long get() = end - start

    internal fun line(): String = listOf(start, end, key.clean(), name?.clean().orEmpty()).joinToString("\t")

    companion object {
        internal fun parse(line: String): PlaySession? {
            val parts = line.split('\t')
            if (parts.size < 3) return null
            val start = parts[0].toLongOrNull() ?: return null
            val end = parts[1].toLongOrNull() ?: return null
            if (end <= start) return null
            return PlaySession(start, end, parts[2], parts.getOrNull(3)?.takeIf { it.isNotEmpty() })
        }

        private fun String.clean() = replace('\t', ' ').replace('\n', ' ')
    }
}
