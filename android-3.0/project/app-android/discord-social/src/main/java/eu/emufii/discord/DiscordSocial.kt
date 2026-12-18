package eu.emufii.discord

import android.app.Activity
import kotlinx.coroutines.flow.StateFlow

/**
 * The launcher's entry point. Install once from `Application.onCreate` (main
 * process only), attach from the main activity, then drive presence and room
 * voice from the session screens.
 *
 * Builds without `-Pemufii.discordSdkAar` keep the same API and stay
 * [DiscordStatus.UNAVAILABLE], so the UI can hide Discord entirely.
 */
object DiscordSocial {
    @Volatile private var session = DiscordSession(NoDiscordBackend, { it(DiscordTokenResult.Unavailable) }, BuildConfig.DISCORD_JOIN_HOST)
    private var installed = false

    /** Before anything binds to [voice]: the mixer's binding must reach the installed session. */
    @Synchronized
    fun install(tokens: DiscordTokens) {
        if (installed) return
        installed = true
        val backend = if (BuildConfig.DISCORD_SDK) NativeDiscordBackend() else NoDiscordBackend
        session = DiscordSession(backend, tokens, BuildConfig.DISCORD_JOIN_HOST)
        session.start(BuildConfig.DISCORD_APPLICATION_ID)
    }

    /** Call from the main activity's onCreate: the SDK's Android initializer needs it. */
    fun attach(activity: Activity) {
        if (session.bundled) NativeDiscordBackend.attach(activity)
    }

    /** False on a build without the SDK: no Discord friends, invites or voice anywhere. */
    val bundled: Boolean get() = BuildConfig.DISCORD_SDK
    val status: StateFlow<DiscordStatus> get() = session.status
    val user: StateFlow<DiscordUser?> get() = session.user
    val friends: StateFlow<List<DiscordFriend>> get() = session.friends
    val invites: StateFlow<List<DiscordInvite>> get() = session.invites
    val pendingJoin: StateFlow<DiscordRoomRef?> get() = session.pendingJoin
    val room: StateFlow<DiscordRoomRef?> get() = session.room
    val voice: DiscordVoice get() = session.voice
    val avatarUrls: StateFlow<Map<Long, String>> get() = session.avatarUrls

    fun reconnect() = session.reconnect()
    fun setPresence(presence: DiscordPresence?) = session.setPresence(presence)
    fun setPresenceEnabled(enabled: Boolean) = session.setPresenceEnabled(enabled)
    fun setAccountAccess(active: Boolean, ownDiscordId: String?) = session.setAccountAccess(active, ownDiscordId)
    fun enterRoom(room: DiscordRoomRef, voice: Boolean = true) = session.enterRoom(room, voice)
    fun leaveRoom() = session.leaveRoom()
    fun invite(friend: DiscordFriend, message: String) = session.invite(friend, message)
    fun requestJoin(friend: DiscordFriend) = session.requestJoin(friend)
    fun accept(invite: DiscordInvite) = session.accept(invite)
    fun dismiss(invite: DiscordInvite) = session.dismiss(invite)
    fun handleLink(link: String): Boolean = session.handleLink(link)
    fun consumeJoin(): DiscordRoomRef? = session.consumeJoin()
    fun lookUp(userIds: Collection<Long>) = session.lookUp(userIds)
}
