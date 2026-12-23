package eu.emufii.app.ds

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.mpds.online.NativeBridge.Keys
import eu.emufii.app.R
import eu.emufii.app.library.Console
import eu.emufii.app.ui.theme.Teal
import eu.emufii.dshle.DsScreenGeometry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class DsControl(val bit: Int = 0) {
    Dpad, X(Keys.X), Y(Keys.Y), A(Keys.A), B(Keys.B), L(Keys.L), R(Keys.R), Select(Keys.SELECT), Start(Keys.START), Menu
}

@Composable
internal fun DsControl.label(): String = when (this) {
    DsControl.Menu -> stringResource(R.string.ds_player_menu)
    DsControl.Dpad -> stringResource(R.string.ds_player_dpad)
    else -> name.uppercase()
}

private fun DsControl.layer(positioned: Boolean) = when {
    this == DsControl.Menu -> 2f
    positioned -> 1f
    else -> 0f
}

internal class DsPlacementEditor {
    val bounds = mutableMapOf<DsControl, IntRect>()
    var selection by mutableStateOf<DsControl?>(null)
        private set
    var moving by mutableStateOf<DsControl?>(null)
        private set
    var position by mutableStateOf(Offset.Zero)
        private set
    private var revision = 0

    fun reset() {
        selection = null
        moving = null
        revision++
    }

    suspend fun track(scope: PointerInputScope, store: DsTouchLayoutStore) = with(scope) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            val started = revision
            val at = IntOffset(down.position.x.toInt(), down.position.y.toInt())
            val saved = store.value.positions
            val hits = DsControl.entries.asReversed().filter { bounds[it]?.contains(at) == true }
                .sortedByDescending { it.layer(it in saved) }
            val id = selection?.takeIf { it in hits } ?: hits.firstOrNull()
            if (id == null) {
                selection = null
                return@awaitEachGesture
            }
            val box = bounds.getValue(id)
            val width = (size.width - box.width).coerceAtLeast(0)
            val height = (size.height - box.height).coerceAtLeast(0)
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed || started != revision) break
                    val delta = change.position - down.position
                    if (moving != null || delta.getDistance() > viewConfiguration.touchSlop) {
                        val x = if (width > 0) ((box.left + delta.x) / width).coerceIn(0f, 1f) else saved[id]?.x ?: .5f
                        val y = if (height > 0) ((box.top + delta.y) / height).coerceIn(0f, 1f) else saved[id]?.y ?: .5f
                        moving = id
                        position = Offset(x, y)
                    }
                    change.consume()
                    if (!change.pressed) {
                        if (moving == null) selection = hits[(hits.indexOf(id) + 1) % hits.size]
                        else {
                            store.update(store.value.copy(positions = store.value.positions + (id to position)))
                            selection = id
                        }
                        break
                    }
                }
            } finally { moving = null }
        }
    }
}

internal data class DsTouchLayout(
    val visible: Boolean = true,
    val opacity: Int = 64,
    val scale: Int = 100,
    val raised: Boolean = false,
    val mirrored: Boolean = false,
    val positions: Map<DsControl, Offset> = emptyMap(),
) {
    val keySize get() = 39.dp * (scale / 100f)
    val targetSize get() = maxOf(48.dp, keySize)
    fun spacing(hit: Dp) = maxOf(keySize * .94f, hit * .74f)
    val railWidth get() = targetSize + spacing(targetSize) * 2 + 20.dp
}

