package eu.emufii.app.library

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the player changed by hand among the games and apps opened last: the [places] they had once set down, at
 * [placedAt], and the ones sent off, by the last time they were opened. Opened since, either comes back in front.
 */
internal data class LastPlayedHand(
    val places: List<String> = emptyList(),
    val placedAt: Long = 0L,
    val gone: Map<String, Long> = emptyMap(),
) {
    private val ranks = places.withIndex().associate { (i, key) -> key to i }

    val touched: Boolean get() = places.isNotEmpty() || gone.isNotEmpty()

    /** [openedAt] as the rows count it: never, for one sent off and not opened since. */
    fun at(key: String, openedAt: Long): Long = if (openedAt > (gone[key] ?: 0L)) openedAt else 0L

    fun placed(key: String, openedAt: Long): Boolean = openedAt <= placedAt && key in ranks

    /** Those of [entries] ever opened: the latest first, then the ones the player placed, where they put them. */
    fun <T> sorted(entries: List<T>, key: (T) -> String, openedAt: (T) -> Long): List<T> = entries.mapNotNull { entry ->
        val id = key(entry)
        val at = at(id, openedAt(entry)).takeIf { it > 0L } ?: return@mapNotNull null
        Triple(entry, if (at > placedAt) -1 else ranks[id] ?: Int.MAX_VALUE, at)
    }.sortedWith(compareBy<Triple<T, Int, Long>> { it.second }.thenByDescending { it.third }).map { it.first }

    fun adopting(from: String, to: String): LastPlayedHand {
        val at = places.indexOf(from)
        val beside = if (at < 0 || to in ranks) places else places.take(at + 1) + to + places.drop(at + 1)
        val left = gone[from]
        return copy(places = beside, gone = if (left == null || to in gone) gone else gone + (to to left))
    }
}

internal object LastPlayed {
    private var prefs: SharedPreferences? = null

    private val _hand = MutableStateFlow(LastPlayedHand())
    val hand: StateFlow<LastPlayedHand> = _hand.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _hand.value = LastPlayedHand(
            places = p.getString(PLACES, null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty(),
            placedAt = p.getLong(PLACED_AT, 0L),
            gone = p.all.mapNotNull { (key, at) -> if (key.startsWith(GONE) && at is Long) key.removePrefix(GONE) to at else null }.toMap(),
        )
    }

    fun place(keys: List<String>, now: Long = System.currentTimeMillis()) = store(_hand.value.copy(places = keys, placedAt = now))

    fun leave(key: String, openedAt: Long) = store(_hand.value.copy(gone = _hand.value.gone + (key to openedAt)))

    fun reset() = store(LastPlayedHand())

    fun adopt(from: String, to: String) = store(_hand.value.adopting(from, to))

    @Synchronized
    private fun store(next: LastPlayedHand) {
        if (next == _hand.value) return
        _hand.value = next
        prefs?.edit {
            clear()
            if (next.places.isNotEmpty()) putString(PLACES, next.places.joinToString("\n")).putLong(PLACED_AT, next.placedAt)
            for ((key, at) in next.gone) putLong(GONE + key, at)
        }
    }

    private const val PREFS = "last_played"
    private const val PLACES = "places"
    private const val PLACED_AT = "placed_at"
    private const val GONE = "gone:"
}
