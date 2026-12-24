package eu.emufii.app.ui.screens.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.controlRing
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.drawSettingGlyph
import eu.emufii.app.ui.sky.oledInk
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.Day
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.TouchTarget
import eu.emufii.app.ui.theme.accentUi

/**
 * The line at the foot of a library page, on no plate of its own: where the player is and where Up and Down lead at its
 * start, what the keys do at its end. It takes [FOOT_LINE] of the page, its 48 dp to the finger spilling evenly over it.
 */
@Composable
internal fun FootLine(modifier: Modifier = Modifier, end: @Composable RowScope.() -> Unit, start: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().height(FOOT_LINE).wrapContentHeight(unbounded = true),
        horizontalArrangement = Arrangement.spacedBy(KEY_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), Arrangement.spacedBy(WAY_GAP), Alignment.CenterVertically, start)
        Row(Modifier, Arrangement.spacedBy(KEY_GAP), Alignment.CenterVertically, end)
    }
}

/** What stands over the line, on its one plate. */
@Composable
internal fun FootChip(label: String, count: Int? = null, onClick: (() -> Unit)? = null) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .then(if (onClick != null) Modifier.footTap(onClick) else Modifier)
            .height(TouchTarget)
            .stripPlate(ChipPill)
            .padding(horizontal = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null) Text(count.toString(), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = accentUi(), maxLines = 1)
    }
}

/** Where a key of the pad leads from here: [up] or down by its arrow, or the key [letter] names. */
@Composable
internal fun FootWay(label: String, up: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, letter: String? = null, word: Boolean = true) {
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = accentUi()
    Row(
        modifier.footTap(onClick, label.takeUnless { word }).height(TouchTarget),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val soft = ink.copy(alpha = 0.06f)
        val line = ink.copy(alpha = 0.16f)
        if (letter != null) KeyFace(letter, FOOT_DISC, ink.copy(alpha = 0.1f), accent, 10.sp)
        else Canvas(Modifier.size(FOOT_DISC)) {
            drawCircle(soft)
            drawCircle(line, size.minDimension / 2f - 0.4.dp.toPx(), style = Stroke(0.8.dp.toPx()))
            wayMark(up, accent)
        }
        if (word) Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ink.copy(alpha = 0.82f), maxLines = 1)
    }
}

/**
 * A key and what it does here, pressed by a finger too: without a pad its disc holds [glyph], or three dots. [stop], the
 * pad's cursor goes to it as well.
 */
@Composable
internal fun FootKey(
    key: String?,
    label: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    glyph: SettingGlyph? = null,
    word: Boolean = true,
    stop: Boolean = false,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val hole = stripFloor()
    val ring = if (stop && onClick != null) Modifier.controlRing(FootRing, onActivate = onClick, ringMax = RING_MAX) else Modifier
    Row(
        (if (onClick != null) modifier.then(ring).footTap(onClick, label.takeUnless { word }, focus = stop) else modifier).height(TouchTarget),
        horizontalArrangement = Arrangement.spacedBy(6.5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (key != null) KeyFace(key, FOOT_DISC, ink, hole, 10.5.sp)
        else Canvas(Modifier.size(FOOT_DISC)) {
            drawCircle(ink)
            if (glyph != null) inset(size.minDimension * 0.24f) { drawSettingGlyph(glyph, hole) }
            else for (i in -1..1) drawCircle(hole, 1.4.dp.toPx(), center + Offset(i * 4.2.dp.toPx(), 0f))
        }
        if (word) Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1)
    }
}

private fun DrawScope.wayMark(up: Boolean, tint: Color) {
    val w = 3.2.dp.toPx()
    val h = 2.6.dp.toPx() * if (up) -1f else 1f
    drawPath(Path().apply {
        moveTo(center.x - w, center.y - h)
        lineTo(center.x + w, center.y - h)
        lineTo(center.x, center.y + h)
        close()
    }, tint)
}

/** The floor drawn up behind the line, whatever picture stands there: its words have no plate to read on. */
@Composable
internal fun FootVeil(line: Dp, modifier: Modifier = Modifier) {
    val floor = when {
        oledInk() -> Color.Black
        LocalEmufiiDarkTheme.current -> Night.floorLow
        else -> Day.floor
    }
    Spacer(modifier.fillMaxWidth().height(line + VEIL_RISE).drawBehind {
        val at = VEIL_RISE.toPx() / size.height
        drawRect(Brush.verticalGradient(0f to floor.copy(alpha = 0f), at to floor.copy(alpha = 0.6f), 1f to floor.copy(alpha = 0.84f)))
    })
}

@Composable
private fun Modifier.footTap(onClick: () -> Unit, name: String? = null, focus: Boolean = false): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val sink by animateFloatAsState(if (pressed) 1f else 0f, Motion.press(), label = "foot-press")
    return this
        .graphicsLayer {
            scaleX = 1f - PRESS_DROP * sink
            scaleY = scaleX
        }
        .then(if (name != null) Modifier.semantics { contentDescription = name } else Modifier)
        .then(if (focus) Modifier else Modifier.focusProperties { canFocus = false })
        .tap(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
}

/** The line's room in the page; its middle stands on the rail's foot. */
internal val FOOT_LINE = 28.dp
internal val FOOT_START = 17.dp
internal val FOOT_END = 20.dp
private val FOOT_DISC = 20.dp
private val CHIP = 23.dp
private val ChipPill: Shape = InsetPill(0.dp, (TouchTarget - CHIP) / 2)
private val FootRing: Shape = InsetPill((-5).dp, (TouchTarget - CHIP) / 2 - 1.dp)
private val RING_MAX = 6.dp
private val VEIL_RISE = 34.dp
private val WAY_GAP = 13.dp
private val KEY_GAP = 17.dp
private const val PRESS_DROP = 0.03f
