package eu.emufii.app.party

import android.content.Context
import android.os.Build
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.session.Session
import eu.emufii.discord.DiscordPresence
import eu.emufii.discord.DiscordRoomRef
import eu.emufii.discord.DiscordSocial
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

internal suspend fun confirmGameWithdrawal(
    partyCode: String, gameId: String, memberId: String,
    withdraw: suspend () -> Result<JSONObject>, refresh: suspend () -> Result<JSONObject>,
): JSONObject? {
    fun stillPlaying(view: JSONObject): Boolean {
        val party = Party.parse(view)
        check(party.code == partyCode) { "Unexpected party in game withdrawal response" }
        return party.games.any { it.id == gameId && memberId in it.players }
    }

    var retried = false
    while (true) {
        val reply = withdraw()
        val failure = reply.exceptionOrNull()
        if (failure == null) {
            val view = reply.getOrThrow()
            check(!stillPlaying(view)) { "The coordinator still has this player in the game" }
            return view
        }
        if (failure is kotlinx.coroutines.CancellationException) throw failure
        val latest = refresh()
        if (latest.exceptionOrNull() is CoordinatorError.NotFound) return null
        val view = latest.getOrThrow()
        if (!stillPlaying(view)) return view
        if (retried) throw failure
        retried = true
    }
}

