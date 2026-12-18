package eu.emufii.app.notify

import android.content.Context
import eu.emufii.app.network.ClientAuth
import eu.emufii.app.network.CoordinatorClient
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** [from] may still be ahead: the closure is then only announced. [until] null lasts until the team reopens. */
data class Closure(val message: String, val since: Long, val from: Long = since, val until: Long? = null) {
    fun started(now: Long): Boolean = now >= from
    fun over(now: Long): Boolean = until != null && now >= until
}

data class TeamNotice(
    val id: String,
    val title: String?,
    val text: String,
    val kind: String,
    val ack: Boolean,
    val closure: Closure? = null,
)

data class Bulletin(val notices: List<TeamNotice>, val closures: Map<String, Closure>)

private fun JSONObject?.text(key: String): String? =
    this?.takeIf { it.has(key) && !it.isNull(key) }?.optString(key)?.trim()?.takeIf { it.isNotEmpty() }

// No expiry check on notices: the coordinator already drops lapsed ones, and handheld clocks are often wrong.
internal fun parseBulletin(raw: String, language: String): Bulletin {
    val json = JSONObject(raw)
    val notices = ArrayList<TeamNotice>()
    val list = json.optJSONArray("notices")
    for (i in 0 until (list?.length() ?: 0)) {
        val n = list?.optJSONObject(i) ?: continue
        val id = n.text("id") ?: continue
        val local = n.optJSONObject("i18n")?.optJSONObject(language)
        val text = local.text("text") ?: n.text("text") ?: continue
        notices += TeamNotice(id, local.text("title") ?: n.text("title"), text, n.optString("kind", "info"), n.optBoolean("ack"))
    }
    val closures = HashMap<String, Closure>()
    for (part in listOf("maintenance", "planned")) {
        val entries = json.optJSONObject(part) ?: continue
        for (service in entries.keys()) {
            val m = entries.optJSONObject(service) ?: continue
            val message = m.optJSONObject("i18n")?.optJSONObject(language).text("message") ?: m.text("message") ?: ""
            val since = m.optLong("since")
            closures[service] = Closure(message, since, m.optLong("from", since), if (m.isNull("until")) null else m.optLong("until"))
        }
    }
    return Bulletin(notices, closures)
}

internal const val SESSIONS_PLANNED = "planned:sessions:"
internal const val SESSIONS_CLOSED = "closed:sessions:"

/** What this device has not shown yet, and the ids to remember: only live ones, or the memory grows with every notice sent. */
internal fun unseen(bulletin: Bulletin, shown: Set<String>, now: Long): Pair<List<TeamNotice>, Set<String>> {
    val sessions = bulletin.closures["sessions"]?.takeUnless { it.over(now) }?.let {
        val id = if (it.started(now)) SESSIONS_CLOSED else SESSIONS_PLANNED
        TeamNotice("$id${it.from}", null, it.message, "warning", false, it)
    }
    val live = bulletin.notices + listOfNotNull(sessions)
    return live.filterNot { it.id in shown } to live.map { it.id }.toSet()
}

object TeamBulletin {
    private const val PREFS = "team_bulletin"
    private const val KEY_SHOWN = "shown"

    private val _closures = MutableStateFlow<Map<String, Closure>>(emptyMap())
    val closures: StateFlow<Map<String, Closure>> = _closures.asStateFlow()

    private val _fresh = MutableSharedFlow<TeamNotice>(extraBufferCapacity = 16)
    val fresh: SharedFlow<TeamNotice> = _fresh.asSharedFlow()

    /** The server's clock, not the device's: a handheld an hour off would count an hour wrong. */
    fun now(): Long = ClientAuth.nowSeconds()

    /** The sessions' closure, started or only planned; null once its end has passed, before the next poll says so. */
    fun sessions(now: Long = now()): Closure? = _closures.value["sessions"]?.takeUnless { it.over(now) }

    /** What refuses a session asked now in [region]. */
    fun refusing(region: String?, now: Long = now()): Closure? =
        listOfNotNull(_closures.value["sessions"], region?.let { _closures.value["region:$it"] })
            .firstOrNull { it.started(now) && !it.over(now) }

    // A coordinator without the route answers 404: nothing is shown and nothing is forgotten.
    suspend fun refresh(context: Context, client: CoordinatorClient, sayClosures: Boolean = true) {
        val raw = client.bulletin().getOrNull() ?: return
        val language = context.resources.configuration.locales[0].language
        val bulletin = runCatching { parseBulletin(raw, language) }.getOrNull() ?: return
        _closures.value = bulletin.closures
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val (fresh, live) = unseen(bulletin, prefs.getStringSet(KEY_SHOWN, emptySet()).orEmpty(), now())
        prefs.edit().putStringSet(KEY_SHOWN, live).apply()
        fresh.filter { sayClosures || it.closure == null }.forEach { _fresh.tryEmit(it) }
    }
}
