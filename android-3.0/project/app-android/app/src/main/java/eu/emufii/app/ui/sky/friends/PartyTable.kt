package eu.emufii.app.ui.sky.friends

import eu.emufii.app.ui.components.fadingScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.party.VoiceMode
import eu.emufii.app.social.DiscordUi
import eu.emufii.app.social.FriendsUi
import eu.emufii.app.social.PartyGameUi
import eu.emufii.app.social.PartyHeader
import eu.emufii.app.social.Presence
import eu.emufii.app.social.VoiceUi
import eu.emufii.app.social.DiscordPrompt
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.errorTone
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.screens.session.FramedCover
import eu.emufii.app.ui.screens.session.Tnum
import eu.emufii.app.ui.Sfx
import kotlinx.coroutines.delay

internal class TableCalls(
    val create: () -> Unit,
    val mic: () -> Unit,
    val sound: () -> Unit,
    val respond: (PartyGameUi, accept: Boolean, ready: Boolean) -> Unit,
    val control: (PartyGameUi, action: String) -> Unit,
    val leave: () -> Unit,
    val volume: (steps: Int) -> Unit,
    val voice: (VoiceMode) -> Unit,
)

private class TableAction(
    val label: String,
    val glyph: DrawScope.(Color) -> Unit,
    val lead: Boolean = false,
    val blocked: Boolean = false,
    val danger: Boolean = false,
    val run: () -> Unit,
)

/** The proposal the table is about: the one you play or are invited to, else the first. */
private fun focusGame(party: PartyHeader): PartyGameUi? =
    party.games.firstOrNull { it.youPlay || it.youAreInvited } ?: party.games.firstOrNull()

@Composable
private fun tableActions(party: PartyHeader, game: PartyGameUi?, calls: TableCalls, leaving: Boolean, onLeave: () -> Unit): List<TableAction> {
    val list = mutableListOf<TableAction>()
    if (game != null) {
        val hostCalls = game.youHost || party.isHost
        if (game.youAreInvited && !game.youPlay) {
            list += TableAction(stringResource(R.string.fp_join_game), Glyphs.enter, lead = true) { calls.respond(game, true, false) }
        }
        if (game.youPlay && !game.youHost && !game.dsHle) {
            list += if (game.youLackGame) {
                TableAction(stringResource(R.string.fp_lack_game), Glyphs.cross, blocked = true) {}
            } else {
                TableAction(
                    stringResource(if (game.youAreReady) R.string.fp_not_ready else R.string.fp_ready),
                    Glyphs.ready,
                    lead = !game.youAreReady,
                ) { calls.respond(game, true, !game.youAreReady) }
            }
        }
        if (game.dsHle && game.youPlay) list += TableAction(stringResource(R.string.ds_room_open), Glyphs.play, lead = list.none { it.lead }) {
            eu.emufii.app.party.PartyController.openGame(game.sessionCode)
        }
        if (hostCalls) {
            if (!game.dsHle) {
                if (!game.running) list += TableAction(stringResource(R.string.fp_start_group), Glyphs.play, lead = list.none { it.lead }) { calls.control(game, "start") }
                else list += TableAction(stringResource(R.string.fp_stop_group), Glyphs.stop) { calls.control(game, "stop") }
            }
            list += TableAction(stringResource(R.string.fp_invite_all), Glyphs.personPlus) { calls.control(game, "invite") }
            list += TableAction(stringResource(R.string.fp_close_game), Glyphs.cross) { calls.control(game, "close") }
        }
        if (game.youPlay && !game.youHost) {
            list += TableAction(stringResource(R.string.fp_leave_game), Glyphs.exit) { calls.respond(game, false, false) }
        }
    }
    val voice = party.voice
    if (voice != null) {
        val mode = voice.mode
        if (voice.inPartyCall) {
            list += TableAction(stringResource(if (voice.micMuted) R.string.discord_mic_on else R.string.discord_mic_off), if (voice.micMuted) Glyphs.micOff else Glyphs.mic) { calls.mic() }
            list += TableAction(stringResource(if (voice.soundMuted) R.string.discord_sound_on else R.string.discord_sound_off), if (voice.soundMuted) Glyphs.phonesOff else Glyphs.phones) { calls.sound() }
        } else if (mode != VoiceMode.EMUFII && voice.discordReady) {
            list += TableAction(stringResource(R.string.voice_choose_emufii), Glyphs.phones) { calls.voice(VoiceMode.EMUFII) }
        }
        if (mode != VoiceMode.DISCORD) list += TableAction(stringResource(R.string.voice_choose_discord), Glyphs.phonesOff) { calls.voice(VoiceMode.DISCORD) }
        if (mode != VoiceMode.NONE) list += TableAction(stringResource(R.string.voice_choose_none), Glyphs.phonesOff) { calls.voice(VoiceMode.NONE) }
    }
    list += TableAction(stringResource(if (leaving) R.string.fp_leave_party_confirm else R.string.fp_leave_party), Glyphs.exit, danger = true, run = onLeave)
    return list
}

