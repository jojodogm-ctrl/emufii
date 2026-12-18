package eu.emufii.discord

enum class DiscordStatus {
    /** The Social SDK is not in this build, or no application id was configured. */
    UNAVAILABLE,
    /** No linked account. Rich Presence still works through an installed Discord app. */
    SIGNED_OUT,
    CONNECTING,
    READY,
    ERROR,
}

data class DiscordUser(val id: Long, val name: String, val avatarUrl: String? = null)

data class DiscordFriend(
    val id: Long,
    val name: String,
    val online: Boolean,
    /** True when the friend's current activity is Emufii itself. */
    val inEmufii: Boolean,
    val details: String?,
    val state: String?,
    /** Public room from the friend's party id. Joining its voice needs an invite. */
    val room: DiscordRoomRef?,
    val partySize: Int,
    val partyMax: Int,
    val avatarUrl: String? = null,
) {
    val joinable: Boolean get() = room != null && partySize in 1 until partyMax
}

enum class DiscordInviteKind { INVITE, JOIN_REQUEST }

/** A pending invite to us, or a friend asking to join our room. [id] is local to this process. */
data class DiscordInvite(val id: Long, val kind: DiscordInviteKind, val senderId: Long, val senderName: String,
                         val senderAvatarUrl: String? = null)

/**
 * The Social SDK behind one thread. Every call is asynchronous and every
 * listener method arrives on the backend's own thread.
 */
interface DiscordBackend {
    val bundled: Boolean

    fun start(applicationId: Long, listener: Listener)
    /** An access token from the coordinator's grant: set, then connected if the client is not already. */
    fun connect(accessToken: String)
    fun signOut()

    fun updatePresence(fields: ActivityFields?)

    fun joinLobby(secret: String)
    fun leaveLobby()
    fun startCall()
    fun endCall()

    /** Discord scale: output 0..200 (100 = unchanged), input 0..100. */
    fun setOutputVolume(volume: Float)
    fun setInputVolume(volume: Float)
    fun setSelfMute(mute: Boolean)
    fun setSelfDeaf(deaf: Boolean)
    fun setParticipantVolume(userId: Long, volume: Float)

    fun sendInvite(userId: Long, message: String)
    fun requestJoin(userId: Long)
    fun sendInvite(userId: Long, message: String, requestId: Long) { sendInvite(userId, message) }
    fun requestJoin(userId: Long, requestId: Long) { requestJoin(userId) }
    fun accept(inviteId: Long)
    fun dismiss(inviteId: Long) {}
    /** Pictures of users the SDK knows without being friends, such as a party's other lobby members. */
    fun lookUp(userIds: LongArray) {}

    interface Listener {
        fun onStatus(status: DiscordStatus, detail: String?)
        /** The token given to [connect] is about to lapse: a fresh one keeps the session up. */
        fun onTokenExpiring()
        fun onUser(user: DiscordUser?)
        fun onFriends(friends: List<DiscordFriend>)
        fun onInvite(invite: DiscordInvite)
        fun onJoinSecret(secret: String)
        fun onLobby(lobbyId: Long)
        fun onCall(active: Boolean)
        fun onSpeaking(userId: Long, speaking: Boolean)
        fun onAvatar(userId: Long, url: String?) {}
        fun onActivityResult(requestId: Long, successful: Boolean) {}
    }
}

/** Builds without the Social SDK: everything reports [DiscordStatus.UNAVAILABLE] and does nothing. */
object NoDiscordBackend : DiscordBackend {
    override val bundled = false
    override fun start(applicationId: Long, listener: DiscordBackend.Listener) =
        listener.onStatus(DiscordStatus.UNAVAILABLE, "sdk-not-bundled")
    override fun connect(accessToken: String) {}
    override fun signOut() {}
    override fun updatePresence(fields: ActivityFields?) {}
    override fun joinLobby(secret: String) {}
    override fun leaveLobby() {}
    override fun startCall() {}
    override fun endCall() {}
    override fun setOutputVolume(volume: Float) {}
    override fun setInputVolume(volume: Float) {}
    override fun setSelfMute(mute: Boolean) {}
    override fun setSelfDeaf(deaf: Boolean) {}
    override fun setParticipantVolume(userId: Long, volume: Float) {}
    override fun sendInvite(userId: Long, message: String) {}
    override fun requestJoin(userId: Long) {}
    override fun accept(inviteId: Long) {}
}
