package eu.emufii.discord

import android.app.Activity
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import androidx.annotation.Keep
import java.util.concurrent.CountDownLatch

/**
 * The Discord Social SDK (C++, `discord_partner_sdk.aar`) behind JNI. The SDK
 * is not thread-safe and only fires callbacks from `discordpp::RunCallbacks`,
 * so every call and the callback pump run on one dedicated thread.
 */
internal class NativeDiscordBackend : DiscordBackend {
    override val bundled = true

    private val thread = HandlerThread("discord-social").apply { start() }
    private val handler = Handler(thread.looper)
    private var nativeLoaded = false // Accessed only on the backend thread.
    private var listener: DiscordBackend.Listener? = null
    private val friends = ArrayList<DiscordFriend>()

    private val pump = object : Runnable {
        override fun run() {
            nativeRunCallbacks()
            handler.postDelayed(this, PUMP_MS)
        }
    }

    private fun post(block: () -> Unit) {
        val guarded = { if (nativeLoaded) block() }
        if (Looper.myLooper() == thread.looper) guarded() else handler.post { guarded() }
    }

    override fun start(applicationId: Long, listener: DiscordBackend.Listener) {
        this.listener = listener
        handler.post {
            // Discord's Android Java initializer loads the SDK (running its
            // JNI_OnLoad) and supplies a Context before Client is constructed.
            activityAttached.await()
            if (!activityInitOk || runCatching { System.loadLibrary("emufiidiscord") }.isFailure) {
                listener.onStatus(DiscordStatus.UNAVAILABLE, "native-library")
                return@post
            }
            nativeLoaded = true
            nativeInit(applicationId)
            listener.onStatus(DiscordStatus.SIGNED_OUT, null)
            handler.post(pump)
        }
    }

    override fun connect(accessToken: String) = post { nativeConnect(accessToken) }
    override fun signOut() = post { nativeSignOut() }

    override fun updatePresence(fields: ActivityFields?) = post {
        if (fields == null) nativeClearPresence()
        else nativeUpdatePresence(fields.details, fields.state, fields.partyId, fields.partySize, fields.partyMax,
            fields.joinSecret, fields.startSeconds, fields.largeImage, fields.largeText)
    }

    override fun joinLobby(secret: String) = post { nativeJoinLobby(secret) }
    override fun leaveLobby() = post { nativeLeaveLobby() }
    override fun startCall() = post { nativeStartCall() }
    override fun endCall() = post { nativeEndCall() }
    override fun setOutputVolume(volume: Float) = post { nativeSetOutputVolume(volume) }
    override fun setInputVolume(volume: Float) = post { nativeSetInputVolume(volume) }
    override fun setSelfMute(mute: Boolean) = post { nativeSetSelfMute(mute) }
    override fun setSelfDeaf(deaf: Boolean) = post { nativeSetSelfDeaf(deaf) }
    override fun setParticipantVolume(userId: Long, volume: Float) = post { nativeSetParticipantVolume(userId, volume) }
    override fun sendInvite(userId: Long, message: String) = sendInvite(userId, message, 0)
    override fun requestJoin(userId: Long) = requestJoin(userId, 0)
    override fun sendInvite(userId: Long, message: String, requestId: Long) = post { nativeSendInvite(userId, message, requestId) }
    override fun requestJoin(userId: Long, requestId: Long) = post { nativeRequestJoin(userId, requestId) }
    override fun accept(inviteId: Long) = post { nativeAccept(inviteId) }
    override fun dismiss(inviteId: Long) = post { nativeDismiss(inviteId) }
    override fun lookUp(userIds: LongArray) = post { nativeLookUp(userIds) }

    // Called from native code, on the pump thread.

    @Keep private fun onStatus(status: Int, detail: String?) {
        listener?.onStatus(DiscordStatus.entries.getOrElse(status) { DiscordStatus.ERROR }, detail)
    }

    @Keep private fun onTokenExpiring() { listener?.onTokenExpiring() }

