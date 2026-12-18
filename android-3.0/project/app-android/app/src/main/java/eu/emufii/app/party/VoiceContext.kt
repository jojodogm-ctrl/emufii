package eu.emufii.app.party

import eu.emufii.app.social.PartyTags
import java.io.File

enum class VoiceControl { MUTE, DEAFEN, VOLUME, LEAVE }

data class VoiceParticipant(val id: String, val name: String, val talking: Boolean = false,
                            val micMuted: Boolean = false, val avatar: File? = null, val voice: VoiceMode = VoiceMode.EMUFII)

/** The party's Discord call. [volume] is the mixer's voice level. */
data class VoiceContext(val accountId: String, val title: String, val participants: List<VoiceParticipant>,
                        val muted: Boolean = false, val deafened: Boolean = false, val volume: Int = 100,
                        val controls: Set<VoiceControl> = VoiceControl.entries.toSet()) {
    fun bubbles(): List<Bubble> = participants.map {
        val me = it.id == accountId
        val mic = it.micMuted || me && muted
        Bubble(it.id, it.name, me, it.talking && !mic, mic, it.voice, it.avatar)
    }
}

/**
 * The call of [party] as this member hears it: everyone seated, whoever talks lit by their Discord id, those talking
 * elsewhere faded. Null while this member is not in the call.
 */
internal fun partyCall(party: PartyState, inCall: Boolean, talking: Set<Long>, selfDiscordId: Long?, muted: Boolean, deafened: Boolean,
                       volume: Int, pictures: BubblePictures): VoiceContext? {
    val current = party.party ?: return null
    val me = party.memberId ?: return null
    if (!inCall) return null
    val tags = pictures.byTag
    val participants = current.members.map { member ->
        val self = member.id == me
        val discordId = if (self) selfDiscordId ?: member.discordId else member.discordId
        val voice = if (self) VoiceMode.EMUFII else member.voice ?: VoiceMode.NONE
        val avatar = (if (self) pictures.mine else member.tag?.let { tags[it] }) ?: discordId?.let { pictures.discord[it] }
        VoiceParticipant(member.id, member.name, talking = voice == VoiceMode.EMUFII && discordId != null && discordId in talking,
            micMuted = self && muted, avatar = avatar, voice = voice)
    }
    return VoiceContext(me, current.name, participants, muted, deafened, volume)
}

internal fun voiceOverlayVisible(appVisible: Boolean, context: VoiceContext?): Boolean = !appVisible && context != null

/** Friends' pictures keyed by the tag the coordinator shows for them in [partyCode]. */
internal fun tagPictures(partyCode: String?, friends: Map<String, File>): Map<String, File> =
    if (partyCode == null) emptyMap() else friends.mapKeys { (code, _) -> PartyTags.tag(partyCode, code) }