internal class DsTouchLayoutStore(
    context: Context,
    profile: String,
    val defaults: DsTouchLayout = DsTouchLayout(),
    val console: Console = Console.DS,
) {
    private val prefs = context.getSharedPreferences("ds-touch-$profile", Context.MODE_PRIVATE)
    var value by mutableStateOf(DsTouchLayout(
        visible = prefs.getBoolean("visible", true),
        opacity = prefs.getInt("opacity", defaults.opacity).coerceIn(30, 90),
        scale = prefs.getInt("scale", defaults.scale).coerceIn(75, 125),
        raised = prefs.getBoolean("raised", false),
        mirrored = prefs.getBoolean("mirrored", false),
        positions = buildMap {
            for (id in DsControl.entries) {
                val x = prefs.getFloat("${id.name}.x", Float.NaN)
                val y = prefs.getFloat("${id.name}.y", Float.NaN)
                if (x.isFinite() && y.isFinite()) put(id, Offset(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f)))
            }
        },
    ))
        private set

    fun update(layout: DsTouchLayout) {
        if (value == layout) return
        val edit = prefs.edit().putBoolean("visible", layout.visible).putInt("opacity", layout.opacity)
            .putInt("scale", layout.scale).putBoolean("raised", layout.raised)
            .putBoolean("mirrored", layout.mirrored)
        if (value.positions != layout.positions) for (id in DsControl.entries) {
            val point = layout.positions[id]
            if (point == null) edit.remove("${id.name}.x").remove("${id.name}.y")
            else edit.putFloat("${id.name}.x", point.x).putFloat("${id.name}.y", point.y)
        }
        value = layout
        edit.apply()
    }
}

@Composable
internal fun DsStylus(modifier: Modifier, stylus: (Int, Int, Boolean) -> Unit) {
    Box(modifier.testTag("ds-player-stylus").pointerInput(stylus) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var contact = down
            try {
                while (contact.pressed) {
                    val point = DsScreenGeometry.lowerTouch(size.width, size.height, contact.position.x, contact.position.y)
                    if (point == null) stylus(0, 0, false) else stylus(point.x, point.y, true)
                    contact.consume()
                    contact = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                }
            } finally { stylus(0, 0, false) }
        }
    })
}

