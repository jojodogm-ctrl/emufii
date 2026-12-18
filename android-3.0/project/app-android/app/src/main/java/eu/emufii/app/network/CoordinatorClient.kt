package eu.emufii.app.network

import eu.emufii.app.BuildConfig
import eu.emufii.app.library.Console
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import eu.emufii.app.wg.GuestReceipt
import eu.emufii.app.wg.WgTunnelInfo
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import eu.emufii.app.profile.Profile

const val COORDINATOR_BASE_URL: String = BuildConfig.COORDINATOR_BASE_URL

// Older previews used the live coordinator. Its account and device credentials belong to that server.
internal fun coordinatorStorageName(name: String): String =
    if (BuildConfig.BUILD_TYPE == "preview") "${name}_test" else name

data class CreatedSession(
    val code: String,
    val subnet: String,
    val token: String,
    val room: RoomRef? = null,
    val ds: eu.emufii.app.ds.DsSessionSpec? = null,
    val memberToken: String? = null,
    val roomBackend: String? = null
)

sealed class CoordinatorError(message: String) : Exception(message) {
    /** 404: no such session, or one purged after its TTL. */
    class NotFound(val detail: String? = null) : CoordinatorError("session not found")

    class Unreachable(cause: Throwable) : CoordinatorError(cause.message ?: "unreachable")

    /** [detail] is the coordinator's own word for the refusal, when it gave one. */
    open class Http(val status: Int, val detail: String? = null, message: String = "HTTP $status") : CoordinatorError(message)

    class Maintenance(val service: String, val notice: String, val until: Long?) : Http(503, "maintenance")
    class UpdateRequired : Http(426, "update_required", "Update Emufii to use online services.")

    /** The account's lease is on another device: nothing left this one. Still a 409 for the callers that test it. */
    class DeviceInactive : Http(409, null, "device inactive")

    /** Emufii Online is off: nothing left the device. */
    class Offline : CoordinatorError("emufii online off")
}

internal object CoordinatorGate {
    fun refusal(path: String, method: String, online: Boolean, deviceActive: Boolean): CoordinatorError? = when {
        !online -> CoordinatorError.Offline()
        !deviceActive && (path == "/me" || method != "GET" && (path.startsWith("/sessions") || path.startsWith("/parties"))) ->
            CoordinatorError.DeviceInactive()
        else -> null
    }
}

/** [id] is the per-session handle; [avatar] the picture hash, null without one. */
/** [setup] is null from an app that does not report it: nobody waits on that player. */
data class Member(
    val id: String,
    val name: String,
    val forSeconds: Int,
    val avatar: String? = null,
    val setup: Boolean? = null,
    val host: Boolean = false,
    val frame: String? = null
)

data class Heartbeat(
    val players: Int,
    val memberToken: String?,
    val memberHandle: String?
)

data class FriendRequest(val code: String, val name: String?)

data class DiscordFriendLink(val discordId: Long, val code: String, val name: String?)

data class SessionInvite(
    val from: String,
    val name: String?,
    val code: String,
    val romTitle: String?,
    val romTitleId: String?,
)

/** [party] is the party's name, [name] the inviter's; [secret] admits through `/parties/:code/join`. */
data class PartyInvite(
    val code: String,
    val party: String?,
    val from: String,
    val name: String?,
    val secret: String,
)

data class FriendInbox(
    val requests: List<FriendRequest>,
    val accepted: List<FriendRequest>,
    val invites: List<SessionInvite>,
    val partyInvites: List<PartyInvite> = emptyList(),
)

data class RelayRegion(val id: String, val name: String, val pingHost: String)

data class RoomRef(val host: String, val port: Int, val password: String?, val backend: String? = null)

data class RemoteSession(
    val code: String,
    val subnet: String,
    val hostIp: String?,
    val port: Int?,
    val romTitleId: String?,
    val romTitle: String?,
    val hostName: String?,
    val room: RoomRef?,
    /** Null from a host on an older app: no warning rather than a false one. */
    val emulatorVersion: String?,
    /** CRC32 of the host's DS ROM file; null from older hosts. */
    val romHash: String?,
    /** The relay region the session runs on; null from an older coordinator. */
    val region: String?,
    /** True when missing, so an old coordinator does not block every guest. */
    val hostReady: Boolean,
    val members: List<Member>,
    /** Null from a host app that does not report it: its guests launch without waiting. */
    val hostLaunched: Boolean? = null,
    val ds: eu.emufii.app.ds.DsSessionSpec? = null,
    val dsRuntime: JSONObject? = null,
    val transport: String? = null,
    val dsMetadataPresent: Boolean = ds != null || dsRuntime != null,
    val roomBackend: String? = null,
    val console: Console? = null,
    val block: String? = null,
) {
    val hostedAzahar: Boolean get() = roomBackend == "azahar"
    val hostedAemu: Boolean get() = roomBackend == "aemu"
    val readyToJoin: Boolean get() = when {
        hostedAemu -> hostReady && room?.backend == "aemu"
        hostedAzahar -> hostReady && room != null
        else -> hostIp != null
    }
}

data class FriendsReply(
    val present: Map<String, FriendPresence>,
    val names: Map<String, String>,
    val avatars: Map<String, String> = emptyMap(),
    val lastGames: Map<String, LastGame> = emptyMap(),
    val animatedAvatars: Map<String, String> = emptyMap(),
    /** Friend code to Discord user id, only for friends who list this player back. */
    val discordIds: Map<String, Long> = emptyMap(),
    val banners: Map<String, String> = emptyMap(),
    val animatedBanners: Map<String, String> = emptyMap(),
    val frames: Map<String, String> = emptyMap(),
)

/** `POST /profile/me`: [relink] when the account predates the scope that reads the Spark+ role. */
data class SparkProfile(
    val account: Boolean,
    val spark: Boolean,
    val relink: Boolean,
    val banner: String?,
    val bannerAnimated: String?,
    val frame: String?,
)

/** [animatedRefused]: the still was kept, the GIF dropped, the owner not being Spark+. */
data class UploadReply(val hash: String, val animated: String?, val animatedRefused: Boolean)

data class DiscordStart(val state: String, val url: String, val confirm: String?)

data class DiscordLink(
    val id: String,
    val key: String,
    val friends: List<String>,
    val name: String,
    val created: Boolean,
    val avatarUrl: String?,
    val accountSwitched: Boolean = false,
)

