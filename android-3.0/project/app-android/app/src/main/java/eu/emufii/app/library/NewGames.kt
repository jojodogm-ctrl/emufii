package eu.emufii.app.library

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The games that appeared in the folders since the last scan. A first scan, or the first after a folder change,
 * only learns what is there: a library just pointed at is not a library of new games.
 */
object NewGames {
    private var prefs: SharedPreferences? = null
    @Volatile private var marks: Map<String, Long> = emptyMap()

    private val _arrived = MutableStateFlow<List<Rom>>(emptyList())

    /** The last scan's arrivals, for the one-time notice; emptied once shown. */
    val arrived: StateFlow<List<Rom>> = _arrived.asStateFlow()

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Before the known set kept what a partial scan missed, old games came back marked; those marks are dropped once.
        if (!p.getBoolean(KNOWN_KEPT, false)) p.edit { remove(MARKS); putBoolean(KNOWN_KEPT, true) }
        marks = readMarks(p)
        prefs = p
    }

    fun rebase() {
        prefs?.edit { putBoolean(REBASE, true) }
    }

    @Synchronized
    fun note(roms: List<Rom>) {
        val p = prefs ?: return
        val current = roms.map { it.uri.toString() }.toSet()
        val known = p.getStringSet(KNOWN, null)
        val fresh = if (known == null || p.getBoolean(REBASE, false)) emptyList()
        else roms.filter { it.uri.toString() !in known }
        val now = System.currentTimeMillis()
        val next = marks.filterTo(mutableMapOf()) { (uri, at) -> uri in current && now - at < KEEP_MS }
        fresh.forEach { next[it.uri.toString()] = now }
        // A cold scan can miss a folder or a file for a moment: the known set only grows, or what it missed comes back new.
        p.edit {
            putStringSet(KNOWN, if (known == null) current else known + current)
            remove(REBASE)
            putString(MARKS, encodeMarks(next))
        }
        marks = next
        if (fresh.isNotEmpty()) _arrived.value = fresh
        _revision.value++
    }

    fun isNew(rom: Rom): Boolean {
        val at = marks[rom.uri.toString()] ?: return false
        return System.currentTimeMillis() - at < KEEP_MS
    }

    /** Launched or opened for good: no longer new. */
    @Synchronized
    fun seen(rom: Rom) {
        val p = prefs ?: return
        val key = rom.uri.toString()
        if (key !in marks) return
        val next = marks - key
        p.edit { putString(MARKS, encodeMarks(next)) }
        marks = next
        _revision.value++
    }

    fun shown() {
        _arrived.value = emptyList()
    }

    private fun encodeMarks(marks: Map<String, Long>) =
        marks.entries.joinToString("\n") { "${it.value}\t${it.key}" }

    private fun readMarks(p: SharedPreferences): Map<String, Long> =
        p.getString(MARKS, null).orEmpty().lineSequence().mapNotNull { line ->
            val at = line.substringBefore('\t').toLongOrNull() ?: return@mapNotNull null
            line.substringAfter('\t', "").takeIf { it.isNotEmpty() }?.let { it to at }
        }.toMap()

    private const val PREFS = "new_games"
    private const val KNOWN = "known"
    private const val MARKS = "marks"
    private const val REBASE = "rebase"
    private const val KNOWN_KEPT = "known_kept"
    private const val KEEP_MS = 14L * 24 * 60 * 60 * 1000
}
