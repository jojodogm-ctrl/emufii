package eu.emufii.app.ds

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import eu.emufii.app.ds.TouchControl.*
import eu.emufii.app.ui.theme.Teal
import kotlin.math.abs
import kotlin.math.sign

@Composable
internal fun N64TouchControls(
    store: DsTouchLayoutStore,
    editor: DsPlacementEditor?,
    screen: DpSize,
    pad: DpSize,
    side: Dp?,
    inset: Dp,
    tab: DpSize,
    alpha: Float,
    button: (TouchControl, Boolean) -> Unit,
    stick: (Offset?) -> Unit,
) {
    val layout = store.value
    val menu = if (side == null) 0.dp else tab.height
    val top = screen.height - pad.height + inset + menu
    val height = (pad.height - inset * 2 - menu).coerceAtLeast(0.dp)
    val hit = minOf(layout.targetSize, (pad.width - inset * 2) / 5.8f, height / 6.4f)
    val cap = hit * .78f * (layout.scale / 100f)
    val left = if (side == null) screen.width / 4 else maxOf(inset + hit * 1.4f, minOf(side / 2, 136.dp))
    val right = screen.width - left
    val motion = if (layout.mirrored) right else left
    val actions = if (layout.mirrored) left else right
    val spare = (height - hit * 6.4f).coerceAtLeast(0.dp)
    val upper = top + hit * 1.16f + spare * if (layout.raised) .08f else .38f
    val lower = upper + hit * 2.62f + spare * .36f
    val dpad = hit * 2.34f
    val diameter = cap * 2.64f
    val stickCenter = DpOffset(motion, lower + hit * 1.29f)
    val step = hit * .78f

    OverlayItem(Dpad, store, editor, screen, DpSize(dpad, dpad), DpOffset(motion - dpad / 2, upper + hit * .1f)) {
        val label = Dpad.label()
        DsDpad(Modifier.size(dpad).semantics { contentDescription = label }, alpha, cap * .88f,
            cap * .8f, hit * .9f, button)
    }
    OverlayItem(Stick, store, editor, screen, DpSize(diameter, diameter),
        stickCenter - DpOffset(diameter / 2, diameter / 2)) {
        N64Stick(diameter, alpha, stick)
    }

    val ab = lower + hit * .56f
    for (id in store.pad.buttons) {
        val pill = id == Start || id == L || id == R || id == Z
        val width = maxOf(hit, if (id == Start) cap * 1.4f else if (pill) cap * 1.16f else cap)
        val center = when (id) {
            L -> DpOffset(left - hit * .68f, top)
            Z -> DpOffset(left + hit * .68f, top)
            R -> DpOffset(right + hit * .74f, top)
            Start -> DpOffset(right - hit * .68f, top)
            CUp -> DpOffset(actions, upper)
            CLeft -> DpOffset(actions - step, upper + step)
            CRight -> DpOffset(actions + step, upper + step)
            CDown -> DpOffset(actions, upper + step * 2)
            B -> DpOffset(actions - hit * .7f, ab)
            A -> DpOffset(actions + hit * .7f, ab + hit * .44f)
            else -> continue
        }
        key(id) {
            OverlayItem(id, store, editor, screen, DpSize(width, hit), DpOffset(center.x - width / 2, center.y)) {
                DsKey(id, store.console, hit, cap, alpha, button, pill = pill, targetShape = if (pill) null else CircleShape)
            }
        }
    }
}

internal fun stickPosition(delta: Offset, travel: Float): Offset {
    val distance = delta.getDistance()
    if (travel <= 0f || distance <= travel * .1f) return Offset.Zero
    val strength = ((distance / travel - .1f) / .9f).coerceAtMost(1f)
    val direction = delta / distance
    return when {
        abs(direction.x) < .02f -> Offset(0f, direction.y.sign * strength)
        abs(direction.y) < .02f -> Offset(direction.x.sign * strength, 0f)
        else -> direction * strength
    }
}

@Composable
private fun N64Stick(diameter: Dp, alpha: Float, stick: (Offset?) -> Unit) {
    var position by remember { mutableStateOf<Offset?>(null) }
    val label = Stick.label()
    Canvas(Modifier.size(diameter).clip(CircleShape).testTag("retro-stick")
        .semantics { contentDescription = label }.pointerInput(stick) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val center = Offset(size.width / 2f, size.height / 2f)
                var contact = down
                try {
                    while (contact.pressed) {
                        val value = stickPosition(contact.position - center, center.x * .64f)
                        if (position != value) {
                            position = value
                            stick(value)
                        }
                        contact.consume()
                        contact = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    }
                } finally {
                    position = null
                    stick(null)
                }
            }
        }) {
        val radius = size.minDimension / 2
        val rim = if (position != null) Teal.darkBright else padRim.copy(alpha = alpha)
        val edge = radius * .96f
        val diagonal = edge * .7071f
        val gate = Path().apply {
            moveTo(0f, -edge)
            lineTo(diagonal, -diagonal)
            lineTo(edge, 0f)
            lineTo(diagonal, diagonal)
            lineTo(0f, edge)
            lineTo(-diagonal, diagonal)
            lineTo(-edge, 0f)
            lineTo(-diagonal, -diagonal)
            close()
            translate(center)
        }
        drawPath(gate, padInk.copy(alpha = alpha))
        drawPath(gate, rim, style = Stroke(1.dp.toPx(), join = StrokeJoin.Round))
        drawCircle(rim.copy(alpha = alpha * .24f), radius * .64f, style = Stroke(1.dp.toPx()))
        val knob = center + (position ?: Offset.Zero) * (radius * .64f)
        drawCircle(Color(0xFF353348).copy(alpha = alpha), radius * .34f, knob)
        drawCircle(rim, radius * .34f, knob, style = Stroke(2.dp.toPx()))
        drawCircle(rim.copy(alpha = alpha * .55f), radius * .22f, knob, style = Stroke(1.dp.toPx()))
    }
}