data class LastGame(val title: String, val titleId: String?, val at: Long)

data class FriendPresence(
    val name: String?,
    val sessionCode: String?,
    val romTitle: String?,
    val romTitleId: String?,
    val players: Int,
    val ready: Boolean,
    val away: Boolean = false
)

/** A theme the player sent to the store: `pending`, `approved`, `hidden`, `revoked` or `refused` with its [reason]. */
class ThemeSubmission(val id: String, val name: String, val version: String, val status: String, val reason: String?, val likes: Int, val installs: Int)

data class OpenSession(
    val code: String,
    val romTitle: String?,
    val romTitleId: String?,
    val hostName: String?,
    val players: Int,
    val ready: Boolean,
    val ageSeconds: Int,
    val hostFrame: String? = null,
    val hostHandle: String? = null,
    val hostAvatar: String? = null,
    val ds: eu.emufii.app.ds.DsSessionSpec? = null,
    val dsRuntime: JSONObject? = null,
    val transport: String? = null,
    val dsMetadataPresent: Boolean = ds != null || dsRuntime != null,
    val console: Console? = null,
)

private const val THEME_INDEX_MAX = 4 * 1024 * 1024
private const val THEME_PACKAGE_MAX = 20 * 1024 * 1024
private const val THEME_PREVIEW_MAX = 8 * 1024 * 1024

class CoordinatorClient internal constructor(private val baseUrl: String, private val isOnline: () -> Boolean) {
    @JvmOverloads
    constructor(baseUrl: String = COORDINATOR_BASE_URL) : this(baseUrl, { eu.emufii.app.settings.EmufiiOnline.enabled.value })

    private val azaharGuest = AzaharGuestMembership()
    private val azaharGuestLock = Mutex()
    data class OnlineUpdate(val version: String, val downloadUrl: String, val dismissed: Boolean = false)
    suspend fun party(path: String, method: String = "GET", body: JSONObject? = null, token: String? = null): Result<JSONObject> =
        request("/parties$path", method, body, 10_000, token).mapCatching(::JSONObject)

    companion object {
        private val updateRequired = MutableStateFlow<OnlineUpdate?>(null)
        val requiredOnlineVersion = updateRequired.asStateFlow()
        private val releaseOrigin = java.net.URI(COORDINATOR_BASE_URL).resolve("/")

        fun dismissOnlineUpdate(update: OnlineUpdate) {
            updateRequired.compareAndSet(update, update.copy(dismissed = true))
        }

        internal fun checkOnlineVersion(conn: HttpURLConnection, status: Int, userInitiated: Boolean) {
            if (status != 426) return
            val version = conn.getHeaderField("X-Emufii-Update-Required") ?: return
            if (conn.url.toURI().resolve("/") != releaseOrigin) {
                throw CoordinatorError.Http(426, "update_required", "This coordinator requires Emufii build $version.")
            }
            val download = if (BuildConfig.BUILD_TYPE == "preview") URL(conn.url, "/download?channel=preview").toString()
            else conn.getHeaderField("X-Emufii-Update-Url")
                ?.takeIf { it.startsWith("https://") }
                ?: URL(conn.url, "/download").toString()
            val update = OnlineUpdate(version, download)
            updateRequired.update { previous ->
                if (!userInitiated && previous?.copy(dismissed = false) == update) previous else update
            }
            throw CoordinatorError.UpdateRequired()
        }
        @Volatile
        var identityKey: String? = null
        @Volatile var deviceId: String? = null
        @Volatile var deviceActive: Boolean = true
    }

    private fun JSONObject.putIdentityKey(): JSONObject = apply {
        identityKey?.let { put("key", it) }
        deviceId?.let { put("deviceId", it) }
    }

    suspend fun deviceLease(id: String, key: String, deviceId: String, name: String, activate: Boolean): Result<eu.emufii.app.profile.DeviceLease> =
        request(if (activate) "/devices/activate" else "/devices/heartbeat", "POST",
            JSONObject().put("id", id).put("key", key).put("deviceId", deviceId).put("name", name)).mapCatching { raw ->
            val json = JSONObject(raw)
            eu.emufii.app.profile.DeviceLease(json.getBoolean("active"), json.stringOrNull("deviceName"), json.stringOrNull("deviceId"),
                ownDiscordId = json.stringOrNull("discordId"))
        }.recoverCatching { error ->
            if (error is CoordinatorError.NotFound) eu.emufii.app.profile.DeviceLease(active = true, legacy = true)
            else throw error
        }

    suspend fun createSession(
        code: String,
        romTitleId: String?,
        romTitle: String?,
        hostName: String? = null,
        hostId: String? = null,
        console: String? = null,
        private: Boolean = false,
        region: String? = null,
        /** Handed to guests, who warn when theirs differs. */
        emulatorVersion: String? = null,
        romHash: String? = null,
        ds: eu.emufii.app.ds.DsSessionSpec? = null,
        managedAzahar: Boolean = false
    ): Result<CreatedSession> = request(
        path = "/sessions",
        method = "POST",
        body = JSONObject().apply {
            put("code", code)
            if (romTitleId != null) put("rom_title_id", romTitleId)
            if (romTitle != null) put("rom_title", romTitle)
            if (hostName != null) put("host_name", hostName)
            if (hostId != null) {
                put("host_id", hostId)
                putIdentityKey()
            }
            if (console != null) put("console", console)
            if (private) put("private", true)
            if (region != null) put("region", region)
            if (emulatorVersion != null) put("emulator_version", emulatorVersion)
            if (romHash != null) put("rom_hash", romHash)
            if (ds != null) { put("transport", ds.transport); put("ds", ds.toJson()) }
            if (managedAzahar) put("room_backend", "azahar")
        },
        readTimeout = if (managedAzahar) 22_000 else 15_000,
        userInitiated = true
    ).mapCatching { text ->
        val json = JSONObject(text)
        CreatedSession(
            json.getString("code"),
            if (managedAzahar) json.stringOrNull("subnet").orEmpty()
            else if (json.optString("transport") in setOf("ds-hle", "ds-local")) "" else json.getString("subnet"),
            json.optString("token"),
            if (managedAzahar) runCatching { json.roomOrNull() }.getOrNull() else json.roomOrNull(),
            eu.emufii.app.ds.DsSessionSpec.parse(json), json.stringOrNull("member_token"), json.stringOrNull("room_backend")
        )
    }