@Composable
internal fun DsTouchOverlay(modifier: Modifier, store: DsTouchLayoutStore, pad: DpSize, margin: Dp,
    editor: DsPlacementEditor?, tryingLayout: Boolean, microphoneActive: Boolean,
    button: (Int, Boolean) -> Unit, side: Dp? = null, openMenu: () -> Unit) {
    BoxWithConstraints(modifier, contentAlignment = AbsoluteAlignment.TopLeft) {
        val layout = store.value
        val screen = DpSize(maxWidth, maxHeight)
        var measuredTab by remember { mutableStateOf(IntSize.Zero) }
        val tab = with(LocalDensity.current) { DpSize(measuredTab.width.toDp(), measuredTab.height.toDp()) }
        val shortSide = minOf(pad.width, pad.height)
        val inset = (shortSide * .035f).coerceIn(6.dp, 16.dp).coerceAtMost(shortSide / 4)
        val width = pad.width - inset * 2
        val height = pad.height - inset * 2
        val middle = (width * .22f).coerceIn(56.dp, 96.dp).coerceAtMost(width * .4f)
        val gap = minOf(4.dp, height * .025f)
        val desiredHit = layout.targetSize
        val tabHeight = (tab.height - margin - inset + 2.dp).coerceIn(0.dp, height)
        val tabLane = if (tabHeight > 0.dp) maxOf(middle, (tab.width + 1.dp).coerceAtMost(width)) else middle
        val hitBesideTab = minOf(desiredHit, (width - tabLane) / 4, (height - gap) / 3)
        val hitAboveTab = minOf(desiredHit, (width - middle) / 4, (height - tabHeight - gap) / 3)
        val aboveTab = hitAboveTab > hitBesideTab
        val lane = if (aboveTab) middle else tabLane
        val bottom = if (aboveTab) tabHeight else 0.dp
        val hit = maxOf(hitBesideTab, hitAboveTab)
        val step = minOf(layout.spacing(hit), (width - lane - hit * 2) / 4, (height - bottom - hit * 2 - gap) / 2)
        val cap = minOf(layout.keySize, hit, step * 1.14f)
        val cluster = hit + step * 2
        val gameBoy = store.console.usesGameLink
        val spare = (height - bottom - hit - gap - cluster).coerceAtLeast(0.dp)
        val lift = bottom + when {
            gameBoy && side == null -> spare * if (layout.raised) .85f else .45f
            layout.raised -> minOf(64.dp, height * .18f, spare / 2)
            else -> 0.dp
        }
        // Cut the shared corners halfway between adjacent buttons when the diamond is tight.
        val faceTarget = if (step < hit * .708f) CutCornerShape(hit - step) else CircleShape
        val alpha = if (editor != null) .88f else layout.opacity / 100f
        val left = (maxWidth - pad.width) / 2 + inset
        val right = left + width
        val top = maxHeight - margin - pad.height + inset
        val beside = side != null && (gameBoy || side >= cluster + inset * 2) && height >= cluster + hit * 3 + gap * 2 + 10.dp
        val systemY = maxHeight - inset - hit - 10.dp
        val middleY = (maxHeight * .585f - lift).coerceAtLeast(inset + hit * 2 + gap * 2 + cluster / 2)
        val groupY = if (beside) minOf(middleY - cluster / 2, systemY - gap - cluster)
            else top + height - lift - cluster
        val leftCenter = maxOf(inset + cluster / 2, minOf((side ?: 0.dp) / 2, 136.dp))
        val rightCenter = maxWidth - leftCenter
        val groupLeft = if (beside) leftCenter - cluster / 2 else left
        val groupRight = if (beside) rightCenter + cluster / 2 else right
        val shoulderY = if (beside) (groupY - hit - 24.dp).coerceAtLeast(inset + hit) else top
        val faceX = if (layout.mirrored) groupLeft else groupRight - cluster
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            if (layout.visible || editor != null) {
                val dpadX = if (layout.mirrored) groupRight - cluster else groupLeft
                OverlayItem(DsControl.Dpad, store, editor, screen, DpSize(cluster, cluster), DpOffset(dpadX, groupY)) {
                    val dpad = stringResource(R.string.ds_player_dpad)
                    DsDpad(Modifier.size(cluster).semantics { contentDescription = dpad }, alpha, cap, step, hit, button)
                }
                for (id in DsControl.entries) {
                    if (id == DsControl.Dpad || id == DsControl.Menu) continue
                    if (gameBoy && (id == DsControl.X || id == DsControl.Y)) continue
                    if (gameBoy && store.console != Console.GBA && (id == DsControl.L || id == DsControl.R)) continue
                    val system = id == DsControl.Start || id == DsControl.Select
                    val pill = system || id == DsControl.L || id == DsControl.R
                    val keyWidth = maxOf(hit, if (system) cap * 1.4f else if (pill) cap * 1.16f else cap)
                    val origin = when (id) {
                        DsControl.X -> DpOffset(faceX + step, groupY)
                        DsControl.Y -> DpOffset(faceX, groupY + step)
                        DsControl.A -> DpOffset(faceX + step * 2, groupY + if (gameBoy) step * .6f else step)
                        DsControl.B -> if (gameBoy) DpOffset(faceX + step * .25f, groupY + step * 1.4f)
                            else DpOffset(faceX + step, groupY + step * 2)
                        DsControl.L -> DpOffset(if (beside) leftCenter - keyWidth / 2 else left, shoulderY)
                        DsControl.R -> DpOffset(if (beside) rightCenter - keyWidth / 2 else right - keyWidth, shoulderY)
                        DsControl.Select -> if (beside) DpOffset(leftCenter - keyWidth / 2, systemY)
                            else DpOffset(maxWidth / 2 - gap / 2 - keyWidth, top)
                        DsControl.Start -> if (beside) DpOffset(rightCenter - keyWidth / 2, systemY)
                            else DpOffset(maxWidth / 2 + gap / 2, top)
                    }
                    key(id) {
                        OverlayItem(id, store, editor, screen, DpSize(keyWidth, hit), origin) {
                            DsKey(id, store.console, hit, cap, alpha, button, pill = pill,
                                targetShape = if (pill) null else faceTarget)
                        }
                    }
                }
            }
            OverlayItem(DsControl.Menu, store, editor, screen, tab,
                if (beside) DpOffset(maxWidth - inset - tab.width, inset / 2)
                else DpOffset((maxWidth - tab.width) / 2, maxHeight - tab.height)) {
                DsDockTab(Modifier.onSizeChanged { measuredTab = it }, tryingLayout && editor == null, microphoneActive, openMenu)
            }
            if (editor != null) {
                Box(Modifier.matchParentSize().zIndex(5f).pointerInput(editor, screen, LocalDensity.current) {
                    editor.track(this, store)
                })
            }
        }
    }
}

