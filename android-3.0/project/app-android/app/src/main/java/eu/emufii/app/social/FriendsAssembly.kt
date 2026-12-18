package eu.emufii.app.social

import eu.emufii.app.library.Console
import eu.emufii.app.network.FriendRequest
import eu.emufii.app.network.LastGame
import eu.emufii.app.network.PartyInvite
import eu.emufii.app.network.SessionInvite
import eu.emufii.app.party.PartyGame
import eu.emufii.app.party.PartyState
import eu.emufii.app.party.VoiceMode
import eu.emufii.app.profile.Friend
import eu.emufii.app.profile.FriendStatus
import eu.emufii.discord.DiscordFriend
import eu.emufii.discord.DiscordInvite
import eu.emufii.discord.DiscordInviteKind
import eu.emufii.discord.DiscordStatus
import eu.emufii.discord.DiscordUser
import java.io.File
import java.security.MessageDigest

data class EmufiiSide(
    val friends: List<Friend> = emptyList(),
    val statuses: Map<String, FriendStatus> = emptyMap(),
    val lastGames: Map<String, LastGame> = emptyMap(),
    val avatars: Map<String, File> = emptyMap(),
    val discordIds: Map<String, Long> = emptyMap(),
    val ownAvatar: File? = null,
    /**
     * Discord ids by friend code, only from `/friends/discord`: both players list each other among their Discord
     * friends, so this player already knows who they are. [discordIds] never merges anything.
     */
    val discordLinks: Map<String, Long> = emptyMap(),
)

data class Inbox(
    val myCode: String = "",
    val requests: List<FriendRequest> = emptyList(),
    val sessionInvites: List<SessionInvite> = emptyList(),
    val partyInvites: List<PartyInvite> = emptyList(),
)

data class DiscordSide(
    val status: DiscordStatus = DiscordStatus.UNAVAILABLE,
    val user: DiscordUser? = null,
    val friends: List<DiscordFriend> = emptyList(),
    val invites: List<DiscordInvite> = emptyList(),
    /** Pictures fetched from Discord, by user id: drawn only where no Emufii picture exists. */
    val avatars: Map<Long, File> = emptyMap(),
    val account: DiscordAccountState = DiscordAccountState(),
)

data class VoiceSide(
    val inCall: Boolean = false,
    val micMuted: Boolean = false,
    val soundMuted: Boolean = false,
    val speakers: Set<Long> = emptySet(),
    /** The mixer's voice channel, 0 to 100: the level is the app's, not Discord's. */
    val volume: Int = 100,
)

/** What the library holds, reduced to what decides whether a proposed game can be launched here. */
data class LibraryGame(val console: Console, val sessionId: String?, val title: String)

data class PartySide(
    val state: PartyState = PartyState(),
    /** Null while unknown: nobody is told they lack a game before the library has been read. */
    val library: List<LibraryGame>? = null,
    /** Keys invited from here, for [invitedParty] only. */
    val invited: Set<String> = emptySet(),
    val invitedParty: String? = null,
    /** This device's choice: the coordinator's copy of it may lag a poll behind. */
    val myVoice: VoiceMode = VoiceMode.EMUFII,
)

object PartyTags {
    /** The coordinator's `friendTag`: members see this, never each other's friend code. */
    fun tag(partyCode: String, friendCode: String): String =
        MessageDigest.getInstance("SHA-256").digest("$partyCode:$friendCode".toByteArray())
            .joinToString("") { "%02x".format(it) }.take(32)
}

object FriendsAssembly {
    private const val PARTY_ROOM = "party"

    /** The join flow's own rule (title id first, then the name), so "you have it" means Join finds a ROM. */
    fun owns(game: PartyGame, library: List<LibraryGame>): Boolean {
        val console = consoleOf(game.console)
        val candidates = library.filter { console == null || it.console == console }
        val titleId = game.titleId.takeIf { it.isNotBlank() }
        return candidates.any { titleId != null && it.sessionId.equals(titleId, ignoreCase = true) } ||
            candidates.any { it.title.equals(game.title, ignoreCase = true) }
    }