    suspend fun patchSession(
        code: String,
        hostIp: String,
        port: Int,
        token: String?
    ): Result<Unit> = request(
        path = "/sessions/$code",
        method = "PATCH",
        body = JSONObject().apply {
            put("host_ip", hostIp)
            put("port", port)
        },
        bearer = token
    ).map { }

    suspend fun setHostReady(
        code: String,
        ready: Boolean,
        token: String?
    ): Result<Unit> = request(
        path = "/sessions/$code",
        method = "PATCH",
        body = JSONObject().apply { put("host_ready", ready) },
        bearer = token
    ).map { }

    suspend fun setHostLaunched(
        code: String,
        launched: Boolean,
        token: String?
    ): Result<Unit> = request(
        path = "/sessions/$code",
        method = "PATCH",
        body = JSONObject().apply { put("host_launched", launched) },
        bearer = token
    ).map { }

    suspend fun publishLobby(code: String, token: String?, ready: Boolean, launched: Boolean): Result<Unit> = request(
        path = "/sessions/$code",
        method = "PATCH",
        body = JSONObject().apply {
            put("host_ready", ready)
            put("host_launched", launched)
        },
        bearer = token
    ).map { }

    suspend fun getSession(code: String, userInitiated: Boolean = false): Result<RemoteSession> =
        request(path = "/sessions/$code", method = "GET", userInitiated = userInitiated).mapCatching { text ->
            val json = JSONObject(text)
            RemoteSession(
                code = json.getString("code"),
                subnet = if (json.optString("room_backend") == "azahar") json.stringOrNull("subnet").orEmpty()
                    else if (json.optString("transport") in setOf("ds-hle", "ds-local")) "" else json.getString("subnet"),
                hostIp = json.stringOrNull("host_ip"),
                port = json.intOrNull("port"),
                romTitleId = json.stringOrNull("rom_title_id"),
                romTitle = json.stringOrNull("rom_title"),
                hostName = json.stringOrNull("host_name"),
                room = json.roomOrNull(),
                emulatorVersion = json.stringOrNull("emulator_version"),
                romHash = json.stringOrNull("rom_hash"),
                region = json.stringOrNull("region"),
                hostReady = json.optBoolean("host_ready", json.optString("room_backend") != "aemu"),
                members = json.optJSONArray("members").map { m ->
                    Member(
                        id = m.getString("id"),
                        name = m.optString("name", Profile.DEFAULT_NAME),
                        forSeconds = m.optInt("for_s", 0),
                        avatar = m.stringOrNull("avatar"),
                        setup = m.boolOrNull("setup"),
                        host = m.optBoolean("host", false),
                        frame = frameIdOrNull(m.stringOrNull("frame"))
                    )
                },
                hostLaunched = json.boolOrNull("host_launched"),
                roomBackend = json.stringOrNull("room_backend"),
                console = json.stringOrNull("console")?.let(Console::forFolder),
                block = json.stringOrNull("block"),
                ds = eu.emufii.app.ds.DsSessionSpec.parse(json), dsRuntime = json.optJSONObject("runtime"),
                transport = json.stringOrNull("transport"),
                dsMetadataPresent = json.has("ds") || json.has("runtime")
            )
        }

    /** The regions a session can be placed in. A coordinator from before regions answers 404. */
    suspend fun listRelays(): Result<List<RelayRegion>> =
        request(path = "/relays", method = "GET").mapCatching { text ->
            JSONObject(text).optJSONArray("relays").map { r ->
                RelayRegion(r.getString("id"), r.optString("name"), r.getString("ping_host"))
            }
        }

    suspend fun listSessions(userInitiated: Boolean = false): Result<List<OpenSession>> =
        request(path = "/sessions", method = "GET", userInitiated = userInitiated).mapCatching { text ->
            JSONObject(text).optJSONArray("sessions").map(::parseOpenSession)
        }

    /** The coordinator drops members that fall silent: this repeats for the whole session. */
    /** Best effort, never awaited by the UI: the server had no trace of why a guest never arrived. */
    suspend fun reportJoinFailure(reason: String, console: String?, code: String) {
        request(
            path = "/telemetry/join",
            method = "POST",
            body = JSONObject().apply {
                put("reason", reason)
                if (console != null) put("console", console)
                put("code", code)
            }
        )
    }

    suspend fun reportEvent(event: String, console: String, code: String, role: String, detail: String?, emu: String?) {
        request(
            path = "/telemetry/event",
            method = "POST",
            body = JSONObject().apply {
                put("event", event)
                put("console", console)
                put("code", code)
                put("role", role)
                if (detail != null) put("detail", detail)
                if (emu != null) put("emu", emu)
            }
        )
    }

    suspend fun heartbeat(
        code: String,
        id: String,
        name: String,
        rttMs: Int? = null,
        setup: Boolean? = null
    ): Result<Heartbeat> = tunnelHeartbeat(code, id, name, rttMs, setup, null)

    internal suspend fun tunnelHeartbeat(
        code: String, id: String, name: String, rttMs: Int?, setup: Boolean?, receipt: GuestReceipt?,
    ): Result<Heartbeat> = request(
        path = "/sessions/$code/members",
        method = "POST",
        body = JSONObject().apply {
            put("id", id)
            put("name", name)
            // Round trip to the session's relay: lag reports read against distance.
            if (rttMs != null) put("rtt_ms", rttMs)
            if (setup != null) put("setup", setup)
            if (receipt != null) put("guest_leave_sha256", receipt.commitment)
            putIdentityKey()
        }
    ).mapCatching { text ->
        val json = JSONObject(text)
        Heartbeat(
            json.optInt("players", 0),
            if (receipt != null && json.opt("guest_leave_bound") == true) receipt.bearer
            else json.optString("member_token").ifBlank { null },
            json.optString("member_handle").ifBlank { null }
        )
    }

    suspend fun leaveSession(code: String, id: String, token: String?): Result<Unit> =
        request(path = "/sessions/$code/members/$id", method = "DELETE", bearer = token).map { }

    suspend fun joinAzaharSession(code: String, id: String, name: String): Result<Heartbeat> =
        joinRelaySession(code, id, name)