@Composable
private fun OverlayItem(id: DsControl, store: DsTouchLayoutStore, editor: DsPlacementEditor?, screen: DpSize,
    target: DpSize, origin: DpOffset, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val size = with(density) { IntSize(target.width.roundToPx(), target.height.roundToPx()) }
    val travel = with(density) { IntSize((screen.width.roundToPx() - size.width).coerceAtLeast(0),
        (screen.height.roundToPx() - size.height).coerceAtLeast(0)) }
    val initial = with(density) { Offset(origin.x.toPx().coerceIn(0f, travel.width.toFloat()),
        origin.y.toPx().coerceIn(0f, travel.height.toFloat())) }
    val moving = editor != null && editor.moving == id
    val custom = if (editor != null && moving) editor.position else store.value.positions[id]
    val point = custom?.let { Offset(it.x * travel.width, it.y * travel.height) } ?: initial
    val offset = IntOffset(point.x.roundToInt(), point.y.roundToInt())
    val chosen = editor?.selection == id
    val layer = when {
        moving -> 4f
        chosen -> 3f
        else -> id.layer(custom != null)
    }
    Box(Modifier.zIndex(layer).absoluteOffset { offset }) {
        if (editor == null) {
            content()
        } else {
            SideEffect { editor.bounds[id] = IntRect(offset, size) }
            Box(Modifier.clearAndSetSemantics {}) { content() }
            val active = moving || chosen
            val rim = if (active) Teal.darkBright else Color.White.copy(alpha = .46f)
            val label = id.description(store.console)
            Box(Modifier.matchParentSize().border(if (active) 2.dp else 1.dp, rim, RoundedCornerShape(10.dp))
                .semantics { contentDescription = label; selected = active }.testTag("ds-move-${id.name}"))
        }
    }
}

private val padInk = Color(0xFF191624)
private val padRim = Color(0xFFD4EEE9)

@Composable
private fun DsControl.description(console: Console): String =
    if (bit != 0 && console == Console.DS) stringResource(R.string.ds_player_button, label()) else label()

@Composable
private fun DsKey(id: DsControl, console: Console, hit: Dp, cap: Dp, alpha: Float, button: (Int, Boolean) -> Unit,
    modifier: Modifier = Modifier, pill: Boolean = false, targetShape: Shape? = null) {
    var held by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val description = id.description(console)
    val label = id.label()
    val bit = id.bit
    val system = label.length > 1
    val width = if (system) cap * 1.4f else if (pill) cap * 1.16f else cap
    val shape = if (pill) RoundedCornerShape(8.dp) else CircleShape
    val target = modifier.size(maxOf(hit, width), hit)
    Box((if (targetShape != null) target.clip(targetShape) else target).semantics {
        role = Role.Button
        contentDescription = description
        onClick {
            scope.launch {
                button(bit, true)
                try { delay(80) } finally { button(bit, false) }
            }
            true
        }
    }.pointerInput(bit, button) {
        awaitEachGesture {
            awaitFirstDown().consume()
            held = true
            button(bit, true)
            try {
                do {
                    val changes = awaitPointerEvent().changes
                    changes.forEach { it.consume() }
                } while (changes.any { it.pressed })
            } finally { held = false; button(bit, false) }
        }
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(width, if (pill) cap * .62f else cap)
            .background(if (held) Teal.darkBright else padInk.copy(alpha = alpha), shape)
            .border(1.dp, padRim.copy(alpha = alpha), shape), contentAlignment = Alignment.Center) {
            Text(label, color = if (held) padInk else Color.White, fontWeight = FontWeight.Black,
                fontSize = (cap.value * if (system) .25f else .46f).sp, maxLines = 1)
        }
    }
}

