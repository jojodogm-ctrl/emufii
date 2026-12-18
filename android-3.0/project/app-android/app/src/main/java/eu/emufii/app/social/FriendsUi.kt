package eu.emufii.app.social

import eu.emufii.app.party.VoiceMode
import eu.emufii.app.profile.DeviceLease
import eu.emufii.app.profile.DiscordAccount.SocialGrant
import eu.emufii.discord.DiscordStatus
import java.io.File

data class FriendsUi(
    val myFriendCode: String,
    val discord: DiscordUi,
    /** Null outside a party: the header offers to create one. */
    val party: PartyHeader?,
    val partyError: String?,
    /** Never an empty group. */
    val groups: List<PersonGroup>,
) {
    val people: List<Person> get() = groups.flatMap { it.people }

    fun person(key: String): Person? = groups.firstNotNullOfOrNull { group -> group.people.firstOrNull { it.key == key } }

    companion object {
        val EMPTY = FriendsUi("", DiscordUi(DiscordStatus.UNAVAILABLE, linked = false, userName = null), null, null, emptyList())
    }
}

enum class DiscordPrompt(val actionable: Boolean) {
    LINK(true), AUTHORIZE(true), ACTIVATE_DEVICE(true), RETRY(true),
    CONNECTING(false), SERVER_UNSUPPORTED(false), SERVER_MISCONFIGURED(false), OFFLINE(false),
}

data class DiscordAccountState(
    val linked: Boolean = false,
    val grant: SocialGrant = SocialGrant.UNKNOWN,
    val device: DeviceLease = DeviceLease(active = false),
    val online: Boolean = true,
) {
    fun prompt(status: DiscordStatus): DiscordPrompt? = when {
        status == DiscordStatus.UNAVAILABLE -> null
        !online -> DiscordPrompt.OFFLINE
        !linked -> DiscordPrompt.LINK
        device.legacy -> DiscordPrompt.SERVER_UNSUPPORTED
        !device.active && (device.deviceName != null || !device.reachable) -> DiscordPrompt.ACTIVATE_DEVICE
        !device.active -> DiscordPrompt.CONNECTING
        grant == SocialGrant.MISCONFIGURED -> DiscordPrompt.SERVER_MISCONFIGURED
        grant == SocialGrant.UNSUPPORTED -> DiscordPrompt.SERVER_UNSUPPORTED
        device.discordAccountAllowed(linked) == null -> DiscordPrompt.ACTIVATE_DEVICE
        grant == SocialGrant.CONSENT_REQUIRED -> DiscordPrompt.AUTHORIZE
        status == DiscordStatus.READY -> null
        status == DiscordStatus.CONNECTING || grant == SocialGrant.RETRYING -> DiscordPrompt.CONNECTING
        else -> DiscordPrompt.RETRY
    }
}

data class DiscordUi(val status: DiscordStatus, val linked: Boolean, val userName: String?, val avatar: File? = null,
                     val prompt: DiscordPrompt? = null) {
    /** False on a build without the Social SDK: no Discord row, no voice. */
    val available: Boolean get() = status != DiscordStatus.UNAVAILABLE
}

/** [DISCORD] holds the Discord-only friends, after every Emufii friend: a Discord list runs to hundreds. */
enum class Group { FOR_YOU, IN_YOUR_PARTY, PLAYING, ONLINE, AWAY, DISCORD }

data class PersonGroup(val group: Group, val people: List<Person>)

enum class Source { EMUFII, DISCORD }

/** [IDLE] is the status a friend chose, listed with the online ones; [AWAY] is offline, invisible included. */
enum class Presence { PLAYING, ONLINE, IDLE, AWAY }

enum class PersonKind {
    FRIEND,
    /** Someone met in the party who is neither an Emufii nor a Discord friend. */
    PARTY_MEMBER,
    FRIEND_REQUEST,
    SESSION_INVITE,
    PARTY_INVITE,
    DISCORD_INVITE,
    DISCORD_JOIN_REQUEST,
}

enum class PersonAction { JOIN, REQUEST_TO_JOIN, INVITE_TO_PARTY, HOST_AND_INVITE, REMOVE_FRIEND, ACCEPT, DECLINE }

/** What a cover is looked up by; [titleId] is the session id (title id or product code). */
data class GameRef(val title: String, val titleId: String?)

/**
 * One row. [key] stays the same while the person's state changes, so a cursor can follow them:
 * `f:<friend code>` for an Emufii friend (merged with Discord or not), `d:<discord id>` for a
 * Discord-only friend, `m:<member id>` for a party stranger, and one key per pending invite or request.
 */
data class Person(
    val key: String,
    val kind: PersonKind,
    val name: String,
    val sources: Set<Source>,
    val friendCode: String?,
    val discordId: Long?,
    val presence: Presence,
    /** Discord's own words (details · state) when no Emufii game says more. */
    val activity: String?,
    /** The game being played now, or the one in the invite. */
    val game: GameRef?,
    val lastGame: GameRef?,
    val lastPlayedAt: Long?,
    val sessionCode: String?,
    val players: Int,
    val joinable: Boolean,
    val avatar: File?,
    val inParty: Boolean,
    /** Invited to the current party from here; cleared when the party changes. */
    val invited: Boolean,
    /** Party invites: the party's name. */
    val partyName: String?,
    val actions: Set<PersonAction>,
    val partyFrame: String? = null,
)

data class PartyHeader(
    val code: String,
    val name: String,
    val isHost: Boolean,
    val members: List<PartyMemberUi>,
    val games: List<PartyGameUi>,
    /** Null without the Social SDK: the header reads "Party · no voice". */
    val voice: VoiceUi?,
)

data class PartyMemberUi(
    val id: String,
    val name: String,
    /** The row of the same person in the list, when they are a friend. */
    val personKey: String?,
    val avatar: File?,
    val frame: String? = null,
    val isOwner: Boolean,
    val isMe: Boolean,
    /** Only ever true in the party's own call: a member talking on another Discord channel is heard nowhere here. */
    val speaking: Boolean,
    /** Where this member talks; their face fades outside the party's call. */
    val voice: VoiceMode = VoiceMode.EMUFII,
    /** Set on your own face only, when your microphone is cut in the party's call. */
    val micMuted: Boolean = false,
)

data class PartyGameUi(
    val id: String,
    val title: String,
    val titleId: String?,
    val console: String,
    val sessionCode: String,
    val running: Boolean,
    val hostMemberId: String,
    val players: List<String>,
    val invited: List<String>,
    val ready: Map<String, Boolean>,
    val youHost: Boolean,
    val youPlay: Boolean,
    val youAreInvited: Boolean,
    val youAreReady: Boolean,
    /** Nothing in the library launches it: no game file ever comes from another player, so not ready either. */
    val youLackGame: Boolean,
    val dsHle: Boolean = false,
)

/** [inCall] is false until Discord's call is up; mic and sound are switches the player holds either way. */
data class VoiceUi(val inCall: Boolean, val micMuted: Boolean, val soundMuted: Boolean, val volume: Int = 100,
                   val mode: VoiceMode = VoiceMode.EMUFII, val discordReady: Boolean) {
    /** Mic, sound and level only mean something in the party's own call. */
    val inPartyCall: Boolean get() = mode == VoiceMode.EMUFII && discordReady
}
