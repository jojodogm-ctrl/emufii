package eu.emufii.app.party

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.ui.components.Avatar
import eu.emufii.app.ui.sky.friends.DiscordMark
import eu.emufii.app.ui.sky.friends.Glyphs
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.themeColor
import eu.emufii.discord.DiscordSocial

private val Rim: Color get() = themeColor("party.voice-bubbles.rim", 0xFF120F1D)
private val Ink: Color get() = themeColor("party.voice-bubbles.ink", 0xFFF0EAF5)
private val MicOff: Color get() = themeColor("party.voice-bubbles.mic-off", 0xFFF0796A)
internal val DiscordGreen = Color(0xFF23A55A)

data class Bubble(val id: String, val name: String, val me: Boolean, val talking: Boolean, val micMuted: Boolean,
                  val voice: VoiceMode = VoiceMode.EMUFII, val avatar: java.io.File? = null)

/** Party members in their seat order; only Discord ids light a bubble, and only in the party's own call. */
fun bubbles(state: PartyState, talking: Set<Long>, selfDiscordId: Long?, micMuted: Boolean, myVoice: VoiceMode = VoiceMode.EMUFII,
            pictures: BubblePictures = BubblePictures()): List<Bubble> {
    val party = state.party ?: return emptyList()
    return party.members.map { member ->
        val me = member.id == state.memberId
        val voice = if (me) myVoice else member.voice ?: VoiceMode.EMUFII
        val discordId = member.discordId ?: selfDiscordId.takeIf { me }
        val inCall = voice == VoiceMode.EMUFII
        // An Emufii picture first, the friend's or your own; Discord's only for someone who has none.
        val avatar = (if (me) pictures.mine else member.tag?.let { pictures.byTag[it] }) ?: discordId?.let { pictures.discord[it] }
        Bubble(member.id, member.name, me, inCall && discordId != null && discordId in talking, inCall && me && micMuted, voice, avatar)
    }
}

/** [byTag]: friends' pictures by their `PartyTags` tag in this party. */
data class BubblePictures(
    val mine: java.io.File? = null,
    val byTag: Map<String, java.io.File> = emptyMap(),
    val discord: Map<Long, java.io.File> = emptyMap(),
)

@Composable
internal fun VoiceBubble(
    call: VoiceContext, onOpen: () -> Unit, modifier: Modifier = Modifier, discreet: Boolean = false,
    pillModifier: Modifier = Modifier,
) {
    val members = call.bubbles().filter { it.voice == VoiceMode.EMUFII }
    val faces = if (discreet) listOfNotNull(members.firstOrNull { it.talking }) else bubbleFaces(members)
    val count = stringResource(R.string.bubbles_count, members.size)
    val description = stringResource(R.string.voice_open_controls, count)
    val glyph = when {
        call.deafened -> Glyphs.phonesOff
        call.muted -> Glyphs.micOff
        else -> Glyphs.phones
    }
    Box(modifier.heightIn(min = 48.dp).clip(CircleShape).tap(role = Role.Button, onClick = onOpen)
        .clearAndSetSemantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Row(
            pillModifier.background(Rim.copy(alpha = 0.82f), CircleShape)
                .border(1.dp, Ink.copy(alpha = 0.20f), CircleShape)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(16.dp)) { glyph(if (call.muted || call.deafened) MicOff else Ink) }
            if (faces.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy((-5).dp)) {
                faces.forEach { VoiceFace(it, 28.dp) }
            }
            if (discreet || members.size > faces.size) {
                Text(if (discreet) members.size.toString() else "+${members.size - faces.size}",
                    fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Ink)
            }
        }
    }
}

@Composable
internal fun VoiceFace(bubble: Bubble, size: Dp) {
    val badgeSize = size * 0.46f
    Box(Modifier.size(size)) {
        Avatar(name = bubble.name, imageFile = bubble.avatar, size = size, animate = false,
            modifier = Modifier.alpha(if (bubble.voice == VoiceMode.EMUFII) 1f else 0.62f)
                .border(2.dp, if (bubble.talking) DiscordGreen else Rim, CircleShape).padding(2.dp))
        if (bubble.voice != VoiceMode.EMUFII || bubble.micMuted) {
            Box(Modifier.align(Alignment.BottomEnd).size(badgeSize).background(Rim, CircleShape),
                contentAlignment = Alignment.Center) {
                if (bubble.voice == VoiceMode.DISCORD) DiscordMark(Ink, badgeSize * 0.7f)
                else Canvas(Modifier.size(badgeSize * 0.72f)) {
                    if (bubble.micMuted) Glyphs.micOff(this, MicOff) else Glyphs.phonesOff(this, Ink)
                }
            }
        }
    }
}

/** Discord invites and join requests over the game, on the app's notice plate: the overlay takes no keys, so they are answered by touch. */
@Composable
fun InviteToasts(modifier: Modifier = Modifier) {
    val invites by DiscordSocial.invites.collectAsState()
    if (invites.isEmpty()) return
    val context = LocalContext.current
    val pictures by remember { eu.emufii.app.social.DiscordAvatars.get(context) }.files.collectAsState()
    Column(modifier.padding(start = 10.dp, top = 6.dp, end = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        invites.take(2).forEach { invite ->
            eu.emufii.app.ui.notify.NoticePlate(
                eu.emufii.app.ui.notify.Notice(
                    kicker = "Discord",
                    title = invite.senderName,
                    text = stringResource(if (invite.kind == eu.emufii.discord.DiscordInviteKind.JOIN_REQUEST) R.string.fp_discord_join_request else R.string.fp_discord_invite),
                    kind = eu.emufii.app.ui.notify.NoticeKind.SOCIAL,
                    lead = eu.emufii.app.ui.notify.NoticeLead.Person(invite.senderName, pictures[invite.senderId], discord = true),
                    actions = listOf(
                        eu.emufii.app.ui.notify.NoticeAction(stringResource(R.string.bubbles_later)) { DiscordSocial.dismiss(invite) },
                        eu.emufii.app.ui.notify.NoticeAction(stringResource(R.string.bubbles_accept), primary = true) { DiscordSocial.accept(invite) },
                    ),
                ),
                armed = { true },
                onDismiss = {},
                modifier = Modifier.widthIn(max = 340.dp),
            )
        }
    }
}
