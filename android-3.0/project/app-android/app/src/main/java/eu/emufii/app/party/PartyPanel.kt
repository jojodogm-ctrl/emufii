package eu.emufii.app.party

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.session.Session
import eu.emufii.app.ui.components.fadingScroll
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.PopupFooter
import eu.emufii.app.ui.screens.library.drawScreensGlyph
import eu.emufii.app.ui.sky.friends.Glyphs
import eu.emufii.app.ui.sky.friends.rememberLeave
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.socialUi
import eu.emufii.discord.DiscordSocial

@Composable
internal fun PartyPanel(call: VoiceContext, state: PartyState, dual: Boolean, lower: Boolean, anchor: Rect?,
                       voice: Boolean, onTab: (Boolean) -> Unit, onFold: () -> Unit, onDisplay: () -> Unit,
                       onLeave: () -> Unit, onLauncher: () -> Unit) {
    val party = state.party
    val resume = stringResource(R.string.party_resume)
    VoiceMenuCard(call.title, if (voice || party == null) call.countLabel() else stringResource(R.string.party_game_menu),
        onFold, anchor = anchor) {
        if (party != null) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), RoundedCornerShape(14.dp))
            .padding(3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            MenuTab(stringResource(R.string.fp_voice), Glyphs.phones, voice, socialUi(), Modifier.weight(1f)) { onTab(true) }
            MenuTab(stringResource(R.string.fp_party), Glyphs.pad, !voice, accentUi(), Modifier.weight(1f)) { onTab(false) }
        }
        if (voice || party == null) VoiceControls(call, lower, resume) else {
            val session by PartyController.sessionState.collectAsState()
            val friends by DiscordSocial.friends.collectAsState()
            var inviting by remember { mutableStateOf(false) }
            val (leaving, leave) = rememberLeave(onLeave)
            Column(Modifier.weight(1f, fill = false).fadingScroll(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                CardLine(stringResource(R.string.party_choose_game), Glyphs.pad, onLauncher, true)
                if (session?.role == Session.Role.HOST && party.games.none { it.sessionCode == session?.code }) {
                    CardLine(stringResource(R.string.party_offer_game), Glyphs.plus, { PartyController.offer() }, true)
                }
                party.games.forEach { game -> key(game.id) {
                    GameActions(game, state.memberId, party.owner, session, onLauncher)
                } }
                if (dual) {
                    CardLine(stringResource(R.string.party_move_display), { drawScreensGlyph(it, lower = !lower) }, onDisplay, true, plain = true)
                }
                if (friends.isNotEmpty()) {
                    CardLine(stringResource(R.string.discord_friends), Glyphs.personPlus, { inviting = !inviting }, true,
                        value = friends.size.toString())
                    if (inviting) friends.forEach { friend ->
                        CardLine(friend.name, Glyphs.personPlus, { DiscordSocial.invite(friend, "") }, true,
                            value = stringResource(R.string.fp_invite))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                val host = stringResource(R.string.fp_seat_host)
                val names = party.members.joinToString(" · ") { member ->
                    if (member.id == party.owner) "${member.name} ($host)" else member.name
                }
                Text(names, Modifier.padding(horizontal = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                CardLine(stringResource(if (leaving) R.string.fp_leave_party_confirm else R.string.fp_leave_party),
                    Glyphs.exit, leave, true, danger = true)
            }
            PopupFooter("A" to stringResource(R.string.panel_hint_choose), "B" to resume,
                labelColor = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MenuTab(label: String, glyph: DrawScope.(Color) -> Unit, active: Boolean, tint: Color,
                    modifier: Modifier, onClick: () -> Unit) {
    val ink = if (active) tint else MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.skyTap(RoundedCornerShape(11.dp), role = Role.Tab, onClick = onClick)
        .semantics { selected = active }.background(if (active) tint.copy(alpha = 0.14f) else Color.Transparent),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        Canvas(Modifier.size(16.dp)) { glyph(ink) }
        Text(label, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ink)
    }
}

@Composable
private fun GameActions(game: PartyGame, me: String?, owner: String, session: Session?, onLauncher: () -> Unit) {
    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
    Column(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
        Text(game.title, color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        val status = stringResource(when {
            game.dsHle -> R.string.ds_room_available
            game.running -> R.string.party_game_running
            else -> R.string.party_game_preparing
        })
        Text(stringResource(R.string.fp_game_players, status, game.players.size),
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    }
    if (me !in game.players && me in game.invited) {
        CardLine(stringResource(R.string.fp_join_game), Glyphs.enter, { PartyController.respond(game.id, true) }, true)
    }
    if (me in game.players) {
        if (session?.code == game.sessionCode && session.rom == null) {
            Text(stringResource(R.string.fp_lack_game), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
        if (game.dsHle) {
            CardLine(stringResource(R.string.ds_room_open), Glyphs.play, { PartyController.openGame(game.sessionCode); onLauncher() }, true)
        }
        CardLine(stringResource(R.string.fp_leave_game), Glyphs.exit, { PartyController.respond(game.id, false) }, true)
    }
    if (me == game.host || me == owner) {
        if (!game.dsHle) {
            if (game.running) CardLine(stringResource(R.string.fp_stop_group), Glyphs.stop, { PartyController.control(game.id, "stop") }, true)
            else CardLine(stringResource(R.string.fp_start_group), Glyphs.play, { PartyController.control(game.id, "start") }, true)
        }
        CardLine(stringResource(R.string.fp_invite_all), Glyphs.personPlus, { PartyController.control(game.id, "invite") }, true)
        CardLine(stringResource(R.string.fp_close_game), Glyphs.cross, { PartyController.control(game.id, "close") }, true, danger = true)
    }
}
