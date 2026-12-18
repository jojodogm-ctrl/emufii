package eu.emufii.app.ui.screens.onboarding

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.ShadowTone

/**
 * What Android is about to show, drawn as a sketch: its title, its body as bars and the button to press. Android's own
 * wording would be a claim about every manufacturer's build; the sketch only says what kind of window comes.
 */
internal sealed interface Sketch {
    data class Dialog(val title: Int?, val mark: Mark, val buttons: List<Int>, val accept: Int) : Sketch
    data class Toggle(val title: Int, val row: Int?) : Sketch
    data object Folder : Sketch
    data object HomeApp : Sketch
}

internal fun sketchFor(page: OnbPage): Sketch? = when (page) {
    OnbPage.FOLDER, OnbPage.PSP, OnbPage.PS2 -> Sketch.Folder
    OnbPage.LAUNCH -> Sketch.Toggle(R.string.onb_sys_accessibility, R.string.onb_sys_downloaded)
    OnbPage.VPN -> Sketch.Dialog(R.string.onb_sys_vpn, Mark.of(SettingGlyph.Key), listOf(R.string.onb_sys_cancel, R.string.onb_sys_ok), 1)
    OnbPage.BATTERY -> Sketch.Dialog(null, Mark.of(SettingGlyph.Battery), listOf(R.string.onb_sys_refuse, R.string.onb_sys_allow), 1)
    OnbPage.FRIENDS -> Sketch.Dialog(null, Mark.of(SettingGlyph.Bell), listOf(R.string.onb_sys_allow, R.string.onb_sys_deny), 0)
    OnbPage.MIC -> Sketch.Dialog(null, OnbGlyph.Mic.mark, listOf(R.string.onb_sys_allow, R.string.onb_sys_deny), 0)
    OnbPage.OVERLAY -> Sketch.Toggle(R.string.onb_sys_overlay, null)
    OnbPage.HOME -> Sketch.HomeApp
    OnbPage.LISTENER -> Sketch.Toggle(R.string.onb_sys_notif_access, null)
    OnbPage.BRIGHTNESS -> Sketch.Toggle(R.string.onb_sys_write, null)
    else -> null
}

