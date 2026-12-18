package eu.emufii.app.profile

import android.content.Context
import androidx.core.content.edit
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.network.DiscordLink
import eu.emufii.app.network.coordinatorStorageName
import eu.emufii.discord.DiscordTokenResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer

/**
 * Discord sign-in, as on the PC: one friend code and one friend list across a player's devices. The browser goes
 * through Discord and types back the code this app shows; the app polls with the verifier whose hash opened the flow.
 */
class DiscordAccount private constructor(context: Context) {

    enum class Choice { DISCORD, GUEST }

    enum class SocialGrant {
        UNKNOWN, GRANTED, CONSENT_REQUIRED, UNSUPPORTED, MISCONFIGURED, RETRYING;

        fun requiresConsent(profile: ServerProfile) =
            this == CONSENT_REQUIRED || (profile as? ServerProfile.Known)?.me?.relink == true
    }

    enum class Failure { UNAVAILABLE, MISCONFIGURED, UNREACHABLE, TIMEOUT, EXPIRED, REFUSED }

    sealed interface Step {
        data object Idle : Step
        data object Starting : Step
        data class Waiting(val code: String, val url: String) : Step
        data class Failed(val failure: Failure) : Step
    }

    data class Linked(val name: String, val at: Long)

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(coordinatorStorageName("discord_account"), Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client = CoordinatorClient()
    private var job: Job? = null

    private val _choice = MutableStateFlow(prefs.getString(KEY_CHOICE, null)?.let { runCatching { Choice.valueOf(it) }.getOrNull() })
    /** Null until the player picked Discord or no account: the start screen asks once. */
    val choice: StateFlow<Choice?> = _choice.asStateFlow()

    private val _linked = MutableStateFlow(prefs.getString(KEY_NAME, null)?.takeIf { _choice.value == Choice.DISCORD }
        ?.let { Linked(it, prefs.getLong(KEY_AT, 0L)) })
    val linked: StateFlow<Linked?> = _linked.asStateFlow()

    private val _step = MutableStateFlow<Step>(Step.Idle)
    val step: StateFlow<Step> = _step.asStateFlow()

    private val _signedIn = MutableSharedFlow<Linked>(extraBufferCapacity = 1)
    val signedIn: SharedFlow<Linked> = _signedIn.asSharedFlow()

    private val _socialGrant = MutableStateFlow(SocialGrant.UNKNOWN)
    val socialGrant: StateFlow<SocialGrant> = _socialGrant.asStateFlow()
    private var tokenJob: Job? = null

    @Synchronized
    fun resetSocialGrant() {
        tokenJob?.cancel()
        tokenJob = null
        _socialGrant.value = SocialGrant.UNKNOWN
    }

    /** The active device uses the access token from the account's existing Discord sign-in. */
    @Synchronized
    fun socialToken(answer: (DiscordTokenResult) -> Unit) {
        tokenJob?.cancel()
        tokenJob = scope.launch {
            val reply = client.discordToken(ProfileStore(appContext).profile.value.id, AvatarSync.get(appContext).ownerKey())
            val grant = when (val error = reply.exceptionOrNull()) {
                null -> SocialGrant.GRANTED
                is CoordinatorError.NotFound -> if (error.detail == "no account") SocialGrant.CONSENT_REQUIRED else SocialGrant.UNSUPPORTED
                is CoordinatorError.Http -> when (error.status) {
                    409 -> SocialGrant.CONSENT_REQUIRED
                    403 -> SocialGrant.UNKNOWN
                    503 -> if (error.detail == DISCORD_MISMATCH) SocialGrant.MISCONFIGURED else SocialGrant.RETRYING
                    else -> SocialGrant.RETRYING
                }
                is CoordinatorError.Offline -> SocialGrant.UNKNOWN
                else -> SocialGrant.RETRYING
            }
            _socialGrant.value = grant
            answer(when (grant) {
                SocialGrant.GRANTED -> DiscordTokenResult.Granted(reply.getOrThrow())
                SocialGrant.RETRYING -> DiscordTokenResult.Retry
                else -> DiscordTokenResult.Unavailable
            })
        }
    }

    /** The same [profileStore] the screens draw from: the adopted code and picture show at once. */
    fun start(profileStore: ProfileStore, friendStore: FriendStore) {
        if (job?.isActive == true) return
        if (_linked.value != null && !_socialGrant.value.requiresConsent(ProfileSync.get(appContext).server.value)) return
        job = scope.launch {
            _step.value = Step.Starting
            val verifier = ByteArray(32).also { SecureRandom().nextBytes(it) }.hex()
            val challenge = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()).hex()
            val begun = client.discordStart(challenge).getOrElse {
                _step.value = Step.Failed(failureOf(it))
                return@launch
            }
            _step.value = Step.Waiting(begun.confirm.orEmpty(), begun.url)
            val deadline = System.currentTimeMillis() + SIGN_IN_MS
            while (System.currentTimeMillis() < deadline) {
                delay(POLL_MS)
                val profile = profileStore.profile.value
                val reply = client.discordPoll(
                    state = begun.state,
                    verifier = verifier,
                    id = profile.id,
                    key = AvatarSync.get(appContext).ownerKey(),
                    friends = friendStore.friends.value.map { it.code },
                )
                val error = reply.exceptionOrNull()
                // The phone between two networks while the player is in the browser: ask again.
                if (error is CoordinatorError.Unreachable) continue
                if (error != null) {
                    _step.value = Step.Failed(failureOf(error))
                    return@launch
                }
                val link = reply.getOrNull() ?: continue
                adopt(link, profileStore, friendStore)
                return@launch
            }
            _step.value = Step.Failed(Failure.TIMEOUT)
        }
    }

