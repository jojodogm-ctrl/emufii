package eu.emufii.app.notify

import android.content.Context
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.profile.FriendStatus
import eu.emufii.app.profile.FriendStore
import eu.emufii.app.settings.SettingsStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

class FriendWatcher(context: Context, private val client: CoordinatorClient) {

    private val appContext = context.applicationContext
    private val store = FriendStore.get(appContext)
    private val state = WatchState(appContext)
    private val settings = SettingsStore.get(appContext)

    private val _statuses = MutableStateFlow<Map<String, FriendStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, FriendStatus>> = _statuses.asStateFlow()

    private val _lastGames = MutableStateFlow<Map<String, eu.emufii.app.network.LastGame>>(emptyMap())
    val lastGames: StateFlow<Map<String, eu.emufii.app.network.LastGame>> = _lastGames.asStateFlow()

    private val avatars = eu.emufii.app.profile.AvatarSync.get(appContext)

    // Replay one so an alert raised just before a screen change is not lost.
    private val _alerts = MutableSharedFlow<FriendEvent>(replay = 1, extraBufferCapacity = 8)
    val alerts: SharedFlow<FriendEvent> = _alerts.asSharedFlow()

    fun debugEmit(event: FriendEvent) {
        if (eu.emufii.app.BuildConfig.DEBUG) _alerts.tryEmit(event)
    }

    private val _requests = MutableStateFlow<List<eu.emufii.app.network.FriendRequest>>(emptyList())
    /** People asking to be friends, waiting for an answer here. */
    val requests: StateFlow<List<eu.emufii.app.network.FriendRequest>> = _requests.asStateFlow()

    private val _invites = MutableStateFlow<List<eu.emufii.app.network.SessionInvite>>(emptyList())
    val invites: StateFlow<List<eu.emufii.app.network.SessionInvite>> = _invites.asStateFlow()

    private val _partyInvites = MutableStateFlow<List<eu.emufii.app.network.PartyInvite>>(emptyList())
    val partyInvites: StateFlow<List<eu.emufii.app.network.PartyInvite>> = _partyInvites.asStateFlow()

    private val _discordIds = MutableStateFlow<Map<String, Long>>(emptyMap())
    val discordIds: StateFlow<Map<String, Long>> = _discordIds.asStateFlow()

    private val _agreed = MutableSharedFlow<eu.emufii.app.network.FriendRequest>(extraBufferCapacity = 8)
    /** Someone accepted a request sent from here; already added to the list. */
    val agreed: SharedFlow<eu.emufii.app.network.FriendRequest> = _agreed.asSharedFlow()

    suspend fun run(codes: List<String>, selfCode: String) {
        while (true) {
            pollInbox(selfCode)
            poll(codes, selfCode)
            delay(REFRESH_MS)
        }
    }

    /** Read now, not on the next tick: after answering, the list must not show the answered one again. */
    suspend fun pollInbox(selfCode: String) {
        val inbox = client.friendInbox(selfCode).getOrNull() ?: return
        inbox.accepted.forEach { a ->
            store.addAgreed(a.code, a.name, selfCode)
            _agreed.tryEmit(a)
        }
        _requests.value = inbox.requests.filter { r -> store.friends.value.none { it.code == r.code } }
        _invites.value = inbox.invites
        _partyInvites.value = inbox.partyInvites
    }

    fun forgetPartyInvite(code: String) {
        _partyInvites.value = _partyInvites.value.filterNot { it.code == code }
    }

    fun forgetInvite(invite: eu.emufii.app.network.SessionInvite) {
        _invites.value = _invites.value - invite
    }

    fun forgetRequest(code: String) {
        _requests.value = _requests.value.filterNot { it.code == code }
    }

    private suspend fun poll(codes: List<String>, selfCode: String) {
        if (codes.isEmpty()) {
            _statuses.value = emptyMap()
            _discordIds.value = emptyMap()
            return
        }

        val reply = client.friendStatuses(codes, selfCode).getOrNull() ?: return
        val fresh = reply.present
        val current = codes.associateWith { code ->
            fresh[code]?.let {
                FriendStatus(
                    online = true,
                    sessionCode = it.sessionCode,
                    romTitle = it.romTitle,
                    romTitleId = it.romTitleId,
                    players = it.players,
                    ready = it.ready,
                    away = it.away
                )
            } ?: FriendStatus.Offline
        }
        _statuses.value = current
        _lastGames.value = reply.lastGames
        _discordIds.value = emptyMap()
        runCatching { avatars.syncFriends(client, codes, reply.avatars, reply.animatedAvatars) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        eu.emufii.app.profile.ProfileSync.get(appContext).noteFriends(codes, reply.banners, reply.animatedBanners, reply.frames)

        val known = store.friends.value.associate { it.code to it.name }
        val names = codes.associateWith { fresh[it]?.name ?: known[it] }
        store.noteNames(reply.names + fresh.mapNotNull { (c, p) -> p.name?.let { c to it } }.toMap())

        // Advance the memory even when alerts are off, or they come back as a burst.
        val events = friendEvents(state.seen(), current, names)
        state.setSeen(seenFrom(current))

        if (!settings.notifyFriends.value) return
        val onScreen = AppForeground.visible.value
        events.forEach { event ->
            if (onScreen) _alerts.tryEmit(event) else Notifications.friendEvent(appContext, event)
        }
    }

    private companion object {
        const val REFRESH_MS = 5_000L
    }
}