private val directions = intArrayOf(Keys.UP, Keys.RIGHT, Keys.DOWN, Keys.LEFT)

@Composable
private fun DsDpad(modifier: Modifier, alpha: Float, cap: Dp, step: Dp, hit: Dp, button: (Int, Boolean) -> Unit) {
    var held by remember { mutableIntStateOf(0) }
    val target = remember(hit, step) {
        val span = hit + step * 2
        val fraction = if (span > 0.dp) hit / span else 1f
        GenericShape { size, _ ->
            val arm = size.width * fraction / 2f
            val near = size.width / 2f - arm
            val far = size.width - near
            val bevel = minOf(near, arm * .45f)
            moveTo(near, 0f)
            lineTo(far, 0f)
            lineTo(far, near - bevel)
            lineTo(far + bevel, near)
            lineTo(size.width, near)
            lineTo(size.width, far)
            lineTo(far + bevel, far)
            lineTo(far, far + bevel)
            lineTo(far, size.height)
            lineTo(near, size.height)
            lineTo(near, far + bevel)
            lineTo(near - bevel, far)
            lineTo(0f, far)
            lineTo(0f, near)
            lineTo(near - bevel, near)
            lineTo(near, near - bevel)
            close()
        }
    }
    fun press(mask: Int) {
        directions.forEach { bit ->
            if ((held xor mask) and bit != 0) button(bit, mask and bit != 0)
        }
        held = mask
    }
    Canvas(modifier.clip(target).testTag("ds-player-dpad").pointerInput(button) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var contact = down
            try {
                while (contact.pressed) {
                    val x = contact.position.x / size.width - .5f
                    val y = contact.position.y / size.height - .5f
                    var mask = 0
                    if (abs(x) <= .55f && abs(y) <= .55f) {
                        if (abs(x) > .10f && abs(x) > abs(y) * .44f) mask = if (x > 0) Keys.RIGHT else Keys.LEFT
                        if (abs(y) > .10f && abs(y) > abs(x) * .44f) mask = mask or (if (y > 0) Keys.DOWN else Keys.UP)
                    }
                    press(mask)
                    contact.consume()
                    contact = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                }
            } finally { press(0) }
        }
    }) {
        val arm = cap.toPx() * .44f
        val outer = step.toPx() + arm
        val mid = size.width / 2
        val radius = CornerRadius(5.dp.toPx())
        val cross = Path.combine(PathOperation.Union,
            Path().apply { addRoundRect(RoundRect(mid - arm, mid - outer, mid + arm, mid + outer, radius)) },
            Path().apply { addRoundRect(RoundRect(mid - outer, mid - arm, mid + outer, mid + arm, radius)) })
        drawPath(cross, padInk.copy(alpha = alpha))
        drawPath(cross, padRim.copy(alpha = alpha), style = Stroke(1.dp.toPx(), join = StrokeJoin.Round))
        directions.forEachIndexed { index, bit ->
            rotate(index * 90f) {
                val y = mid - step.toPx()
                val ink = if (held and bit == 0) Color.White else Teal.darkBright
                val tip = Offset(mid, y - arm * .22f)
                drawLine(ink, Offset(mid - arm * .36f, y + arm * .14f), tip, 2.dp.toPx(), StrokeCap.Round)
                drawLine(ink, tip, Offset(mid + arm * .36f, y + arm * .14f), 2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}