    private var opened: Step.Waiting? = null

    /** True once per sign-in: coming back from the browser must not send the player there again. */
    fun takeBrowserTurn(waiting: Step.Waiting): Boolean {
        if (_step.value !== waiting || opened === waiting) return false
        opened = waiting
        return true
    }

    fun cancel() {
        job?.cancel()
        _step.value = Step.Idle
    }

    fun dismissFailure() {
        if (_step.value is Step.Failed) _step.value = Step.Idle
    }

    fun continueAsGuest() = signOut()

    /** The friend code stays this device's: signing out only stops following the account. */
    fun signOut() {
        cancel()
        resetSocialGrant()
        if (_choice.value == Choice.DISCORD) DeviceSession.invalidateIdentity()
        prefs.edit {
            putString(KEY_CHOICE, Choice.GUEST.name)
            remove(KEY_NAME)
            remove(KEY_AT)
        }
        _choice.value = Choice.GUEST
        _linked.value = null
        ProfileSync.get(appContext).clearDiscordAccount()
    }

    private suspend fun adopt(link: DiscordLink, profileStore: ProfileStore, friendStore: FriendStore) {
        val picture = link.avatarUrl?.let { discordPicture(it) }
        resetSocialGrant()
        DeviceSession.invalidateIdentity()
        ProfileSync.get(appContext).adoptKey(link.key)
        profileStore.adoptId(link.id)
        if (link.accountSwitched) friendStore.clear() else friendStore.remove(link.id)
        for (code in link.friends) friendStore.addAgreed(code, null, link.id)
        if (link.name.isNotBlank()) profileStore.setName(nicknameFrom(link.name))
        picture?.let { profileStore.setAvatar(it) }
        val linked = Linked(link.name.ifBlank { profileStore.profile.value.name }, System.currentTimeMillis())
        prefs.edit {
            putString(KEY_CHOICE, Choice.DISCORD.name)
            putString(KEY_NAME, linked.name)
            putLong(KEY_AT, linked.at)
        }
        _choice.value = Choice.DISCORD
        _linked.value = linked
        _step.value = Step.Idle
        if (eu.emufii.app.notify.AppForeground.visible.value) DeviceSession.activate()
        _signedIn.tryEmit(linked)
    }

    /** An animated picture too heavy for the coordinator is fetched again at half the size. */
    private suspend fun discordPicture(url: String): ByteArray? = withContext(Dispatchers.IO) {
        for (size in listOf(256, 128)) {
            val bytes = runCatching { download(url.replace(Regex("size=\\d+"), "size=$size")) }.getOrNull() ?: return@withContext null
            val gif = bytes.size >= 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "GIF8"
            if (gif && bytes.size > eu.emufii.app.network.ANIMATED_AVATAR_MAX_BYTES && size != 128) continue
            if (!AvatarSync.isSanePicture(bytes)) return@withContext null
            return@withContext bytes
        }
        null
    }

    private fun download(url: String): ByteArray {
        require(url.startsWith("https://cdn.discordapp.com/")) { "not a Discord picture" }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 6000
        conn.readTimeout = 10_000
        try {
            check(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
            return conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    out.write(chunk, 0, n)
                    check(out.size() <= PICTURE_MAX_BYTES) { "picture too large" }
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun failureOf(error: Throwable): Failure = when (error) {
        is CoordinatorError.NotFound -> Failure.EXPIRED
        is CoordinatorError.Offline -> Failure.UNAVAILABLE
        is CoordinatorError.Http -> when (error.status) {
            503 -> if (error.detail == DISCORD_MISMATCH) Failure.MISCONFIGURED else Failure.UNAVAILABLE
            400, 403 -> Failure.REFUSED
            else -> Failure.UNREACHABLE
        }
        else -> Failure.UNREACHABLE
    }

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

    companion object {
        private const val DISCORD_MISMATCH = "discord application mismatch"
        private const val KEY_CHOICE = "choice"
        private const val KEY_NAME = "name"
        private const val KEY_AT = "linked_at"
        private const val POLL_MS = 2000L
        private const val SIGN_IN_MS = 5 * 60 * 1000L
        private const val PICTURE_MAX_BYTES = 4 * 1024 * 1024

        @Volatile
        private var instance: DiscordAccount? = null

        fun get(context: Context): DiscordAccount =
            instance ?: synchronized(this) { instance ?: DiscordAccount(context).also { instance = it } }

        /** Emulators take a plain nickname: no accents or symbols, which break some netplay forms. */
        fun nicknameFrom(discordName: String): String {
            val plain = Normalizer.normalize(discordName, Normalizer.Form.NFD)
                .filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' }
                .take(Profile.MAX_NAME_LENGTH)
                .ifEmpty { Profile.DEFAULT_NAME }
            val random = SecureRandom()
            return plain.padEnd(Profile.MIN_NAME_LENGTH).let { padded ->
                padded.map { if (it == ' ') ('0' + random.nextInt(10)) else it }.joinToString("")
            }
        }
    }
}