    @Keep private fun onUser(id: Long, name: String?, avatar: String?) {
        listener?.onUser(if (id == 0L) null else DiscordUser(id, name.orEmpty(), DiscordAvatarUrl.clean(avatar)))
    }

    @Keep private fun onFriendsBegin() = friends.clear()

    @Keep private fun onFriend(id: Long, name: String, online: Boolean, inEmufii: Boolean, details: String?,
                               state: String?, partyId: String?, partySize: Int, partyMax: Int, avatar: String?) {
        friends += DiscordFriend(id, name, online, inEmufii, details, state,
            if (inEmufii) DiscordJoinSecret.fromPartyId(partyId) else null, partySize, partyMax, DiscordAvatarUrl.clean(avatar))
    }

    @Keep private fun onFriendsEnd() { listener?.onFriends(friends.toList()) }

    @Keep private fun onInvite(id: Long, joinRequest: Boolean, senderId: Long, senderName: String?, avatar: String?) {
        listener?.onInvite(DiscordInvite(id, if (joinRequest) DiscordInviteKind.JOIN_REQUEST else DiscordInviteKind.INVITE,
            senderId, senderName.orEmpty(), DiscordAvatarUrl.clean(avatar)))
    }

    @Keep private fun onJoinSecret(secret: String) { listener?.onJoinSecret(secret) }
    @Keep private fun onLobby(lobbyId: Long) { listener?.onLobby(lobbyId) }
    @Keep private fun onCall(active: Boolean) { listener?.onCall(active) }
    @Keep private fun onSpeaking(userId: Long, speaking: Boolean) { listener?.onSpeaking(userId, speaking) }
    @Keep private fun onAvatar(userId: Long, url: String?) { listener?.onAvatar(userId, DiscordAvatarUrl.clean(url)) }
    @Keep private fun onActivityResult(requestId: Long, successful: Boolean) { listener?.onActivityResult(requestId, successful) }

    private external fun nativeInit(applicationId: Long)
    private external fun nativeRunCallbacks()
    private external fun nativeConnect(accessToken: String)
    private external fun nativeSignOut()
    private external fun nativeUpdatePresence(details: String, state: String?, partyId: String?, partySize: Int,
                                              partyMax: Int, joinSecret: String?, startSeconds: Long,
                                              largeImage: String?, largeText: String?)
    private external fun nativeClearPresence()
    private external fun nativeJoinLobby(secret: String)
    private external fun nativeLeaveLobby()
    private external fun nativeStartCall()
    private external fun nativeEndCall()
    private external fun nativeSetOutputVolume(volume: Float)
    private external fun nativeSetInputVolume(volume: Float)
    private external fun nativeSetSelfMute(mute: Boolean)
    private external fun nativeSetSelfDeaf(deaf: Boolean)
    private external fun nativeSetParticipantVolume(userId: Long, volume: Float)
    private external fun nativeSendInvite(userId: Long, message: String, requestId: Long)
    private external fun nativeRequestJoin(userId: Long, requestId: Long)
    private external fun nativeAccept(inviteId: Long)
    private external fun nativeDismiss(inviteId: Long)
    private external fun nativeLookUp(userIds: LongArray)

    companion object {
        private const val PUMP_MS = 33L
        private val activityAttached = CountDownLatch(1)
        @Volatile private var activityInitOk = false

        /** The SDK's Android initializer needs an activity. Reflective so the module builds without the aar. */
        fun attach(activity: Activity) {
            activityInitOk = runCatching {
                val init = Class.forName("com.discord.socialsdk.DiscordSocialSdkInit")
                val method = init.getMethod("setEngineActivity", Activity::class.java)
                // Static in the Java sample; a Kotlin object would need its INSTANCE.
                val target = if (java.lang.reflect.Modifier.isStatic(method.modifiers)) null
                    else init.getField("INSTANCE").get(null)
                method.invoke(target, activity)
            }.isSuccess
            activityAttached.countDown()
        }
    }
}
