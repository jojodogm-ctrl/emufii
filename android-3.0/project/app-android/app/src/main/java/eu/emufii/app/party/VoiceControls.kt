package eu.emufii.app.party

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.audio.VolumeMixer
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.fadingScroll
import eu.emufii.app.ui.components.scrollFade
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.CycleOwner
import eu.emufii.app.ui.screens.library.PopupFooter
import eu.emufii.app.ui.screens.library.PopupTokens
import eu.emufii.app.ui.screens.settings.LineToggle
import eu.emufii.app.ui.sky.drawSpeaker
import eu.emufii.app.ui.sky.friends.Glyphs
import kotlin.math.roundToInt

@Composable
internal fun ColumnScope.VoiceControls(call: VoiceContext, lower: Boolean, closeLabel: String) {
    val volumeOwner = remember { CycleOwner() }
    val first = VoiceControl.entries.firstOrNull { it in call.controls }
    val members = call.bubbles()
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
        val fontScale = LocalDensity.current.fontScale
        val columns = if (lower && maxWidth >= 320.dp * fontScale && members.size > 1) 2 else 1
        val short = maxHeight < (call.controls.size * 53 + 48).dp * fontScale.coerceAtLeast(1f)
        Column(
            if (short) Modifier.fadingScroll() else Modifier,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (VoiceControl.MUTE in call.controls) {
                VoiceSwitch(stringResource(R.string.fp_hint_mic), !call.muted,
                    if (call.muted) Glyphs.micOff else Glyphs.mic, preferred = first == VoiceControl.MUTE) {
                    VoiceSession.setMuted(!call.muted)
                }
            }
            if (VoiceControl.DEAFEN in call.controls) {
                VoiceSwitch(stringResource(R.string.voice_listening), !call.deafened,
                    if (call.deafened) Glyphs.phonesOff else Glyphs.phones, preferred = first == VoiceControl.DEAFEN) {
                    VoiceSession.setDeafened(!call.deafened)
                }
            }
            if (VoiceControl.VOLUME in call.controls) VoiceVolume(call.volume, volumeOwner, first == VoiceControl.VOLUME)
            if (members.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
                VoiceRoster(members, columns, if (short) Modifier else Modifier.weight(1f, fill = false))
            }
            if (VoiceControl.LEAVE in call.controls) {
                CardLine(stringResource(R.string.voice_leave_keep_game), Glyphs.exit, VoiceSession::leave, enabled = true,
                    danger = true, preferred = first == VoiceControl.LEAVE, modifier = Modifier.heightIn(min = 48.dp), maxLabelLines = 2)
            }
        }
    }
    val action = if (volumeOwner.focused) "◄ ►" to stringResource(R.string.quick_hint_adjust)
        else "A" to stringResource(R.string.panel_hint_choose)
    val hintInk = MaterialTheme.colorScheme.onSurfaceVariant
    if (first == null) PopupFooter("B" to closeLabel, labelColor = hintInk) else PopupFooter(action, "B" to closeLabel, labelColor = hintInk)
}

@Composable
private fun VoiceSwitch(label: String, on: Boolean, glyph: DrawScope.(Color) -> Unit, preferred: Boolean, onClick: () -> Unit) {
    CardLine(label, glyph, onClick, enabled = true, preferred = preferred, plain = true, role = Role.Switch,
        modifier = Modifier.heightIn(min = 48.dp).semantics { toggleableState = ToggleableState(on) },
        trailing = { LineToggle(on) })
}

@Composable
private fun VoiceVolume(volume: Int, owner: CycleOwner, preferred: Boolean) {
    val label = stringResource(R.string.discord_volume)
    val value = stringResource(R.string.voice_percent, volume)
    val step: (Int) -> Unit = { direction ->
        Sfx.click()
        VoiceSession.stepVolume(direction)
    }
    CardLine(label, { drawSpeaker(it) }, { VoiceSession.stepVolume(1) }, enabled = true, plain = true,
        preferred = preferred, maxLabelLines = 2, cycleOwner = owner,
        cycle = CardCycle(value, volume / 25, 5, turn = step),
        modifier = Modifier.heightIn(min = 48.dp).clearAndSetSemantics {
            contentDescription = label
            stateDescription = value
            progressBarRangeInfo = ProgressBarRangeInfo(volume.toFloat(), 0f..100f, 100 / VolumeMixer.STEP - 1)
            setProgress { target ->
                val next = (target.coerceIn(0f, 100f) / VolumeMixer.STEP).roundToInt() * VolumeMixer.STEP
                if (next != volume) VoiceSession.setVolume(next)
                next != volume
            }
        })
}

@Composable
private fun VoiceRoster(members: List<Bubble>, columns: Int, modifier: Modifier) {
    val scroll = rememberScrollState()
    val rowHeight = with(LocalDensity.current) { 36.dp.toPx() }
    val owner = remember(scroll, rowHeight) { VoiceRosterOwner(scroll, rowHeight) }
    Column(modifier.fillMaxWidth().heightIn(max = 118.dp)
        .navTarget(owner = owner, enabled = scroll.canScrollForward || scroll.canScrollBackward,
            landing = false, shape = RoundedCornerShape(PopupTokens.itemCorner))
        .scrollFade(scroll, 8.dp).verticalScroll(scroll).padding(horizontal = 4.dp)) {
        members.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { member -> key(member.id) { VoiceMember(member, Modifier.weight(1f)) } }
                if (row.size < columns) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private class VoiceRosterOwner(private val scroll: ScrollState, private val rowHeight: Float) : NavOwner() {
    override fun origin() = containerBounds()
    override fun move(dir: NavDir): Boolean = when (dir) {
        NavDir.Up -> scroll.dispatchRawDelta(-rowHeight) != 0f
        NavDir.Down -> scroll.dispatchRawDelta(rowHeight) != 0f
        else -> false
    }
}

@Composable
private fun VoiceMember(member: Bubble, modifier: Modifier) {
    val name = if (member.me) stringResource(R.string.fp_you) else member.name
    val status = stringResource(when {
        member.micMuted -> R.string.voice_mic_muted
        member.voice == VoiceMode.NONE -> R.string.bubbles_no_voice
        member.voice == VoiceMode.DISCORD -> R.string.bubbles_on_discord
        member.talking -> R.string.voice_speaking
        else -> R.string.sessions_connected
    })
    Row(modifier.heightIn(min = 36.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        VoiceFace(member, 28.dp)
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            Text(name, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.5.sp, lineHeight = 16.sp,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