    private fun consoleOf(wire: String): Console? {
        val name = wire.lowercase()
        if (name == "nds") return Console.DS
        return Console.entries.firstOrNull { it.wireName == name }
    }

    fun assemble(emufii: EmufiiSide, inbox: Inbox, discordSide: DiscordSide, voiceSide: VoiceSide, partySide: PartySide): FriendsUi {
        val discordOn = discordSide.status != DiscordStatus.UNAVAILABLE
        val discord = if (discordOn) discordSide else DiscordSide(status = DiscordStatus.UNAVAILABLE)
        val prompt = discord.account.prompt(discord.status)
        val discordReady = discord.status == DiscordStatus.READY && prompt == null
        // A Discord friend the coordinator matched to an Emufii account is that Emufii friend's row, not a second one.
        val linkedCode = emufii.discordLinks.entries.associate { it.value to it.key }
        val friendCodes = emufii.friends.map { it.code }.toSet()
        val merged = linkedCode.filterValues { it in friendCodes }
        val state = partySide.state
        val party = state.party
        val invited = if (party != null && partySide.invitedParty == party.code) partySide.invited else emptySet()

        val discordById = discord.friends.associateBy { it.id }

        val others = party?.members.orEmpty().filter { it.id != state.memberId }
        val tags = party?.let { p -> emufii.friends.associateBy { PartyTags.tag(p.code, it.code) } }.orEmpty()
        val memberKey = others.associate { member ->
            val code = member.tag?.let { tags[it]?.code } ?: member.discordId?.let { merged[it] }
            member.id to when {
                code != null -> "f:$code"
                member.discordId != null && member.discordId in discordById -> "d:${member.discordId}"
                else -> "m:${member.id}"
            }
        }
        val partyKeys = memberKey.values.toSet()

        fun actionsFor(key: String, code: String?, discordFriend: DiscordFriend?, session: String?, online: Boolean): Set<PersonAction> = buildSet {
            if (session != null) add(PersonAction.JOIN)
            else if (discordFriend?.joinable == true && discordReady) add(PersonAction.REQUEST_TO_JOIN)
            if (key !in partyKeys && (code != null || (discordFriend?.online == true && discordReady))) add(PersonAction.INVITE_TO_PARTY)
            if (code != null && online && session == null) add(PersonAction.HOST_AND_INVITE)
            if (code != null) add(PersonAction.REMOVE_FRIEND)
        }

        val people = mutableListOf<Person>()
        for (friend in emufii.friends) {
            val status = emufii.statuses[friend.code] ?: FriendStatus.Offline
            val key = "f:${friend.code}"
            val session = status.sessionCode
            val online = status.online
            val last = emufii.lastGames[friend.code]
            val discordId = emufii.discordLinks[friend.code]
            people += Person(
                key = key,
                kind = PersonKind.FRIEND,
                name = friend.name?.takeIf { it.isNotBlank() } ?: friend.displayCode,
                sources = if (discordId != null) setOf(Source.EMUFII, Source.DISCORD) else setOf(Source.EMUFII),
                friendCode = friend.code,
                discordId = discordId,
                presence = when {
                    session != null -> Presence.PLAYING
                    status.online && status.away -> Presence.IDLE
                    online -> Presence.ONLINE
                    else -> Presence.AWAY
                },
                activity = null,
                game = status.romTitle?.let { GameRef(it, status.romTitleId) },
                lastGame = last?.let { GameRef(it.title, it.titleId) },
                lastPlayedAt = last?.at?.takeIf { it > 0 },
                sessionCode = session,
                players = status.players,
                joinable = session != null && status.ready,
                avatar = emufii.avatars[friend.code] ?: discordId?.let { discord.avatars[it] },
                inParty = key in partyKeys,
                invited = key in invited,
                partyName = null,
                actions = actionsFor(key, friend.code, null, session, online),
            )
        }
        for (friend in discord.friends) {
            if (friend.id in merged) continue
            val key = "d:${friend.id}"
            people += Person(
                key = key,
                kind = PersonKind.FRIEND,
                name = friend.name,
                sources = setOf(Source.DISCORD),
                friendCode = null,
                discordId = friend.id,
                presence = when {
                    discordPlaying(friend) -> Presence.PLAYING
                    friend.online -> Presence.ONLINE
                    else -> Presence.AWAY
                },
                activity = activityOf(friend),
                game = null,
                lastGame = null,
                lastPlayedAt = null,
                sessionCode = null,
                players = friend.partySize,
                joinable = friend.joinable,
                avatar = discord.avatars[friend.id],
                inParty = key in partyKeys,
                invited = key in invited,
                partyName = null,
                actions = actionsFor(key, null, friend, null, friend.online),
            )
        }
        for (member in others) {
            val key = memberKey.getValue(member.id)
            if (!key.startsWith("m:")) continue
            people += Person(
                key = key, kind = PersonKind.PARTY_MEMBER, name = member.name, sources = emptySet(),
                friendCode = null, discordId = member.discordId?.takeIf { it in discordById }, presence = Presence.ONLINE, activity = null,
                game = null, lastGame = null, lastPlayedAt = null, sessionCode = null, players = 0, joinable = false,
                avatar = member.discordId?.takeIf { it in discordById }?.let { discord.avatars[it] }, inParty = true, invited = false, partyName = null, actions = emptySet(),
            )
        }

        val byKey = people.associateBy { it.key }
        val inPartyOrder = others.mapNotNull { member ->
            byKey[memberKey.getValue(member.id)]?.copy(partyFrame = member.frame)
        }
        val rest = people.filter { !it.inParty && !it.key.startsWith("d:") }
        val discordOnly = people.filter { !it.inParty && it.key.startsWith("d:") }
        val groups = listOf(
            PersonGroup(Group.FOR_YOU, forYou(inbox.copy(partyInvites = inbox.partyInvites.filter { it.code != party?.code }), discord, emufii)),
            PersonGroup(Group.IN_YOUR_PARTY, inPartyOrder),
            PersonGroup(Group.PLAYING, rest.filter { it.presence == Presence.PLAYING }.sortedWith(ORDER)),
            PersonGroup(Group.ONLINE, rest.filter { it.presence == Presence.ONLINE || it.presence == Presence.IDLE }
                .sortedWith(compareBy<Person> { it.presence == Presence.IDLE }.then(ORDER))),
            PersonGroup(Group.AWAY, rest.filter { it.presence == Presence.AWAY }.sortedWith(AWAY_ORDER)),
            PersonGroup(Group.DISCORD, discordOnly.sortedWith(compareBy<Person> { it.presence }.then(ORDER))),
        ).filter { it.people.isNotEmpty() }

        val header = party?.let { p ->
            PartyHeader(
                code = p.code,
                name = p.name,
                isHost = p.owner == state.memberId,
                members = p.members.map { member ->
                    val key = memberKey[member.id]
                    val me = member.id == state.memberId
                    val talks = if (me) partySide.myVoice else member.voice ?: VoiceMode.NONE
                    // The coordinator shows a Discord id only for a member in the call; yours comes from the SDK.
                    val discordId = if (me) discord.user?.id ?: member.discordId else member.discordId?.takeIf { talks == VoiceMode.EMUFII }
                    val inCall = discordReady && voiceSide.inCall && talks == VoiceMode.EMUFII
                    PartyMemberUi(
                        id = member.id,
                        name = member.name,
                        personKey = key?.takeUnless { it.startsWith("m:") },
                        avatar = if (me) emufii.ownAvatar ?: discordId?.let { discord.avatars[it] }
                            else key?.let { byKey[it]?.avatar } ?: discordId?.let { discord.avatars[it] },
                        frame = member.frame,
                        isOwner = member.id == p.owner,
                        isMe = me,
                        speaking = inCall && discordId != null && discordId in voiceSide.speakers,
                        voice = if (discordOn) talks else VoiceMode.NONE,
                        micMuted = inCall && me && voiceSide.micMuted,
                    )
                },
                games = p.games.map { game ->
                    val me = state.memberId
                    val youHost = game.host == me
                    PartyGameUi(
                        id = game.id, title = game.title, titleId = game.titleId.takeIf { it.isNotBlank() },
                        console = game.console, sessionCode = game.sessionCode, running = game.running,
                        hostMemberId = game.host, players = game.players, invited = game.invited, ready = game.ready,
                        youHost = youHost, youPlay = me in game.players, youAreInvited = me in game.invited,
                        youAreReady = game.ready[me] == true,
                        youLackGame = !youHost && !game.downloadPlay && partySide.library?.let { !owns(game, it) } == true,
                        dsHle = game.dsHle,
                    )
                },
                voice = if (discordOn) VoiceUi(discordReady && voiceSide.inCall, voiceSide.micMuted, voiceSide.soundMuted,
                    voiceSide.volume, partySide.myVoice, discordReady) else null,
            )
        }

        return FriendsUi(
            myFriendCode = inbox.myCode,
            discord = DiscordUi(discord.status, linked = discord.account.linked, userName = discord.user?.name,
                avatar = discord.user?.id?.let { discord.avatars[it] }, prompt = prompt),
            party = header,
            partyError = state.error,
            groups = groups,
        )
    }

