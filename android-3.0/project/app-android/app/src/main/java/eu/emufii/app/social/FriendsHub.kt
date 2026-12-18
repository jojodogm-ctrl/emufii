package eu.emufii.app.social

import android.content.Context
import eu.emufii.app.audio.Mixer
import eu.emufii.app.audio.MixerChannel
import eu.emufii.app.library.NewGames
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.FriendRequest
import eu.emufii.app.notify.FriendWatcher
import eu.emufii.app.party.PartyController
import eu.emufii.app.party.VoiceMode
import eu.emufii.app.profile.AvatarSync
import eu.emufii.app.profile.FriendStore
import eu.emufii.app.profile.DiscordAccount
import eu.emufii.app.profile.DeviceSession
import eu.emufii.app.settings.EmufiiOnline
import eu.emufii.discord.DiscordSocial
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

/**
 * The friends popup's one source: Emufii friends, Discord when the SDK is there, and the party.
 * Collects only while observed, and polls nothing itself: [FriendWatcher] and [PartyController] already do.
 */
class FriendsHub(
    context: Context,
    private val watcher: FriendWatcher,
    private val client: CoordinatorClient,
    private val myCode: StateFlow<String>,
    private val host: Host,
    private val scope: CoroutineScope,
    private val myAvatar: Flow<File?> = flowOf(null),
) {
    /** What only the app shell can do: navigation, toasts and focus around these actions. */
    interface Host {
        fun join(code: String, romTitleId: String?, romTitle: String?)
        fun joinedParty()
        fun hostFor(rom: Rom, friendCode: String)
        fun acceptRequest(request: FriendRequest)
        fun declineRequest(request: FriendRequest)
        fun linkDiscordAccount()
    }

    private val appContext = context.applicationContext
    private val friendStore = FriendStore.get(appContext)
    private val repo = RomsRepository.get(appContext)
    private val invited = MutableStateFlow<Pair<String?, Set<String>>>(null to emptySet())

    private val emufii = combine(
        friendStore.friends, watcher.statuses, watcher.lastGames, AvatarSync.get(appContext).friendFiles,
        DiscordFriendLinks.get(appContext).links,
    ) { friends, statuses, lastGames, avatars, links ->
        EmufiiSide(friends, statuses, lastGames, avatars, discordLinks = links.entries.associate { it.value to it.key })
    }
        .combine(myAvatar) { side, mine -> side.copy(ownAvatar = mine) }

    private val discordAvatars = DiscordAvatars.get(appContext)

    private val inbox = combine(myCode, watcher.requests, watcher.invites, watcher.partyInvites) { code, requests, sessions, parties ->
        Inbox(code, requests, sessions, parties)
    }

    private val account = DiscordAccount.get(appContext)
    private val accountState = combine(account.choice, account.socialGrant, DeviceSession.state, EmufiiOnline.enabled) { choice, grant, device, online ->
        DiscordAccountState(choice == DiscordAccount.Choice.DISCORD, grant, device, online)
    }

    private val discord = combine(DiscordSocial.status, DiscordSocial.user, DiscordSocial.friends, DiscordSocial.invites, discordAvatars.files) { status, user, friends, invites, avatars ->
        DiscordSide(status, user, friends, invites, avatars)
    }.combine(accountState) { side, account -> side.copy(account = account) }

    private val mixer = Mixer.get(appContext)

    private val voice = combine(
        DiscordSocial.voice.available, DiscordSocial.voice.micMuted, DiscordSocial.voice.muted, DiscordSocial.voice.talking,
        mixer.state.map { it.level(MixerChannel.VOICE).percent }.distinctUntilChanged(),
    ) { inCall, mic, muted, speakers, volume -> VoiceSide(inCall, mic, muted, speakers, volume) }

    // Read again only when the proposed games or the library change, not on every 3 s party poll.
    private val library = combine(
        PartyController.state.map { s -> s.party?.games.orEmpty().map { it.titleId to it.title } }.distinctUntilChanged(),
        NewGames.arrived,
    ) { games, _ -> games }.map { games ->
        if (games.isEmpty()) null
        else repo.cachedOrScan().map { LibraryGame(it.console, it.sessionId, it.displayName) }
    }.flowOn(Dispatchers.IO)

    private val party = combine(PartyController.state, library, invited, PartyController.voiceMode) { state, library, (invitedParty, keys), mode ->
        PartySide(state, library, keys, invitedParty, mode)
    }

    val state: StateFlow<FriendsUi> = combine(emufii, inbox, discord, voice, party, FriendsAssembly::assemble)
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), FriendsUi.EMPTY)

    private val current: FriendsUi get() = state.value

    fun join(person: Person) {
        val code = person.sessionCode ?: return
        host.join(code, person.game?.titleId, person.game?.title)
    }

    /** Discord's join request: the host's answer arrives as an invite in "For you". */
    fun requestToJoin(person: Person): Deferred<Boolean>? {
        val friend = person.discordId?.let { id -> DiscordSocial.friends.value.firstOrNull { it.id == id } } ?: return null
        return DiscordSocial.requestJoin(friend)
    }

    /** Creates the party first when there is none. Emufii friends are invited by code, Discord-only ones through Discord. */
    fun inviteToParty(person: Person) {
        if (PersonAction.INVITE_TO_PARTY !in person.actions) return
        scope.launch {
            val error = PartyController.state.value.error
            if (PartyController.state.value.party == null) PartyController.create(appContext).join()
            val party = PartyController.state.value.party ?: return@launch
            val code = person.friendCode
            if (code != null) PartyController.inviteByCode(myCode.value, code).join()
            else {
                val friend = person.discordId?.let { id -> DiscordSocial.friends.value.firstOrNull { it.id == id } } ?: return@launch
                if (!DiscordSocial.invite(friend, party.name).await()) return@launch
            }
            if (PartyController.state.value.error.let { it != null && it !== error }) return@launch
            invited.value = invited.value.let { (code0, keys) ->
                party.code to (if (code0 == party.code) keys else emptySet()) + person.key
            }
        }
    }

    fun hostAndInvite(person: Person, rom: Rom) {
        val code = person.friendCode ?: return
        host.hostFor(rom, code)
    }

    fun removeFriend(person: Person) {
        if (person.kind != PersonKind.FRIEND) return
        person.friendCode?.let(friendStore::remove)
    }

    fun accept(person: Person) = answer(person, true)

    fun decline(person: Person) = answer(person, false)

    private fun answer(person: Person, accept: Boolean) {
        when (person.kind) {
            PersonKind.FRIEND_REQUEST -> {
                val request = watcher.requests.value.firstOrNull { it.code == person.friendCode } ?: return
                if (accept) host.acceptRequest(request) else host.declineRequest(request)
            }
            PersonKind.SESSION_INVITE -> {
                val invite = watcher.invites.value.firstOrNull { it.from == person.friendCode && it.code == person.sessionCode } ?: return
                watcher.forgetInvite(invite)
                scope.launch { client.dismissInvite(myCode.value, invite.from, invite.code) }
                if (accept) host.join(invite.code, invite.romTitleId, invite.romTitle)
            }
            PersonKind.PARTY_INVITE -> {
                val invite = watcher.partyInvites.value.firstOrNull { "pinv:${it.code}" == person.key } ?: return
                scope.launch {
                    if (accept) {
                        PartyController.join(appContext, invite.code, invite.secret).join()
                        if (PartyController.state.value.party?.code == invite.code) {
                            watcher.forgetPartyInvite(invite.code)
                            host.joinedParty()
                        }
                    } else client.dismissPartyInvite(myCode.value, invite.code)
                        .onSuccess { watcher.forgetPartyInvite(invite.code) }.onFailure { PartyController.report(it.message ?: "Action impossible") }
                }
            }
            PersonKind.DISCORD_INVITE, PersonKind.DISCORD_JOIN_REQUEST -> {
                val invite = DiscordSocial.invites.value.firstOrNull { "dinv:${it.kind.name.lowercase()}:${it.senderId}" == person.key } ?: return
                if (accept) DiscordSocial.accept(invite) else DiscordSocial.dismiss(invite)
            }
            PersonKind.FRIEND, PersonKind.PARTY_MEMBER -> Unit
        }
    }

    fun createParty() = PartyController.create(appContext)

    fun leaveParty() = PartyController.leave()

    /** Ready only with the game in the library: the coordinator never sends a game file. */
    fun respond(game: PartyGameUi, accept: Boolean, ready: Boolean) {
        PartyController.respond(game.id, accept, ready && !game.youLackGame)
    }

    /** The microphone permission is the caller's to ask first, on the first press only. */
    fun setMicMuted(muted: Boolean) {
        if (inPartyCall) DiscordSocial.voice.setMicMuted(muted)
    }

    fun setSoundMuted(muted: Boolean) {
        if (inPartyCall) DiscordSocial.voice.setMuted(muted)
    }

    fun stepVoiceVolume(steps: Int) {
        if (inPartyCall) mixer.step(MixerChannel.VOICE, steps)
    }

    /** Two calls at once echo: Discord elsewhere or no voice drops the party's call, its lobby stays for invites. */
    fun setVoice(mode: VoiceMode) = PartyController.setVoice(mode)

    private val inPartyCall: Boolean
        get() = current.party?.voice?.inPartyCall == true

    fun linkDiscord() {
        when (current.discord.prompt) {
            DiscordPrompt.LINK, DiscordPrompt.AUTHORIZE -> host.linkDiscordAccount()
            DiscordPrompt.ACTIVATE_DEVICE -> DeviceSession.activate()
            DiscordPrompt.RETRY -> DiscordSocial.reconnect()
            else -> Unit
        }
    }
}