@Composable
internal fun AndroidSketch(sketch: Sketch, modifier: Modifier = Modifier, scale: Float = 1f) {
    val dark = LocalEmufiiDarkTheme.current
    val surface = if (dark) themeColor("onboarding.sketch.surface-dark", 0xFF2B2930) else themeColor("onboarding.sketch.surface-light", 0xFFF7F2FA)
    val ink = if (dark) themeColor("onboarding.sketch.ink-dark", 0xFFE6E0E9) else themeColor("onboarding.sketch.ink-light", 0xFF1D1B20)
    val faint = ink.copy(alpha = 0.16f)
    val action = if (dark) themeColor("onboarding.sketch.action-dark", 0xFFD0BCFF) else themeColor("onboarding.sketch.action-light", 0xFF6750A4)
    val shape = RoundedCornerShape(18.dp * scale)
    Column(
        modifier
            .fillMaxWidth()
            .shadow(8.dp * scale, shape, ambientColor = ShadowTone.ambient, spotColor = ShadowTone.spot)
            .clip(shape)
            .background(surface)
            .padding(horizontal = 14.dp * scale, vertical = 12.dp * scale),
        verticalArrangement = Arrangement.spacedBy(7.dp * scale)
    ) {
        when (sketch) {
            is Sketch.Dialog -> {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { MarkIcon(sketch.mark, action, 16.dp * scale) }
                if (sketch.title != null) {
                    Text(stringResource(sketch.title), fontSize = 13.sp * scale, fontWeight = FontWeight.Bold, color = ink, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else Bar(0.62f, faint.copy(alpha = 0.3f), 9.dp * scale, center = true)
                Bar(0.92f, faint, 6.dp * scale, center = true)
                Bar(0.78f, faint, 6.dp * scale, center = true)
                Row(Modifier.fillMaxWidth().padding(top = 2.dp * scale), horizontalArrangement = Arrangement.spacedBy(12.dp * scale, Alignment.End)) {
                    sketch.buttons.forEachIndexed { i, label ->
                        val lit = i == sketch.accept
                        Text(
                            stringResource(label),
                            fontSize = 11.5.sp * scale,
                            fontWeight = FontWeight.Bold,
                            color = action,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp * scale))
                                .background(if (lit) action.copy(alpha = 0.14f) else Color.Transparent)
                                .padding(horizontal = 7.dp * scale, vertical = 3.dp * scale)
                        )
                    }
                }
            }
            is Sketch.Toggle -> {
                Text(stringResource(sketch.title), fontSize = 13.sp * scale, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sketch.row != null) Text(stringResource(sketch.row), fontSize = 10.5.sp * scale, fontWeight = FontWeight.SemiBold, color = ink.copy(alpha = 0.6f), maxLines = 1)
                SketchRow("Emufii", ink, action, scale, lit = true, toggle = true)
                Bar(0.7f, faint, 6.dp * scale)
            }
            Sketch.Folder -> {
                Text(stringResource(R.string.onb_sys_internal), fontSize = 12.sp * scale, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
                SketchRow(null, ink, action, scale, lit = true, toggle = false)
                SketchRow(null, ink, action, scale, lit = false, toggle = false)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    Text(
                        stringResource(R.string.onb_sys_use_folder),
                        fontSize = 11.sp * scale,
                        fontWeight = FontWeight.Bold,
                        color = if (dark) themeColor("onboarding.sketch.on-action-dark", 0xFF381E72) else Color.White,
                        maxLines = 1,
                        modifier = Modifier.clip(CircleShape).background(action).padding(horizontal = 10.dp * scale, vertical = 4.dp * scale)
                    )
                }
            }
            Sketch.HomeApp -> {
                Text(stringResource(R.string.onb_sys_home), fontSize = 13.sp * scale, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
                SketchRow("Emufii", ink, action, scale, lit = true, toggle = false, radio = true)
                SketchRow(null, ink, action, scale, lit = false, toggle = false, radio = true)
            }
        }
    }
}

@Composable
private fun Bar(fraction: Float, color: Color, height: Dp, center: Boolean = false) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (center) Alignment.Center else Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth(fraction).height(height).clip(CircleShape).background(color))
    }
}

@Composable
private fun SketchRow(label: String?, ink: Color, action: Color, scale: Float, lit: Boolean, toggle: Boolean, radio: Boolean = false) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp * scale))
            .background(if (lit) action.copy(alpha = 0.10f) else Color.Transparent)
            .padding(horizontal = 6.dp * scale, vertical = 5.dp * scale),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp * scale)
    ) {
        if (radio) {
            Box(
                Modifier.size(12.dp * scale).clip(CircleShape).border(1.6.dp * scale, if (lit) action else ink.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center
            ) { if (lit) Box(Modifier.size(6.dp * scale).clip(CircleShape).background(action)) }
        } else if (!toggle) {
            MarkIcon(Mark.of(SettingGlyph.Folder), ink.copy(alpha = 0.6f), 13.dp * scale)
        }
        if (label != null) Text(label, fontSize = 12.sp * scale, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, modifier = Modifier.weight(1f))
        else Box(Modifier.weight(1f)) { Box(Modifier.width(80.dp * scale).height(6.dp * scale).clip(CircleShape).background(ink.copy(alpha = 0.16f))) }
        if (toggle) {
            Box(Modifier.size(width = 26.dp * scale, height = 15.dp * scale).clip(CircleShape).background(action), contentAlignment = Alignment.CenterEnd) {
                Box(Modifier.padding(2.dp * scale).size(11.dp * scale).clip(CircleShape).background(Color.White))
            }
        }
        Spacer(Modifier.width(0.dp))
    }
}