object PartyController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutex = Mutex()
    private val client = CoordinatorClient()
    private val mutable = MutableStateFlow(PartyState())
    val state = mutable.asStateFlow()
    private var memberToken: String? = null
    private var joinSecret: String? = null
    private var poll: Job? = null
    private var epoch = 0
    private var serviceContext: Context? = null
    private var applicationContext: Context? = null
    private val sessionMutable = MutableStateFlow<Session?>(null)
    val sessionState = sessionMutable.asStateFlow()
    val activeSession: Session? get() = sessionState.value
    var runningSessionCode: String? = null
    private var voiceAllowed = false
    private val voiceModeMutable = MutableStateFlow(VoiceMode.EMUFII)
    val voiceMode = voiceModeMutable.asStateFlow()
    /** In the party's call: the microphone granted and this member talking here rather than elsewhere. */
    private val callWanted: Boolean get() = voiceAllowed && voiceModeMutable.value == VoiceMode.EMUFII
    val active: Boolean get() = state.value.party != null
    private val requestedGameMutable = MutableStateFlow<String?>(null)
    val requestedGame = requestedGameMutable.asStateFlow()
    val room: DiscordRoomRef? get() = state.value.party?.let { DiscordRoomRef("party", it.code, joinSecret) }

    private fun name() = DiscordSocial.user.value?.name ?: Build.MODEL
    private fun identify(context: Context, body: JSONObject): JSONObject = body.apply {
        put("voice", voiceModeMutable.value.wire)
        val key = CoordinatorClient.identityKey ?: return@apply
        put("id", eu.emufii.app.profile.ProfileStore(context).profile.value.id)
        put("key", key)
    }
    private fun apply(json: JSONObject) {
        val party = Party.parse(json)
        mutable.value = state.value.copy(party = party, error = null)
        room?.let { ref ->
            if (DiscordSocial.room.value != ref) DiscordSocial.enterRoom(ref, voice = callWanted)
            DiscordSocial.setPresence(DiscordPresence(activeSession?.rom?.displayName ?: party.name,
                room = ref, players = party.members.size, maxPlayers = 16))
        }
    }
    private fun adopt(context: Context, json: JSONObject) {
        voiceAllowed = context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        memberToken = json.getString("memberToken")
        joinSecret = json.getString("joinSecret")
        mutable.value = PartyState(memberId = json.getString("memberId"))
        apply(json.getJSONObject("party"))
        serviceContext = context.applicationContext
        PartyService.show(context)
        poll?.cancel()
        poll = scope.launch {
            while (active) {
                delay(3000)
                mutex.withLock {
                    val party = state.value.party ?: return@withLock
                    val expected = epoch
                    client.party("/${party.code}", token = memberToken)
                        .onSuccess { if (epoch == expected && CoordinatorClient.deviceActive) apply(it) }.onFailure { error ->
                            if (error is CoordinatorError.NotFound || error is CoordinatorError.Http && error.status == 403) detach()
                            mutable.value = state.value.copy(error = "Connexion au salon interrompue")
                        }
                }
            }
        }
    }
    internal fun install(context: Context) { applicationContext = context.applicationContext }

    fun create(context: Context, voice: VoiceMode = VoiceMode.EMUFII): Job {
        return launch {
            mutex.withLock {
                check(CoordinatorClient.deviceActive) { "Utilisez cet appareil depuis votre profil." }
                voiceModeMutable.value = voice
                check(!active) { "Quittez d’abord le salon actuel" }
                val expected = ++epoch
                val result = client.party("", "POST", identify(context, JSONObject().put("name", "Emufii").put("playerName", name()))).getOrThrow()
                if (expected == epoch && CoordinatorClient.deviceActive) adopt(context.applicationContext, result)
                else client.party("/${result.getJSONObject("party").getString("code")}/membership", "DELETE", token = result.getString("memberToken"))
            }
        }
    }
    fun join(context: Context, code: String, secret: String, voice: VoiceMode = VoiceMode.EMUFII): Job {
        return launch {
            mutex.withLock {
                check(CoordinatorClient.deviceActive) { "Utilisez cet appareil depuis votre profil." }
                if (state.value.party?.code == code) return@withLock
                voiceModeMutable.value = voice
                check(!active) { "Quittez d’abord le salon actuel" }
                require(Regex("[A-Z]{3}-[0-9]{3}").matches(code) && Regex("[a-z2-7]{20}").matches(secret))
                val expected = ++epoch
                val result = client.party("/$code/join", "POST", identify(context, JSONObject().put("secret", secret).put("playerName", name()))).getOrThrow()
                if (epoch == expected && CoordinatorClient.deviceActive) adopt(context.applicationContext, result)
            }
        }
    }
    private fun detach() {
        epoch++
        memberToken = null; joinSecret = null
        mutable.value = PartyState()
        requestedGameMutable.value = null
        DiscordSocial.leaveRoom()
        serviceContext?.let(PartyService::stop)
        serviceContext = null
    }
    fun revoke() {
        poll?.cancel()
        poll = null
        detach()
    }
    fun leave(): Job {
        return launch {
            mutex.withLock {
                val party = state.value.party
                val token = memberToken
                detach()
                if (party != null) client.party("/${party.code}/membership", "DELETE", token = token)
            }
        }
    }
    private suspend fun mutate(path: String, body: JSONObject) = mutex.withLock {
        check(CoordinatorClient.deviceActive) { "Utilisez cet appareil depuis votre profil." }
        val party = state.value.party ?: error("Rejoignez un salon")
        val expected = epoch
        val result = client.party("/${party.code}$path", "POST", body, memberToken).getOrThrow()
        if (epoch == expected && state.value.party?.code == party.code && CoordinatorClient.deviceActive) apply(result)
    }
    fun respond(game: String, accept: Boolean, ready: Boolean = false) = launch {
        require(Regex("[0-9a-f]{24}").matches(game))
        mutate("/games/$game/membership", JSONObject().put("accept", accept).put("ready", ready))
    }
    internal suspend fun withdrawSession(code: String) = mutex.withLock {
        val current = state.value
        val party = current.party ?: return@withLock
        val member = current.memberId ?: return@withLock
        val game = party.games.firstOrNull { it.sessionCode == code && member in it.players } ?: return@withLock
        check(CoordinatorClient.deviceActive)
        val expected = epoch
        val token = requireNotNull(memberToken)
        val path = "/${party.code}"
        val view = confirmGameWithdrawal(party.code, game.id, member,
            withdraw = { client.party("$path/games/${game.id}/membership", "POST", JSONObject().put("accept", false), token) },
            refresh = { client.party(path, token = token) })
        if (epoch == expected && state.value.party?.code == party.code && CoordinatorClient.deviceActive) {
            if (view == null) detach() else apply(view)
        }
    }
    fun control(game: String, action: String) = launch {
        require(Regex("[0-9a-f]{24}").matches(game) && action in listOf("start", "stop", "close", "invite"))
        mutate("/games/$game/control", JSONObject().put("action", action).put("players", JSONArray(state.value.party?.members?.map { it.id }.orEmpty())))
    }
    fun offer() = launch {
        val session = activeSession ?: error("Préparez une partie")
        val rom = session.rom ?: error("Choisissez un jeu")
        check(session.role == Session.Role.HOST && session.token != null)
        state.value.party ?: error("Rejoignez un salon")
        mutate("/games", JSONObject().put("title", rom.displayName).put("titleId", rom.titleIdHex ?: rom.productCode)
            .put("console", rom.console.wireName).put("sessionCode", session.code).put("sessionToken", session.token)
            .put("invited", JSONArray(state.value.party?.members?.filter { it.id != state.value.memberId }?.map { it.id }.orEmpty())))
    }

    suspend fun offerHostedSession(partyCode: String, code: String, title: String, titleId: String?, console: String, hostToken: String): Result<Unit> = try {
        mutex.withLock {
            val party = state.value.party
            check(CoordinatorClient.deviceActive && party?.code == partyCode) { "Le salon de jeu a changé." }
            val expected = epoch
            val body = JSONObject().put("title", title).put("titleId", titleId).put("console", console)
                .put("sessionCode", code).put("sessionToken", hostToken)
                .put("invited", JSONArray(party!!.members.filter { it.id != state.value.memberId }.map { it.id }))
            val result = client.party("/$partyCode/games", "POST", body, memberToken).getOrThrow()
            check(epoch == expected && state.value.party?.code == partyCode && CoordinatorClient.deviceActive) { "Le salon de jeu a changé." }
            apply(result)
        }
        Result.success(Unit)
    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
      catch (failure: Exception) { report(failure.message ?: "Action impossible"); Result.failure(failure) }

    fun openGame(code: String) {
        if (state.value.party?.games?.any { it.sessionCode == code && state.value.memberId in it.players } == true) requestedGameMutable.value = code
    }

    fun consumeGame(code: String) { if (requestedGameMutable.value == code) requestedGameMutable.value = null }

    suspend fun gameActivity(code: String): Result<Unit> = try {
        mutex.withLock {
            val party = state.value.party
            val game = party?.games?.firstOrNull { it.sessionCode == code && state.value.memberId in it.players }
            if (party != null && game != null && CoordinatorClient.deviceActive)
                client.party("/${party.code}/games/${game.id}/activity", "POST", JSONObject().put("running", true), memberToken).getOrThrow()
        }
        Result.success(Unit)
    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
      catch (failure: Exception) { Result.failure(failure) }
    fun inviteByCode(from: String, friendCode: String) = launch {
        mutex.withLock {
            val party = state.value.party ?: error("Rejoignez un salon")
            client.inviteToParty(party.code, memberToken, from, friendCode).getOrThrow()
        }
    }

    fun session(session: Session?) {
        sessionMutable.value = session
    }
    /** After the microphone permission changes: the call starts, or stops, without leaving the party. */
    fun refreshVoice(context: Context) {
        val allowed = context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (allowed != voiceAllowed) { voiceAllowed = allowed; room?.let { DiscordSocial.enterRoom(it, voice = callWanted) } }
    }
    /** Two calls at once echo: [VoiceMode.DISCORD] and [VoiceMode.NONE] keep the party's lobby for invites and drop its call. */
    fun setVoice(mode: VoiceMode) = launch {
        if (mode == voiceModeMutable.value) return@launch
        voiceModeMutable.value = mode
        room?.let { DiscordSocial.enterRoom(it, voice = callWanted) }
        mutex.withLock {
            val party = state.value.party ?: return@withLock
            val expected = epoch
            client.party("/${party.code}/voice", "POST", JSONObject().put("voice", mode.wire), memberToken)
                .onSuccess { if (epoch == expected && CoordinatorClient.deviceActive) apply(it) }
        }
    }
    fun report(message: String) { mutable.value = state.value.copy(error = message) }
    private fun launch(block: suspend () -> Unit): Job = scope.launch {
        try { block() }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (error: Exception) { report(error.message ?: "Action impossible") }
    }
}
