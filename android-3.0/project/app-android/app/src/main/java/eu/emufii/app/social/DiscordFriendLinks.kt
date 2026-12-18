package eu.emufii.app.social

import android.content.Context
import androidx.core.content.edit
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.coordinatorStorageName
import eu.emufii.app.profile.DeviceSession
import eu.emufii.app.profile.FriendStore
import eu.emufii.app.profile.ProfileStore
import eu.emufii.discord.DiscordSocial
import eu.emufii.discord.DiscordStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * A Discord friend who plays on Emufii is added to the Emufii friends, never the other way round. Every Discord
 * friend the Social SDK ever listed here is sent to the coordinator, which only answers
 * with those whose own app sent this account back.
 */
class DiscordFriendLinks private constructor(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(coordinatorStorageName("discord_friend_links"), Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client = CoordinatorClient()
    private val mutable = MutableStateFlow(emptyMap<Long, String>())

    /** Friend codes by Discord id, for the people the coordinator matched. */
    val links: StateFlow<Map<Long, String>> = mutable.asStateFlow()

    private fun loadLinks(): Map<Long, String> = runCatching {
        val json = JSONObject(prefs.getString(KEY_LINKS, null) ?: "{}")
        json.keys().asSequence().mapNotNull { key -> key.toLongOrNull()?.let { it to json.getString(key) } }.toMap()
    }.getOrDefault(emptyMap())

    private fun seen(): Set<Long> = prefs.getString(KEY_SEEN, null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }.toSet()

    fun start() {
        scope.launch {
            DeviceSession.discordId.collectLatest { id ->
                mutable.value = emptyMap()
                if (id == null) return@collectLatest
                if (prefs.getString(KEY_ACCOUNT, null) != id) {
                    prefs.edit { clear(); putString(KEY_ACCOUNT, id) }
                }
                mutable.value = loadLinks()
                combine(DiscordSocial.status, DiscordSocial.user, DiscordSocial.friends) { status, user, friends ->
                    if (status == DiscordStatus.READY && user?.id?.toString() == id) friends.map { it.id }.toSet() else emptySet()
                }.distinctUntilChanged().collectLatest collectFriends@{ ids ->
                    delay(5_000)
                    val previous = seen()
                    val all = (previous + ids).take(MAX_IDS).toSet()
                    if (all != previous) prefs.edit { putString(KEY_SEEN, all.joinToString(",")) }
                    if (all.isEmpty()) return@collectFriends
                    while (true) {
                        report(id, all)
                        delay(REPORT_EVERY_MS)
                    }
                }
            }
        }
    }

    private suspend fun report(owner: String, ids: Set<Long>) {
        val me = ProfileStore(app).profile.value.id
        val found = client.discordFriends(me, ids).getOrNull() ?: return
        if (DeviceSession.discordId.value != owner || ProfileStore(app).profile.value.id != me) return
        val store = FriendStore.get(app)
        // Added once: a player who removes them afterwards is not handed them back at the next report.
        for (link in found) if (mutable.value[link.discordId] != link.code) store.addAgreed(link.code, link.name, me)
        val next = mutable.value + found.associate { it.discordId to it.code }
        if (next != mutable.value) {
            mutable.value = next
            prefs.edit { putString(KEY_LINKS, JSONObject(next.mapKeys { it.key.toString() }).toString()) }
        }
    }

    companion object {
        private const val KEY_ACCOUNT = "account"
        private const val KEY_SEEN = "seen"
        private const val KEY_LINKS = "links"
        private const val MAX_IDS = 1000
        private const val REPORT_EVERY_MS = 10 * 60 * 1000L

        @Volatile
        private var instance: DiscordFriendLinks? = null

        fun get(context: Context): DiscordFriendLinks =
            instance ?: synchronized(this) { instance ?: DiscordFriendLinks(context).also { instance = it } }
    }
}