    suspend fun pulseAzaharSession(code: String, id: String, name: String, rttMs: Int?, setup: Boolean): Result<Heartbeat> =
        pulseRelaySession(code, id, name, rttMs, setup)

    suspend fun leaveAzaharSession(code: String, id: String): Result<Unit> = leaveRelaySession(code, id)

    suspend fun forgetAzaharSession(code: String, id: String) = forgetRelaySession(code, id)

    internal suspend fun joinRelaySession(code: String, id: String, name: String): Result<Heartbeat> = azaharGuestLock.withLock {
        azaharGuest.join(code, id)
        heartbeat(code, id, name).onSuccess(azaharGuest::heartbeat)
    }

    internal suspend fun pulseRelaySession(
        code: String, id: String, name: String, rttMs: Int? = null, setup: Boolean? = null,
    ): Result<Heartbeat> =
        azaharGuestLock.withLock {
            if (!azaharGuest.active(code, id)) return@withLock Result.failure(CoordinatorError.NotFound())
            heartbeat(code, id, name, rttMs, setup).onSuccess(azaharGuest::heartbeat)
        }

    internal suspend fun leaveRelaySession(code: String, id: String): Result<Unit> = azaharGuestLock.withLock {
        val token = azaharGuest.leave(code, id)
            ?: return@withLock Result.failure(CoordinatorError.Http(403, "membership_token_unavailable"))
        val result = leaveSession(code, id, token)
        if (result.isSuccess || result.exceptionOrNull() is CoordinatorError.NotFound) azaharGuest.clear(code, id)
        result
    }

    internal suspend fun forgetRelaySession(code: String, id: String) = azaharGuestLock.withLock {
        azaharGuest.clear(code, id)
    }

    suspend fun deleteSession(code: String, token: String?): Result<Unit> =
        request(path = "/sessions/$code", method = "DELETE", readTimeout = 8000, bearer = token)
            .map { }

    suspend fun announcePresence(
        id: String,
        name: String,
        inSession: Boolean = false,
        status: eu.emufii.app.profile.OnlineStatus? = null
    ): Result<Unit> = request(
        path = "/me",
        method = "POST",
        body = JSONObject().apply {
            put("id", id)
            put("name", name)
            put("in_session", inSession)
            if (status != null) put("status", status.wire)
            putIdentityKey()
        }
    ).map { }

    /** Null hides it: the coordinator forgets the last one at once. */
    suspend fun announceLastGame(id: String, title: String?, titleId: String?): Result<Unit> = request(
        path = "/me",
        method = "POST",
        body = JSONObject().apply {
            put("id", id)
            putIdentityKey()
            if (title == null) put("last_game", JSONObject.NULL)
            else put("last_game", JSONObject().apply {
                put("title", title)
                if (titleId != null) put("title_id", titleId)
            })
        }
    ).map { }

    /** [key] is the device's own, drawn once; see `coordinator/avatars.js`. */
    suspend fun uploadAvatar(id: String, key: String, webp: ByteArray, gif: ByteArray? = null): Result<UploadReply> = request(
        path = "/avatar",
        method = "PUT",
        body = JSONObject().apply {
            put("id", id)
            put("key", key)
            put("image", android.util.Base64.encodeToString(webp, android.util.Base64.NO_WRAP))
            // Next to the still picture, which older apps keep fetching.
            if (gif != null) put("animated", android.util.Base64.encodeToString(gif, android.util.Base64.NO_WRAP))
        },
        readTimeout = if (gif != null) 30_000 else 10_000
    ).mapCatching { parseUploadReply(JSONObject(it)) }

    /** 404 from a coordinator without Spark+: the banner stays on the device, frames are not offered. */
    suspend fun profileMe(id: String, key: String): Result<SparkProfile> = request(
        path = "/profile/me",
        method = "POST",
        body = JSONObject().apply {
            put("id", id)
            put("key", key)
        },
        readTimeout = 8000
    ).mapCatching { parseSparkProfile(JSONObject(it)) }

    suspend fun uploadBanner(id: String, key: String, webp: ByteArray, gif: ByteArray? = null): Result<UploadReply> = request(
        path = "/banner",
        method = "PUT",
        body = JSONObject().apply {
            put("id", id)
            put("key", key)
            put("image", android.util.Base64.encodeToString(webp, android.util.Base64.NO_WRAP))
            if (gif != null) put("animated", android.util.Base64.encodeToString(gif, android.util.Base64.NO_WRAP))
        },
        readTimeout = if (gif != null) 60_000 else 15_000
    ).mapCatching { parseUploadReply(JSONObject(it)) }

    suspend fun deleteBanner(id: String, key: String): Result<Unit> = request(
        path = "/banner/delete",
        method = "POST",
        body = JSONObject().apply {
            put("id", id)
            put("key", key)
        }
    ).map { }

    /** Null takes the frame off, for anyone; choosing one is answered 403 unless Spark+. */
    suspend fun setFrame(id: String, key: String, frame: String?): Result<String?> = request(
        path = "/profile/frame",
        method = "POST",
        body = JSONObject().apply {
            put("id", id)
            put("key", key)
            put("frame", frame ?: JSONObject.NULL)
        }
    ).mapCatching { frameIdOrNull(JSONObject(it).stringOrNull("frame")) }

    suspend fun fetchBanner(id: String): Result<ByteArray> =
        requestBytes(path = "/banners/$id", method = "GET", maxBytes = BANNER_MAX_BYTES, readTimeout = 10_000)

    suspend fun fetchAnimatedBanner(id: String): Result<ByteArray> =
        requestBytes(path = "/banners/$id/animated", method = "GET", maxBytes = ANIMATED_BANNER_MAX_BYTES, readTimeout = 30_000)

    suspend fun deleteAvatar(id: String, key: String): Result<Unit> = request(
        path = "/avatar/delete",
        method = "POST",
        body = JSONObject().apply {
            put("id", id)
            put("key", key)
        }
    ).map { }

    /** Bounded: the coordinator refuses more than 48 KB, so anything larger is not its. */
    suspend fun fetchAvatar(id: String): Result<ByteArray> =
        requestBytes(path = "/avatars/$id", method = "GET", maxBytes = AVATAR_MAX_BYTES)

    suspend fun fetchAnimatedAvatar(id: String): Result<ByteArray> =
        requestBytes(path = "/avatars/$id/animated", method = "GET", maxBytes = ANIMATED_AVATAR_MAX_BYTES, readTimeout = 15_000)

