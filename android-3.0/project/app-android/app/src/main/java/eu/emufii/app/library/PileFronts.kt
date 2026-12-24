package eu.emufii.app.library

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The game the player put in front of a pile that is no folder of theirs, by the key its settings follow: a folder keeps its own. */
object PileFronts {
    private var prefs: SharedPreferences? = null

    private val _fronts = MutableStateFlow(emptyMap<String, String>())
    val fronts: StateFlow<Map<String, String>> = _fronts.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _fronts.value = p.all.mapNotNull { (pile, game) -> (game as? String)?.let { pile to it } }.toMap()
    }

    fun of(pile: String): String? = _fronts.value[pile]

    /** Null goes back to the first game of the pile's row. */
    @Synchronized
    fun set(pile: String, game: String?) {
        _fronts.value = if (game == null) _fronts.value - pile else _fronts.value + (pile to game)
        prefs?.edit { if (game == null) remove(pile) else putString(pile, game) }
    }

    /** The game kept under [from] goes by [to] from now on. */
    @Synchronized
    fun adopt(from: String, to: String) {
        for ((pile, game) in _fronts.value) if (game == from) set(pile, to)
    }

    private const val PREFS = "pile_fronts"
}