    private fun forYou(inbox: Inbox, discord: DiscordSide, emufii: EmufiiSide): List<Person> {
        val names = emufii.friends.associate { it.code to it.name }
        fun row(key: String, kind: PersonKind, name: String, code: String?, discordId: Long?, game: GameRef? = null,
                session: String? = null, partyName: String? = null) = Person(
            key = key, kind = kind, name = name, sources = if (discordId != null) setOf(Source.DISCORD) else setOf(Source.EMUFII),
            friendCode = code, discordId = discordId, presence = Presence.ONLINE, activity = null, game = game,
            lastGame = null, lastPlayedAt = null, sessionCode = session, players = 0, joinable = session != null,
            avatar = code?.let { emufii.avatars[it] } ?: discordId?.let { discord.avatars[it] }, inParty = false, invited = false, partyName = partyName,
            actions = setOf(PersonAction.ACCEPT, PersonAction.DECLINE),
        )
        fun nameOf(code: String, given: String?) =
            given?.takeIf { it.isNotBlank() } ?: names[code] ?: eu.emufii.app.profile.FriendCode.format(code)
        val requests = inbox.requests.map { row("req:${it.code}", PersonKind.FRIEND_REQUEST, nameOf(it.code, it.name), it.code, null) }
            .sortedWith(ORDER)
        val partyInvites = inbox.partyInvites.map {
            row("pinv:${it.code}", PersonKind.PARTY_INVITE, nameOf(it.from, it.name), it.from, null, partyName = it.party)
        }.sortedWith(ORDER)
        val sessionInvites = inbox.sessionInvites.map {
            row("sinv:${it.from}:${it.code}", PersonKind.SESSION_INVITE, nameOf(it.from, it.name), it.from, null,
                game = it.romTitle?.let { title -> GameRef(title, it.romTitleId) }, session = it.code)
        }.sortedWith(ORDER)
        val discordInvites = discord.invites.map {
            val kind = if (it.kind == DiscordInviteKind.JOIN_REQUEST) PersonKind.DISCORD_JOIN_REQUEST else PersonKind.DISCORD_INVITE
            row("dinv:${it.kind.name.lowercase()}:${it.senderId}", kind, it.senderName, null, it.senderId)
        }.sortedWith(compareBy<Person> { it.kind.ordinal }.then(ORDER))
        return requests + partyInvites + sessionInvites + discordInvites
    }

    private fun discordPlaying(friend: DiscordFriend): Boolean =
        friend.online && friend.inEmufii && friend.room != null && friend.room?.game != PARTY_ROOM

    private fun activityOf(friend: DiscordFriend): String? =
        listOfNotNull(friend.details, friend.state).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null }

    private val ORDER: Comparator<Person> = compareByDescending<Person> { it.joinable }
        .thenBy { it.name.lowercase() }
        .thenBy { it.key }

    private val AWAY_ORDER: Comparator<Person> = compareByDescending<Person> { it.lastPlayedAt ?: 0L }
        .thenBy { it.name.lowercase() }
        .thenBy { it.key }
}