    private fun discordRequest() = JSONObject().apply {
        val applicationId = eu.emufii.discord.BuildConfig.DISCORD_APPLICATION_ID
        if (applicationId > 0L) put("discordApplicationId", applicationId.toString())
    }

    /** The browser goes through Discord; the app only keeps [challenge]'s verifier and polls with it. */
    suspend fun discordStart(challenge: String): Result<DiscordStart> = request(
        path = "/auth/discord/start",
        method = "POST",
        body = discordRequest().put("challenge", challenge).put("app", BuildConfig.APPLICATION_ID),
        readTimeout = 8000
    ).mapCatching { text ->
        val json = JSONObject(text)
        DiscordStart(json.getString("state"), json.getString("url"), json.stringOrNull("confirm"))
    }

    /** Null while the browser has not finished. [id] and [key] are this device's, given to a new account. */
    suspend fun discordPoll(state: String, verifier: String, id: String, key: String, friends: List<String>): Result<DiscordLink?> = request(
        path = "/auth/discord/poll",
        method = "POST",
        body = JSONObject().apply {
            put("state", state)
            put("verifier", verifier)
            put("supportsAccountSwitch", true)
            put("id", id)
            put("key", key)
            put("friends", JSONArray(friends))
        },
        readTimeout = 8000
    ).mapCatching { text ->
        val json = JSONObject(text)
        if (json.optBoolean("pending")) return@mapCatching null
        val friendCodes = json.optJSONArray("friends")
        DiscordLink(
            id = json.getString("id"),
            key = json.getString("key"),
            friends = if (friendCodes == null) emptyList() else (0 until friendCodes.length()).map { friendCodes.getString(it) },
            name = json.stringOrNull("name").orEmpty(),
            created = json.optBoolean("created"),
            avatarUrl = json.stringOrNull("avatar_url"),
            accountSwitched = json.optBoolean("accountSwitched"),
        )
    }

    /** The Social SDK's access token, from the account's own Discord sign-in; 409 "relink" when that grant cannot give one. */
    suspend fun discordToken(id: String, key: String): Result<String> = request(
        path = "/auth/discord/token",
        method = "POST",
        body = discordRequest().put("id", id).put("key", key),
    ).mapCatching { JSONObject(it).getString("access_token") }

    suspend fun fetchMemberAvatar(code: String, handle: String): Result<ByteArray> =
        requestBytes(path = "/sessions/$code/members/$handle/avatar", method = "GET", maxBytes = AVATAR_MAX_BYTES)

    /** "sent", or "mutual" when they had already asked: then both are friends now. */
    suspend fun sendFriendRequest(from: String, to: String, name: String): Result<String> = request(
        path = "/friends/request",
        method = "POST",
        body = JSONObject().apply {
            put("from", from)
            put("to", to)
            put("name", name)
            putIdentityKey()
        }
    ).mapCatching { JSONObject(it).optString("status", "sent") }

    suspend fun friendInbox(id: String): Result<FriendInbox> = request(
        path = "/friends/inbox",
        method = "POST",
        body = JSONObject().apply {
            put("id", id)
            putIdentityKey()
        }
    ).mapCatching { text ->
        val json = JSONObject(text)
        FriendInbox(
            requests = json.optJSONArray("requests").map { r ->
                FriendRequest(r.getString("from"), r.stringOrNull("name"))
            },
            accepted = json.optJSONArray("accepted").map { a ->
                FriendRequest(a.getString("id"), a.stringOrNull("name"))
            },
            invites = json.optJSONArray("invites").map { i ->
                SessionInvite(
                    from = i.getString("from"),
                    name = i.stringOrNull("name"),
                    code = i.getString("code"),
                    romTitle = i.stringOrNull("rom_title"),
                    romTitleId = i.stringOrNull("rom_title_id"),
                )
            },
            partyInvites = parsePartyInvites(json.optJSONArray("party_invites")),
        )
    }

    suspend fun inviteToParty(partyCode: String, memberToken: String?, from: String, to: String): Result<Unit> = request(
        path = "/parties/$partyCode/invites",
        method = "POST",
        body = JSONObject().apply {
            put("from", from)
            put("to", to)
            putIdentityKey()
        },
        bearer = memberToken
    ).map { }

    suspend fun dismissPartyInvite(id: String, partyCode: String): Result<Unit> = request(
        path = "/parties/invites/dismiss",
        method = "POST",
        body = JSONObject().apply {
            put("id", id)
            put("code", partyCode)
            putIdentityKey()
        }
    ).map { }

    suspend fun answerFriendRequest(id: String, from: String, accept: Boolean, name: String): Result<Unit> = request(
        path = "/friends/answer",
        method = "POST",
        body = JSONObject().apply {
            put("id", id)
            put("from", from)
            put("accept", accept)
            put("name", name)
            putIdentityKey()
        }
    ).map { }

    suspend fun inviteFriend(from: String, to: String, code: String, name: String): Result<Unit> = request(
        path = "/friends/invite",
        method = "POST",
        body = JSONObject().apply {
            put("from", from)
            put("to", to)
            put("code", code)
            put("name", name)
            putIdentityKey()
        }
    ).map { }

    suspend fun dismissInvite(id: String, from: String, code: String): Result<Unit> = request(
        path = "/friends/invite/dismiss",
        method = "POST",
        body = JSONObject().apply {
            put("id", id)
            put("from", from)
            put("code", code)
            putIdentityKey()
        }
    ).map { }

    /** Discord friends of this account who play on Emufii and list it back: their friend codes, by Discord id. */
    suspend fun discordFriends(id: String, discordIds: Collection<Long>): Result<List<DiscordFriendLink>> = request(
        path = "/friends/discord",
        method = "POST",
        body = JSONObject().apply {
            put("id", id)
            put("discord", JSONArray(discordIds.take(1000).map { it.toString() }))
            putIdentityKey()
        }
    ).mapCatching { body ->
        val list = JSONObject(body).optJSONArray("friends") ?: JSONArray()
        (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val discord = o.optString("discord").toLongOrNull() ?: return@mapNotNull null
            val code = eu.emufii.app.profile.FriendCode.normalize(o.optString("code")) ?: return@mapNotNull null
            DiscordFriendLink(discord, code, o.optString("name").takeIf { it.isNotBlank() }?.take(32))
        }
    }