/** Leaving the party takes a second press: the first one says so in the line itself, which stays where it is. */
@Composable
internal fun rememberLeave(leave: () -> Unit): Pair<Boolean, () -> Unit> {
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(leaving) {
        if (leaving) {
            delay(LEAVE_ARM_MS)
            leaving = false
        }
    }
    return leaving to {
        if (leaving) {
            leaving = false
            leave()
        } else leaving = true
    }
}

private const val LEAVE_ARM_MS = 3_500L

/** What the voice is doing: there is none without the Social SDK, and none either before a Discord account is linked. */
@Composable
private fun voiceWord(party: PartyHeader, discord: DiscordUi): String {
    val voice = party.voice
    return stringResource(
        when {
            voice == null -> R.string.fp_no_voice
            voice.mode == VoiceMode.DISCORD -> R.string.bubbles_on_discord
            voice.mode == VoiceMode.NONE -> R.string.bubbles_no_voice
            voice.inCall -> R.string.fp_voice
            discord.prompt == DiscordPrompt.LINK || discord.prompt == DiscordPrompt.AUTHORIZE -> R.string.fp_voice_unlinked
            discord.prompt != null && discord.prompt != DiscordPrompt.CONNECTING -> R.string.fp_voice_unavailable
            else -> R.string.fp_voice_connecting
        }
    )
}

/** The mixer's voice level, turned by left and right like the game card's cycles. */
@Composable
private fun volumeCycle(voice: VoiceUi, calls: TableCalls): CardCycle =
    CardCycle("${voice.volume} %", voice.volume / VOLUME_DOT, 100 / VOLUME_DOT + 1) { step ->
        Sfx.click()
        calls.volume(step)
    }

private const val VOLUME_DOT = 25

private const val SEATS_SHOWN = 8

@Composable
internal fun ColumnScope.PartyTablePlate(ui: FriendsUi, library: List<Rom>, live: Boolean, talk: State<Float>, calls: TableCalls) {
    eu.emufii.app.ui.nav.NavLanding(Second.Table)
    val party = ui.party
    if (party == null) {
        Text(stringResource(R.string.fp_your_party), fontSize = 17.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 4.dp))
        Text(
            stringResource(if (ui.discord.available) R.string.fp_table_lede else R.string.fp_table_lede_quiet),
            fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        CardLine(stringResource(R.string.fp_create_party), Glyphs.plus, calls.create, enabled = live, preferred = true)
        return
    }
    val game = focusGame(party)
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(stringResource(R.string.fp_your_party), fontSize = 17.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
        Text("· ${party.members.size} / $PARTY_MAX", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, style = Tnum)
        Spacer(Modifier.weight(1f))
        Text(voiceWord(party, ui.discord), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = if (party.voice?.let { it.inCall && it.inPartyCall } == true) presenceInk(Presence.PLAYING) else MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Box(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            party.members.take(SEATS_SHOWN).forEach { m -> SeatFace(m, 28.dp, talk) }
        }
    }
    if (game != null) {
        val rom = gameRom(library, game.title, game.titleId)
        val host = party.members.firstOrNull { it.id == game.hostMemberId }?.name
        val ready = game.players.count { game.ready[it] == true || it == game.hostMemberId }
        Row(
            Modifier.fillMaxWidth().background(wellInk(), RowShape).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FramedCover(rom, game.title, 44.dp, corner = 5.dp)
            Column(Modifier.weight(1f)) {
                Text(game.title, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(host, stringResource(R.string.fp_ready_count, ready, game.players.size.coerceAtLeast(1))).joinToString(" · "),
                    fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, style = Tnum, maxLines = 1
                )
                if (game.youLackGame) Text(stringResource(R.string.fp_lack_game), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = errorTone(), maxLines = 1)
            }
        }
    } else {
        Text(stringResource(R.string.fp_no_proposal), fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    }
    val (leaving, onLeave) = rememberLeave(calls.leave)
    // The well above already says what is missing.
    val actions = tableActions(party, game, calls, leaving, onLeave).filter { !it.blocked }
    val lead = actions.indexOfFirst { it.lead }.takeIf { it >= 0 } ?: 0
    Column(
        Modifier.weight(1f, fill = false).fadingScroll(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        actions.forEachIndexed { i, a ->
            CardLine(a.label, a.glyph, a.run, enabled = live, preferred = i == lead, danger = a.danger, plain = !a.lead && !a.danger)
        }
        party.voice?.takeIf { it.inPartyCall }?.let { voice ->
            CardLine(stringResource(R.string.discord_volume), Glyphs.phones, { calls.volume(1) }, enabled = live, plain = true, cycle = volumeCycle(voice, calls))
        }
    }
}
