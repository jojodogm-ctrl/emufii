package eu.emufii.discord

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Where the SDK's access token comes from: the coordinator, from the grant of the player's one Discord sign-in. Its
 * refresh token never reaches the device, so nothing is stored here.
 */
fun interface DiscordTokens {
    fun request(answer: (DiscordTokenResult) -> Unit)
}

sealed interface DiscordTokenResult {
    data class Granted(val accessToken: String) : DiscordTokenResult
    data object Retry : DiscordTokenResult
    data object Unavailable : DiscordTokenResult
}

/**
 * Account, presence, friends, invites and room voice on top of one
 * [DiscordBackend]. Android-free so it can be tested on the JVM; the app
 * reaches it through [DiscordSocial].
 */
class DiscordSession(
    private val backend: DiscordBackend,
    private val tokens: DiscordTokens,
    /** https host registered as the game's launch URL in the Developer Portal. */
    private val joinHost: String,
    private val invitationTimeoutMs: Long = 10_000L,
    private val reconnectDelayMs: Long = 2_000L,
) {
    private val _status = MutableStateFlow(DiscordStatus.UNAVAILABLE)
    private val _user = MutableStateFlow<DiscordUser?>(null)
    private val _friends = MutableStateFlow<List<DiscordFriend>>(emptyList())
    private val _invites = MutableStateFlow<List<DiscordInvite>>(emptyList())
    private val _pendingJoin = MutableStateFlow<DiscordRoomRef?>(null)
    private val _room = MutableStateFlow<DiscordRoomRef?>(null)
    private val _avatarUrls = MutableStateFlow<Map<Long, String>>(emptyMap())

    val status: StateFlow<DiscordStatus> = _status.asStateFlow()
    val user: StateFlow<DiscordUser?> = _user.asStateFlow()
    /** Friends sorted with those in a joinable Emufii room first. */
    val friends: StateFlow<List<DiscordFriend>> = _friends.asStateFlow()
    val invites: StateFlow<List<DiscordInvite>> = _invites.asStateFlow()
    /**
     * A room picked from Discord (accepted invite, join button, link). Held
     * until the launcher calls [consumeJoin], so a cold start does not lose it.
     */
    val pendingJoin: StateFlow<DiscordRoomRef?> = _pendingJoin.asStateFlow()
    /** The room whose voice lobby we are in, or trying to enter. */
    val room: StateFlow<DiscordRoomRef?> = _room.asStateFlow()
    /** Every picture this session has learnt, by user id: friends, invite senders, ourselves and [lookUp] answers. */
    val avatarUrls: StateFlow<Map<Long, String>> = _avatarUrls.asStateFlow()
    val voice = DiscordVoice { backend }

    val bundled: Boolean get() = backend.bundled

    @Volatile private var presence: DiscordPresence? = null
    @Volatile private var presenceEnabled = true
    @Volatile private var lobbySecret: String? = null
    @Volatile private var lobbyId = 0L
    @Volatile private var wantsVoice = false
    @Volatile private var started = false
    @Volatile private var expectedUserId: Long? = null
    @Volatile private var tokenAccepted = false
    private var tokenAsk = 0L
    private var backendStarted = false
    private var backendStatus = DiscordStatus.SIGNED_OUT
    private var pendingExternalLink = false
    private var retry: Job? = null
    private var nextRetryMs = reconnectDelayMs
    private val askedAt = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    private data class ActivityRequest(val accountId: Long, val result: CompletableDeferred<Boolean>, val timeout: ScheduledFuture<*>)
    private val activityRequests = mutableMapOf<Long, ActivityRequest>()

    private val listener = object : DiscordBackend.Listener {
        override fun onStatus(status: DiscordStatus, detail: String?) = synchronized(this@DiscordSession) {
            if (status != DiscordStatus.READY) cancelActivityRequests()
            if (status == DiscordStatus.UNAVAILABLE) {
                cancelRetry()
                _status.value = status
                return@synchronized
            }
            if (expectedUserId == null) {
                _status.value = DiscordStatus.SIGNED_OUT
                return@synchronized
            }
            if (!tokenAccepted) return@synchronized
            backendStatus = status
            if (status == DiscordStatus.SIGNED_OUT || status == DiscordStatus.ERROR) {
                clearAccount(clearExternalJoin = false, keepRoom = true)
                _status.value = DiscordStatus.CONNECTING
                scheduleRetry()
                return@synchronized
            }
            val was = _status.value
            _status.value = if (status == DiscordStatus.READY && !verifiedAccount) DiscordStatus.CONNECTING else status
            if (_status.value == DiscordStatus.READY && was != DiscordStatus.READY) resume()
        }

        override fun onTokenExpiring() = synchronized(this@DiscordSession) {
            if (verifiedAccount) askToken()
        }

        override fun onUser(user: DiscordUser?) = synchronized(this@DiscordSession) {
            val expected = expectedUserId ?: return@synchronized
            if (!tokenAccepted) return@synchronized
            if (user != null && user.id != expected) {
                cancelRetry()
                tokenAccepted = false
                tokenAsk++
                clearAccount(clearExternalJoin = false)
                _status.value = DiscordStatus.ERROR
                backend.updatePresence(null)
                backend.signOut()
                return@synchronized
            }
            if (user == null) {
                clearAccount(clearExternalJoin = false, keepRoom = true)
                if (backendStatus == DiscordStatus.READY) _status.value = DiscordStatus.CONNECTING
                return@synchronized
            }
            _user.value = user
            voice.onSelf(user.id)
            learn(mapOf(user.id to user.avatarUrl))
            if (backendStatus == DiscordStatus.READY && _status.value != DiscordStatus.READY) {
                _status.value = DiscordStatus.READY
                resume()
            }
        }

        override fun onFriends(friends: List<DiscordFriend>) = synchronized(this@DiscordSession) {
            if (!verifiedAccount) return@synchronized
            _friends.value = friends.sortedWith(
                compareByDescending<DiscordFriend> { it.joinable }
                    .thenByDescending { it.inEmufii }
                    .thenByDescending { it.online }
                    .thenBy { it.name.lowercase() })
            learn(friends.associate { it.id to it.avatarUrl })
        }

        override fun onInvite(invite: DiscordInvite) = synchronized(this@DiscordSession) {
            if (!verifiedAccount) return@synchronized
            learn(mapOf(invite.senderId to invite.senderAvatarUrl))
            val old = _invites.getAndUpdate { list ->
                list.filterNot { it.senderId == invite.senderId && it.kind == invite.kind } + invite
            }
            old.filter { it.senderId == invite.senderId && it.kind == invite.kind && it.id != invite.id }
                .forEach { backend.dismiss(it.id) }
        }

        override fun onJoinSecret(secret: String): Unit = synchronized(this@DiscordSession) {
            if (!verifiedAccount) return@synchronized
            DiscordJoinSecret.decode(secret)?.let { pendingExternalLink = false; _pendingJoin.value = it }
        }

        override fun onLobby(lobbyId: Long) {
            if (!canAct || lobbySecret == null || _room.value == null) return
            this@DiscordSession.lobbyId = lobbyId
            if (lobbyId != 0L && wantsVoice) backend.startCall()
        }

        override fun onCall(active: Boolean) = voice.onCall(active && wantsVoice && lobbySecret != null && lobbyId != 0L)

        override fun onSpeaking(userId: Long, speaking: Boolean) {
            if (voice.available.value) voice.onSpeaking(userId, speaking)
        }

        override fun onAvatar(userId: Long, url: String?) = synchronized(this@DiscordSession) {
            if (verifiedAccount) learn(mapOf(userId to url))
        }
        override fun onActivityResult(requestId: Long, successful: Boolean) = synchronized(this@DiscordSession) {
            val pending = activityRequests.remove(requestId) ?: return@synchronized
            pending.timeout.cancel(false)
            pending.result.complete(successful && canAct && pending.accountId == expectedUserId)
            Unit
        }
    }

    private val verifiedAccount: Boolean
        get() = expectedUserId != null && tokenAccepted && _user.value?.id == expectedUserId

    private val canAct: Boolean get() = verifiedAccount && _status.value == DiscordStatus.READY

    private fun clearAccount(clearExternalJoin: Boolean = true, keepRoom: Boolean = false) {
        cancelActivityRequests()
        _user.value = null
        _friends.value = emptyList()
        _invites.value = emptyList()
        _avatarUrls.value = emptyMap()
        if (clearExternalJoin || !pendingExternalLink) {
            _pendingJoin.value = null
            pendingExternalLink = false
        }
        askedAt.clear()
        voice.onSelf(0)
        if (keepRoom) disconnectLobby() else leaveRoom()
    }

    /** A null url is a user without a picture of their own: their entry goes. */
    private fun learn(urls: Map<Long, String?>) {
        _avatarUrls.update { old ->
            val next = old.toMutableMap()
            for ((id, url) in urls) if (url == null) next.remove(id) else next[id] = url
            if (next == old) old else next
        }
    }

    /**
     * Asks the SDK for users it may know outside the friend list (a party's lobby members). An id it does not
     * know yet is asked again after [LOOKUP_RETRY_MS], never on every recomposition.
     */
    @Synchronized fun lookUp(userIds: Collection<Long>, now: Long = System.currentTimeMillis()) {
        if (!canAct) return
        val known = _avatarUrls.value
        val ask = userIds.filter { id ->
            id > 0 && id !in known && (askedAt[id]?.let { now - it >= LOOKUP_RETRY_MS } ?: true)
        }.distinct()
        if (ask.isEmpty()) return
        ask.forEach { askedAt[it] = now }
        backend.lookUp(ask.toLongArray())
    }

    @Synchronized fun start(applicationId: Long) {
        if (started) return
        started = true
        if (applicationId <= 0L) {
            _status.value = DiscordStatus.UNAVAILABLE
            return
        }
        backendStarted = true
        backend.start(applicationId, listener)
        if (!backend.bundled) return
        if (expectedUserId != null) restoreAccount()
    }

    @Synchronized fun setAccountAccess(active: Boolean, ownDiscordId: String?) {
        val expected = ownDiscordId?.takeIf { active && it.matches(Regex("[1-9][0-9]*")) }
            ?.toLongOrNull()?.takeIf { it > 0 }
        if (expectedUserId == expected) return
        cancelRetry()
        nextRetryMs = reconnectDelayMs
        val wasAllowed = expectedUserId != null
        expectedUserId = expected
        tokenAccepted = false
        clearAccount(clearExternalJoin = wasAllowed || expected == null)
        if (_status.value != DiscordStatus.UNAVAILABLE) _status.value = DiscordStatus.SIGNED_OUT
        if (wasAllowed) {
            backend.updatePresence(null)
            backend.signOut()
        }
        if (expected != null && backendStarted && backend.bundled) restoreAccount()
    }

    private fun restoreAccount() {
        backendStatus = DiscordStatus.CONNECTING
        _status.value = DiscordStatus.CONNECTING
        askToken()
    }

    private fun scheduleRetry() {
        if (retry != null) return
        val wait = nextRetryMs
        nextRetryMs = (wait * 2).coerceAtMost(60_000L)
        retry = CoroutineScope(Dispatchers.Default).launch {
            delay(wait)
            synchronized(this@DiscordSession) {
                if (!isActive) return@synchronized
                retry = null
                if (canAct) askToken() else restoreAccount()
            }
        }
    }

    private fun cancelRetry() {
        retry?.cancel()
        retry = null
    }

    private fun askToken() {
        val ask = ++tokenAsk
        val owner = expectedUserId
        tokens.request { token ->
            synchronized(this@DiscordSession) {
                // A lease lost or handed to another account meanwhile: this answer is no longer ours.
                if (ask != tokenAsk || owner == null || expectedUserId != owner) return@synchronized
                when (token) {
                    is DiscordTokenResult.Granted -> {
                        if (canAct) {
                            cancelRetry()
                            nextRetryMs = reconnectDelayMs
                        }
                        tokenAccepted = true
                        backend.connect(token.accessToken)
                    }
                    DiscordTokenResult.Retry -> scheduleRetry()
                    DiscordTokenResult.Unavailable -> {
                        cancelRetry()
                        val hadToken = tokenAccepted
                        tokenAccepted = false
                        backendStatus = DiscordStatus.SIGNED_OUT
                        _status.value = DiscordStatus.SIGNED_OUT
                        if (hadToken) {
                            clearAccount(clearExternalJoin = false)
                            backend.updatePresence(null)
                            backend.signOut()
                        }
                    }
                }
            }
        }
    }

    /** Asks the coordinator again: after an answer that did not come, or once the account has signed in again. */
    @Synchronized fun reconnect() {
        if (expectedUserId != null && backendStarted && backend.bundled && _status.value != DiscordStatus.UNAVAILABLE) {
            cancelRetry()
            restoreAccount()
        }
    }

    /** null clears the activity. Sent again on every reconnection. */
    @Synchronized fun setPresence(value: DiscordPresence?) {
        presence = value
        if (canAct) backend.updatePresence(value?.takeIf { presenceEnabled }?.let(PresenceMapper::map))
    }

    @Synchronized fun setPresenceEnabled(enabled: Boolean) {
        presenceEnabled = enabled
        if (canAct) backend.updatePresence(presence?.takeIf { enabled }?.let(PresenceMapper::map))
    }

    /**
     * A party's voice: its lobby secret is the party's own join secret, so only members reach the call. [voice] false
     * keeps the lobby (invites still find it) and drops the call, for whoever talks elsewhere.
     */
    @Synchronized fun enterRoom(room: DiscordRoomRef, voice: Boolean = true) {
        val secret = DiscordJoinSecret.lobbySecret(room)
        if (secret != lobbySecret || _room.value != room) leaveRoom()
        _room.value = room
        wantsVoice = voice
        if (secret == null) return
        lobbySecret = secret
        if (!canAct) return
        if (lobbyId != 0L) {
            if (voice) backend.startCall() else { backend.endCall(); this.voice.onCall(false) }
        } else backend.joinLobby(secret)
    }

    @Synchronized fun leaveRoom() {
        disconnectLobby()
        _room.value = null
        lobbySecret = null
        wantsVoice = false
    }

    private fun disconnectLobby() {
        lobbyId = 0
        voice.onCall(false)
        if (lobbySecret == null) return
        backend.endCall()
        backend.leaveLobby()
    }

    @Synchronized fun invite(friend: DiscordFriend, message: String): Deferred<Boolean> =
        activityRequest(friend.id) { requestId -> backend.sendInvite(friend.id, message, requestId) }

    /** Asks a friend's room host to let us in; their answer arrives as an invite. */
    @Synchronized fun requestJoin(friend: DiscordFriend): Deferred<Boolean> =
        activityRequest(friend.id) { requestId -> backend.requestJoin(friend.id, requestId) }

    private fun activityRequest(userId: Long, send: (Long) -> Unit): Deferred<Boolean> {
        val result = CompletableDeferred<Boolean>()
        if (!canAct || userId <= 0 || userId == expectedUserId || activityRequests.size >= 32) {
            result.complete(false)
            return result
        }
        val requestId = nextActivityRequest.getAndIncrement()
        val timeout = activityTimeouts.schedule({ synchronized(this) {
            activityRequests.remove(requestId)?.result?.complete(false)
        } }, invitationTimeoutMs, TimeUnit.MILLISECONDS)
        activityRequests[requestId] = ActivityRequest(expectedUserId!!, result, timeout)
        try { send(requestId) } catch (_: Exception) {
            activityRequests.remove(requestId)
            timeout.cancel(false)
            result.complete(false)
        }
        return result
    }

    private fun cancelActivityRequests() {
        for (pending in activityRequests.values) {
            pending.timeout.cancel(false)
            pending.result.complete(false)
        }
        activityRequests.clear()
    }

    /** Accepts an invite (we join their room) or a join request (they join ours). */
    @Synchronized fun accept(invite: DiscordInvite) {
        if (!canAct) return
        _invites.update { list -> list.filterNot { it.id == invite.id } }
        backend.accept(invite.id)
    }

    @Synchronized fun dismiss(invite: DiscordInvite) {
        if (!canAct) return
        _invites.update { list -> list.filterNot { it.id == invite.id } }
        backend.dismiss(invite.id)
    }

    /** Discord's `/_discord/join?secret=` link. Returns false for any other link. */
    @Synchronized fun handleLink(link: String): Boolean {
        val room = DiscordJoinSecret.fromLink(link, joinHost) ?: return false
        pendingExternalLink = true
        _pendingJoin.value = room
        return true
    }

    @Synchronized fun consumeJoin(): DiscordRoomRef? {
        val result = _pendingJoin.getAndUpdateNull()
        pendingExternalLink = false
        return result
    }

    private fun MutableStateFlow<DiscordRoomRef?>.getAndUpdateNull(): DiscordRoomRef? {
        while (true) {
            val current = value
            if (compareAndSet(current, null)) return current
        }
    }

    private companion object {
        const val LOOKUP_RETRY_MS = 30_000L
        val nextActivityRequest = AtomicLong(1L)
        val activityTimeouts = ScheduledThreadPoolExecutor(1) { task -> Thread(task, "discord-invite-ack").apply { isDaemon = true } }
            .apply { removeOnCancelPolicy = true }
    }

    private fun resume() {
        if (!canAct) return
        cancelRetry()
        nextRetryMs = reconnectDelayMs
        backend.updatePresence(presence?.takeIf { presenceEnabled }?.let(PresenceMapper::map))
        lobbyId = 0
        lobbySecret?.let(backend::joinLobby)
    }
}