    /** With [selfId] and the key, friends who list this player back show their private sessions too. */
    suspend fun friendStatuses(codes: List<String>, selfId: String?): Result<FriendsReply> {
        if (codes.isEmpty()) return Result.success(FriendsReply(emptyMap(), emptyMap()))
        return request(
            path = "/friends",
            method = "POST",
            body = JSONObject().apply {
                put("ids", JSONArray(codes))
                if (selfId != null && identityKey != null) {
                    put("id", selfId)
                    putIdentityKey()
                }
            }
        // mapCatching: a garbled reply (proxy page, truncated body) threw out of the poll loop and
        // crashed the app on every launch, since the friend that triggers the poll is saved.
        ).mapCatching { text ->
            val json = JSONObject(text)
            val present = json.optJSONArray("friends").map { f ->
                val session = f.optJSONObject("session")
                f.getString("id") to FriendPresence(
                    name = f.stringOrNull("name"),
                    sessionCode = session?.stringOrNull("code"),
                    romTitle = session?.stringOrNull("rom_title"),
                    romTitleId = session?.stringOrNull("rom_title_id"),
                    players = session?.optInt("players", 0) ?: 0,
                    ready = session?.optBoolean("ready", false) ?: false,
                    away = f.stringOrNull("status") == "away"
                )
            }.toMap()
            // Absent from older coordinators.
            val names = json.optJSONObject("names")?.let { n ->
                n.keys().asSequence().mapNotNull { k -> n.stringOrNull(k)?.let { k to it } }.toMap()
            } ?: emptyMap()
            val avatars = json.optJSONObject("avatars")?.let { a ->
                a.keys().asSequence().mapNotNull { k -> a.stringOrNull(k)?.let { k to it } }.toMap()
            } ?: emptyMap()
            val games = json.optJSONObject("last_games")?.let { g ->
                g.keys().asSequence().mapNotNull { k ->
                    val o = g.optJSONObject(k) ?: return@mapNotNull null
                    val title = o.stringOrNull("title") ?: return@mapNotNull null
                    k to LastGame(title, o.stringOrNull("title_id"), o.optLong("at", 0L))
                }.toMap()
            } ?: emptyMap()
            val animated = json.optJSONObject("animated_avatars")?.let { a ->
                a.keys().asSequence().mapNotNull { k -> a.stringOrNull(k)?.let { k to it } }.toMap()
            } ?: emptyMap()
            FriendsReply(
                present, names, avatars, games, animated, emptyMap(),
                banners = parseHashes(json.optJSONObject("banners")),
                animatedBanners = parseHashes(json.optJSONObject("animated_banners")),
                frames = parseFrames(json.optJSONObject("frames")),
            )
        }
    }

    suspend fun claimAddress(
        code: String,
        publicKey: String,
        name: String? = null,
        profileId: String? = null
    ): Result<WgTunnelInfo> = request(
        path = "/sessions/$code/peers",
        method = "POST",
        body = JSONObject().apply {
            put("public_key", publicKey)
            if (name != null) put("name", name)
            if (profileId != null) {
                put("id", profileId)
                putIdentityKey()
            }
        },
        readTimeout = 15_000
    ).mapCatching { text ->
        val json = JSONObject(text)
        val relay = json.optJSONObject("relay")
            ?: error("the coordinator has no relay configured")
        WgTunnelInfo(
            address = json.getString("ip"),
            // `isNull`, never `optString`: the latter returns "null" on a JSON null.
            hairpinAddress = if (json.isNull("hairpin_ip")) null
            else json.optString("hairpin_ip").takeIf { it.isNotBlank() },
            subnet = if(json.optString("transport") in setOf("ds-hle","ds-local"))"" else json.getString("subnet"),
            relayEndpoint = relay.getString("endpoint"),
            relayPublicKey = relay.getString("public_key"),
            relayAllowedIps = relay.getString("allowed_ips"),
            relayRegion = relay.stringOrNull("region"),
            block = json.stringOrNull("block"),
        ).also(::checkTunnelInfo)
    }

    /** Team notices and closed services; [CoordinatorError.NotFound] from a coordinator without them. */
    suspend fun bulletin(): Result<String> = request("/notices", "GET")

    /** The store's approved themes; [CoordinatorError.NotFound] when this coordinator has no store. */
    suspend fun themeIndex(language: String): Result<ByteArray> =
        requestBytes("/themes/index", "GET", readTimeout = 8000, maxBytes = THEME_INDEX_MAX, language = language)

    suspend fun themePackage(sha256: String): Result<ByteArray> =
        requestBytes("/themes/blob/$sha256", "GET", readTimeout = 30_000, maxBytes = THEME_PACKAGE_MAX)

    suspend fun themePreview(name: String): Result<ByteArray> =
        requestBytes("/themes/preview/$name", "GET", readTimeout = 10_000, maxBytes = THEME_PREVIEW_MAX)

    suspend fun likeTheme(id: String, key: String, theme: String, like: Boolean): Result<Int> = request(
        "/themes/$theme/like", "POST", JSONObject().put("id", id).put("key", key).put("like", like)
    ).map { JSONObject(it).getInt("likes") }

    suspend fun likedThemes(id: String, key: String): Result<Set<String>> = request(
        "/themes/liked", "POST", JSONObject().put("id", id).put("key", key)
    ).map { body -> JSONObject(body).optJSONArray("liked").let { a -> (0 until (a?.length() ?: 0)).map { a!!.getString(it) }.toSet() } }

    /** The package as base64 in the signed body: the coordinator checks it and queues it for the team. */
    suspend fun submitTheme(id: String, key: String, zip: ByteArray): Result<Unit> = request(
        "/themes/submit", "POST",
        JSONObject().put("id", id).put("key", key).put("zip", android.util.Base64.encodeToString(zip, android.util.Base64.NO_WRAP)),
        readTimeout = 60_000,
    ).map { }

    /** Whether the profile has an account that may publish, and what it sent. */
    suspend fun myThemes(id: String, key: String): Result<Pair<Boolean, List<ThemeSubmission>>> = request(
        "/themes/mine", "POST", JSONObject().put("id", id).put("key", key)
    ).map { text ->
        val o = JSONObject(text)
        o.optBoolean("linked") to o.optJSONArray("themes").map { t ->
            ThemeSubmission(
                id = t.getString("id"), name = t.optString("name"), version = t.optString("version"), status = t.optString("status"),
                reason = t.stringOrNull("reason"), likes = t.optInt("likes"), installs = t.optInt("installs"),
            )
        }
    }

    suspend fun withdrawTheme(id: String, key: String, theme: String): Result<Unit> = request(
        "/themes/$theme/withdraw", "POST", JSONObject().put("id", id).put("key", key)
    ).map { }

    suspend fun reportTheme(id: String, key: String, theme: String, reason: String): Result<Unit> = request(
        "/themes/$theme/report", "POST", JSONObject().put("id", id).put("key", key).put("reason", reason)
    ).map { }

    suspend fun themeInstalled(id: String, key: String, theme: String): Result<Unit> = request(
        "/themes/$theme/installed", "POST", JSONObject().put("id", id).put("key", key)
    ).map { }

    private suspend fun request(
        path: String,
        method: String,
        body: JSONObject? = null,
        readTimeout: Int = 4000,
        bearer: String? = null,
        userInitiated: Boolean = false
    ): Result<String> =
        requestBytes(path, method, body, readTimeout, bearer, userInitiated = userInitiated).map { String(it, Charsets.UTF_8) }

    suspend fun dsRequest(path:String, method:String, body:JSONObject?, bearer:String?, maxBytes:Int):Result<ByteArray> {
        require(eu.emufii.app.ds.DsCatalog.enabled && path.startsWith("/sessions/") && maxBytes in 1..38527422)
        return requestBytes(path,method,body,30_000,bearer,maxBytes)
    }

    private suspend fun requestBytes(
        path: String,
        method: String,
        body: JSONObject? = null,
        readTimeout: Int = 4000,
        bearer: String? = null,
        maxBytes: Int = Int.MAX_VALUE,
        language: String? = null,
        userInitiated: Boolean = false,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        CoordinatorGate.refusal(path, method, isOnline(), deviceActive)
            ?.let { return@withContext Result.failure(it) }
        // Replayed once, re-signed, when a refusal came with a server clock far from ours.
        val serverDate = LongArray(1)
        val sentAt = System.currentTimeMillis()
        val first = sendOnce(path, method, body, readTimeout, bearer, maxBytes, serverDate, language, userInitiated)
        val clockMoved = ClientAuth.learnServerClock(serverDate[0], sentAt, System.currentTimeMillis())
        val refused = (first.exceptionOrNull() as? CoordinatorError.Http)?.status == 403
        if (refused && clockMoved) sendOnce(path, method, body, readTimeout, bearer, maxBytes, serverDate, language, userInitiated)
        else first
    }

    private fun sendOnce(
        path: String,
        method: String,
        body: JSONObject?,
        readTimeout: Int,
        bearer: String?,
        maxBytes: Int,
        serverDate: LongArray,
        language: String?,
        userInitiated: Boolean,
    ): Result<ByteArray> =
        runCatching {
            val payload = body?.toString()
            val conn = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
                requestMethod = method
                if (language != null) setRequestProperty("Accept-Language", language)
                // A redirect would carry the client signature to another host.
                instanceFollowRedirects = false
                connectTimeout = 4000
                this.readTimeout = readTimeout
                if (body != null) {
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    doOutput = true
                }
                if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
                deviceId?.let { setRequestProperty("X-Emufii-Device", it) }
                setRequestProperty(ClientAuth.HEADER_CLIENT, ClientAuth.clientVersion)
                ClientAuth.sign(method, path, payload)?.let { s ->
                    setRequestProperty(ClientAuth.HEADER_AUTH, s.value)
                    setRequestProperty(ClientAuth.HEADER_TIMESTAMP, s.timestamp)
                }
            }
            try {
                // Sign `payload`, not `body.toString()`: two serialisations of one JSONObject need not match.
                payload?.let { conn.outputStream.use { out -> out.write(it.toByteArray(Charsets.UTF_8)) } }
                val status = conn.responseCode
                checkOnlineVersion(conn, status, userInitiated)
                serverDate[0] = conn.getHeaderFieldDate("Date", 0L)
                when {
                    status !in 200..299 -> throw refusalOf(conn, status)
                    // 204 has no body, and reading it would throw.
                    status == 204 || conn.contentLength == 0 -> ByteArray(0)
                    else -> conn.inputStream.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val chunk = ByteArray(8192)
                        while (true) {
                            val n = input.read(chunk)
                            if (n < 0) break
                            out.write(chunk, 0, n)
                            if (out.size() > maxBytes) throw java.io.IOException("response over $maxBytes bytes")
                        }
                        out.toByteArray()
                    }
                }
            } finally {
                conn.disconnect()
            }
        }.recoverCatching { err ->
            throw err as? CoordinatorError ?: CoordinatorError.Unreachable(err)
        }

    private fun refusalOf(conn: HttpURLConnection, status: Int): CoordinatorError {
        val body = runCatching {
            conn.errorStream?.use { input ->
                val bytes = ByteArray(2048)
                var size = 0
                while (size < bytes.size) {
                    val read = input.read(bytes, size, bytes.size - size)
                    if (read <= 0) break
                    size += read
                }
                JSONObject(String(bytes, 0, size, Charsets.UTF_8))
            }
        }.getOrNull()
        val detail = body?.optString("error")?.takeIf { it.isNotBlank() }
        return when {
            status == 404 -> CoordinatorError.NotFound(detail)
            status == 503 && detail == "maintenance" ->
                CoordinatorError.Maintenance(body.optString("service"), body.optString("message"), body.optLong("until").takeIf { it > 0 })
            else -> CoordinatorError.Http(status, detail)
        }
    }

    private fun JSONObject.stringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun JSONObject.intOrNull(key: String): Int? =
        if (has(key) && !isNull(key)) getInt(key) else null

    private fun JSONObject.boolOrNull(key: String): Boolean? =
        if (has(key) && !isNull(key)) getBoolean(key) else null

    private fun <T> JSONArray?.map(transform: (JSONObject) -> T): List<T> =
        if (this == null) emptyList() else (0 until length()).map { transform(getJSONObject(it)) }
}

private val PARTY_CODE = Regex("[A-Z]{3}-[0-9]{3}")
private val PARTY_SECRET = Regex("[a-z2-7]{20}")

/** Absent from older coordinators; a malformed entry is skipped, it never fails the inbox. */
internal fun parsePartyInvites(array: JSONArray?): List<PartyInvite> {
    if (array == null) return emptyList()
    return (0 until minOf(array.length(), 50)).mapNotNull { index ->
        val i = array.optJSONObject(index) ?: return@mapNotNull null
        fun text(key: String) = if (i.has(key) && !i.isNull(key)) i.optString(key).takeIf { it.isNotBlank() } else null
        val code = text("code")?.takeIf { PARTY_CODE.matches(it) } ?: return@mapNotNull null
        val secret = text("secret")?.takeIf { PARTY_SECRET.matches(it) } ?: return@mapNotNull null
        val from = text("from")?.let(eu.emufii.app.profile.FriendCode::normalize) ?: return@mapNotNull null
        PartyInvite(code, text("party")?.take(80), from, text("name")?.take(64), secret)
    }.distinctBy { it.code }
}

private const val AVATAR_MAX_BYTES = 48 * 1024
const val ANIMATED_AVATAR_MAX_BYTES = 1024 * 1024

/** `coordinator/banners.js`: a larger answer is not the coordinator's. */
const val BANNER_MAX_BYTES = 256 * 1024
const val ANIMATED_BANNER_MAX_BYTES = 4 * 1024 * 1024

private val HASH = Regex("[0-9a-f]{8,128}")
private val FRAME_ID = Regex("[a-z0-9_-]{1,32}")
private val FRIEND_CODE = Regex("[0-9A-Z]{12}")

private fun JSONObject.textOrNull(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotBlank() } else null

internal fun JSONObject.roomOrNull(): RoomRef? {
    val room = optJSONObject("room") ?: return null
    val backend = textOrNull("room_backend")
    if (backend == "azahar" && (!room.isNull("backend") || room.opt("port") !is Int ||
            room.opt("host") !is String || room.opt("password") !is String)) return null
    if (room.textOrNull("backend") == "aemu") {
        require(backend == "aemu") { "Unexpected PSP relay in session" }
        if (room.textOrNull("host") != eu.emufii.app.wg.WgConfig.RELAY_ADDRESS || room.opt("port") != 27312) return null
        return RoomRef(eu.emufii.app.wg.WgConfig.RELAY_ADDRESS, 27312, password = null, backend = backend)
    }
    val host = room.textOrNull("host") ?: return null
    if (backend == "aemu" || !room.has("port") || room.isNull("port") ||
        !room.has("password") || room.isNull("password")) return null
    return RoomRef(host, room.getInt("port"), room.getString("password"))
}

internal fun parseOpenSession(json: JSONObject): OpenSession = OpenSession(
    code = json.getString("code"),
    romTitle = json.textOrNull("rom_title"),
    romTitleId = json.textOrNull("rom_title_id"),
    console = json.textOrNull("console")?.let(Console::forFolder),
    hostName = json.textOrNull("host_name"),
    players = json.optInt("players", 0),
    ready = json.optBoolean("ready", false),
    ageSeconds = json.optInt("age_s", 0),
    hostFrame = frameIdOrNull(json.textOrNull("host_frame")),
    hostHandle = json.textOrNull("host_handle"),
    hostAvatar = json.textOrNull("host_avatar"),
    ds = eu.emufii.app.ds.DsSessionSpec.parse(json),
    dsRuntime = json.optJSONObject("runtime"),
    transport = json.textOrNull("transport"),
    dsMetadataPresent = json.has("ds") || json.has("runtime")
)

internal fun frameIdOrNull(value: String?): String? = value?.takeIf { FRAME_ID.matches(it) }

internal fun parseSparkProfile(json: JSONObject): SparkProfile = SparkProfile(
    account = json.optBoolean("account", false),
    spark = json.optBoolean("spark", false),
    relink = json.optBoolean("relink", false),
    banner = json.textOrNull("banner")?.takeIf { HASH.matches(it) },
    bannerAnimated = json.textOrNull("banner_animated")?.takeIf { HASH.matches(it) },
    frame = frameIdOrNull(json.textOrNull("frame")),
)

/** Older coordinators answer the avatar with its hash alone. */
internal fun parseUploadReply(json: JSONObject): UploadReply = UploadReply(
    hash = json.getString("hash"),
    animated = json.textOrNull("animated")?.takeIf { HASH.matches(it) },
    animatedRefused = json.textOrNull("animated_refused") != null,
)

/** Friend code to hash; a malformed entry is left out, it never fails the reply. */
internal fun parseHashes(json: JSONObject?): Map<String, String> {
    if (json == null) return emptyMap()
    return json.keys().asSequence().mapNotNull { code ->
        if (!FRIEND_CODE.matches(code)) return@mapNotNull null
        json.textOrNull(code)?.takeIf { HASH.matches(it) }?.let { code to it }
    }.toMap()
}

internal fun parseFrames(json: JSONObject?): Map<String, String> {
    if (json == null) return emptyMap()
    return json.keys().asSequence().mapNotNull { code ->
        if (!FRIEND_CODE.matches(code)) return@mapNotNull null
        frameIdOrNull(json.textOrNull(code))?.let { code to it }
    }.toMap()
}

/** These go into the WireGuard config as text: no line breaks, and the tunnel only ever covers 10.0.0.0/8. */
internal fun checkTunnelInfo(info: WgTunnelInfo) {
    val fields = listOfNotNull(
        info.address, info.hairpinAddress, info.subnet,
        info.relayEndpoint, info.relayPublicKey, info.relayAllowedIps
    )
    require(fields.none { it.contains('\n') || it.contains('\r') }) { "line break in tunnel info" }
    val private = Regex("""10\.\d{1,3}\.\d{1,3}\.\d{1,3}(/(\d{1,2}))?""")
    fun inTen(v: String) = private.matchEntire(v.trim())?.let { m ->
        (m.groupValues[2].toIntOrNull() ?: 32) in 8..32
    } == true
    require(inTen(info.address)) { "tunnel address outside 10.0.0.0/8" }
    info.hairpinAddress?.let { require(inTen(it)) { "hairpin address outside 10.0.0.0/8" } }
    require(info.relayAllowedIps.split(',').all { inTen(it) }) { "allowed IPs outside 10.0.0.0/8" }
}
