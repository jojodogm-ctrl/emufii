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

@Composable
internal fun TouchControl.label(): String = when (this) {
    TouchControl.Menu -> stringResource(R.string.ds_player_menu)
    TouchControl.Dpad -> stringResource(R.string.ds_player_dpad)
    TouchControl.One -> "1"
    TouchControl.Two -> "2"
    TouchControl.Stick -> "Stick"
    TouchControl.CUp -> "C↑"
    TouchControl.CRight -> "C→"
    TouchControl.CDown -> "C↓"
    TouchControl.CLeft -> "C←"
    else -> name.uppercase()
}

private fun TouchControl.layer(positioned: Boolean) = when {
    this == TouchControl.Menu -> 2f
    positioned -> 1f
    else -> 0f
}

internal class DsPlacementEditor {
    val bounds = mutableMapOf<TouchControl, IntRect>()
    var selection by mutableStateOf<TouchControl?>(null)
        private set
    var moving by mutableStateOf<TouchControl?>(null)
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
            val hits = TouchControl.entries.asReversed().filter { bounds[it]?.contains(at) == true }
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
    val positions: Map<TouchControl, Offset> = emptyMap(),
) {
    val keySize get() = 39.dp * (scale / 100f)
    val targetSize get() = maxOf(48.dp, keySize)
    fun spacing(hit: Dp) = maxOf(keySize * .94f, hit * .74f)
    fun railWidth(pad: TouchPad) = when (pad) {
        TouchPad.MegaDrive -> targetSize * 3.16f
        TouchPad.N64 -> targetSize * 2.85f
        else -> targetSize + spacing(targetSize) * 2
    } + 20.dp
}

internal class DsTouchLayoutStore(
    context: Context,
    profile: String,
    val defaults: DsTouchLayout = DsTouchLayout(),
    val console: Console = Console.DS,
) {
    val pad = requireNotNull(console.touchPad)
    private val prefs = context.getSharedPreferences("ds-touch-$profile", Context.MODE_PRIVATE)
    var value by mutableStateOf(DsTouchLayout(
        visible = prefs.getBoolean("visible", true),
        opacity = prefs.getInt("opacity", defaults.opacity).coerceIn(30, 90),
        scale = prefs.getInt("scale", defaults.scale).coerceIn(75, 125),
        raised = prefs.getBoolean("raised", false),
        mirrored = prefs.getBoolean("mirrored", false),
        positions = buildMap {
            for (id in TouchControl.entries) {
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
        if (value.positions != layout.positions) for (id in TouchControl.entries) {
            val point = layout.positions[id]
            if (point == null) edit.remove("${id.name}.x").remove("${id.name}.y")
            else edit.putFloat("${id.name}.x", point.x).putFloat("${id.name}.y", point.y)
        }
        value = layout
        edit.apply()
    }
}

internal enum class GoldTouchProfile(private val key: String) {
    Portrait("single-portrait"),
    Landscape("single-landscape"),
    DualCompact("dual-compact"),
    DualWide("dual-wide");

    fun layout(context: Context) = DsTouchLayoutStore(context, key)
}

internal fun handheldTouchLayout(context: Context, console: Console, portrait: Boolean): DsTouchLayoutStore {
    val name = when {
        console == Console.DS -> "silver"
        console.usesGameLink -> "link-${console.name.lowercase()}"
        else -> "retro-${console.name.lowercase()}"
    }
    val orientation = if (portrait) "portrait" else "landscape"
    return DsTouchLayoutStore(context, "$name-$orientation", DsTouchLayout(scale = 115, opacity = 80), console)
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
    button: (TouchControl, Boolean) -> Unit, stick: (Offset?) -> Unit = {}, side: Dp? = null, openMenu: () -> Unit) {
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
        val singleScreen = store.console != Console.DS
        val tabHeight = if (singleScreen) 0.dp else (tab.height - margin - inset + 2.dp).coerceIn(0.dp, height)
        val tabLane = if (tabHeight > 0.dp) maxOf(middle, (tab.width + 1.dp).coerceAtMost(width)) else middle
        val hitBesideTab = minOf(desiredHit, (width - tabLane) / 4, (height - gap) / 3)
        val hitAboveTab = minOf(desiredHit, (width - middle) / 4, (height - tabHeight - gap) / 3)
        val aboveTab = hitAboveTab > hitBesideTab
        val lane = if (aboveTab) middle else tabLane
        val bottom = if (aboveTab) tabHeight else 0.dp
        val hit = maxOf(hitBesideTab, hitAboveTab)
        val six = store.pad == TouchPad.MegaDrive
        val spacing = if (six) hit * 1.08f else layout.spacing(hit)
        val step = minOf(spacing, (width - lane - hit * 2) / 4, (height - bottom - hit * 2 - gap) / 2)
        val cap = minOf(layout.keySize, hit, step * 1.14f)
        val cluster = hit + step * 2
        val spare = (height - bottom - hit - gap - cluster).coerceAtLeast(0.dp)
        val lift = bottom + when {
            singleScreen && side == null -> spare * if (layout.raised) .85f else .45f
            layout.raised -> minOf(64.dp, height * .18f, spare / 2)
            else -> 0.dp
        }
        // Cut the shared corners halfway between adjacent buttons when the diamond is tight.
        val faceTarget = if (step < hit * .708f) CutCornerShape(hit - step) else CircleShape
        val alpha = if (editor != null) .88f else layout.opacity / 100f
        val left = (maxWidth - pad.width) / 2 + inset
        val right = left + width
        val top = maxHeight - margin - pad.height + inset
        val n64 = store.pad == TouchPad.N64
        val topRows = if (TouchControl.L in store.pad.buttons) 2 else 1
        val beside = side != null && (singleScreen || (side >= cluster + inset * 2 &&
            height >= cluster + hit * 3 + gap * 2 + 10.dp))
        val systemY = maxHeight - inset - hit - 10.dp
        val middleY = (maxHeight * .585f - lift).coerceAtLeast(inset + hit * topRows + gap * 2 + cluster / 2)
        val groupY = if (beside) minOf(middleY - cluster / 2, systemY - gap - cluster)
            else top + height - lift - cluster
        val leftCenter = maxOf(inset + cluster / 2, minOf((side ?: 0.dp) / 2, 136.dp))
        val rightCenter = maxWidth - leftCenter
        val groupLeft = if (beside) leftCenter - cluster / 2 else left
        val groupRight = if (beside) rightCenter + cluster / 2 else right
        val shoulderY = if (beside) (groupY - hit - 24.dp).coerceAtLeast(inset + hit) else top
        val faceX = if (layout.mirrored) groupLeft else groupRight - cluster
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            val visible = layout.visible || editor != null
            if (visible && n64) {
                N64TouchControls(store, editor, screen, pad, side, inset, tab, alpha, button, stick)
            } else if (visible) {
                val dpadX = if (layout.mirrored) groupRight - cluster else groupLeft
                OverlayItem(TouchControl.Dpad, store, editor, screen, DpSize(cluster, cluster), DpOffset(dpadX, groupY)) {
                    val dpad = stringResource(R.string.ds_player_dpad)
                    DsDpad(Modifier.size(cluster).semantics { contentDescription = dpad }, alpha, cap, step, hit, button)
                }
                for (id in store.pad.buttons) {
                    val system = id == TouchControl.Start || id == TouchControl.Select || id == TouchControl.Mode
                    val pill = system || id == TouchControl.L || id == TouchControl.R
                    val row = six && !system
                    val keyHit = if (row) minOf(hit, cluster / 3) else hit
                    val keyCap = if (row) minOf(cap, keyHit * .92f) else cap
                    val keyWidth = maxOf(keyHit, if (system) cap * 1.4f else if (pill) cap * 1.16f else cap)
                    val origin = when {
                        row -> megaDriveButton(id, faceX, groupY, (cluster - keyHit) / 2)
                        id == TouchControl.L -> DpOffset(if (beside) leftCenter - keyWidth / 2 else left, shoulderY)
                        id == TouchControl.R -> DpOffset(if (beside) rightCenter - keyWidth / 2 else right - keyWidth, shoulderY)
                        id == TouchControl.Start -> if (beside) DpOffset(rightCenter - keyWidth / 2, systemY)
                            else DpOffset(maxWidth / 2 + gap / 2, top)
                        system -> if (beside) DpOffset(leftCenter - keyWidth / 2, systemY)
                            else DpOffset(maxWidth / 2 - gap / 2 - keyWidth, top)
                        id == TouchControl.X -> DpOffset(faceX + step, groupY)
                        id == TouchControl.Y -> DpOffset(faceX, groupY + step)
                        store.pad == TouchPad.Diamond -> if (id == TouchControl.A) DpOffset(faceX + step * 2, groupY + step)
                            else DpOffset(faceX + step, groupY + step * 2)
                        store.console.usesGameLink -> if (id == TouchControl.A) DpOffset(faceX + step * 2, groupY + step * .6f)
                            else DpOffset(faceX + step * .25f, groupY + step * 1.4f)
                        id == TouchControl.B || id == TouchControl.One -> DpOffset(faceX + step * .15f, groupY + step)
                        else -> DpOffset(faceX + step * 1.85f, groupY + step)
                    }
                    key(id) {
                        OverlayItem(id, store, editor, screen, DpSize(keyWidth, keyHit), origin) {
                            DsKey(id, store.console, keyHit, keyCap, alpha, button, pill = pill,
                                targetShape = if (pill) null else if (row) CircleShape else faceTarget)
                        }
                    }
                }
            }
            val menuWidth = if (singleScreen && side != null) side - inset else Dp.Infinity
            OverlayItem(TouchControl.Menu, store, editor, screen, tab,
                if (singleScreen || beside) DpOffset(maxWidth - inset - tab.width, inset / 2)
                else DpOffset((maxWidth - tab.width) / 2, maxHeight - tab.height)) {
                DsDockTab(Modifier.widthIn(max = menuWidth).onSizeChanged { measuredTab = it },
                    tryingLayout && editor == null, microphoneActive, openMenu)
            }
            if (editor != null) {
                Box(Modifier.matchParentSize().zIndex(5f).pointerInput(editor, screen, LocalDensity.current) {
                    editor.track(this, store)
                })
            }
        }
    }
}

private fun megaDriveButton(id: TouchControl, x: Dp, y: Dp, spacing: Dp): DpOffset {
    val column = when (id) {
        TouchControl.A, TouchControl.X -> 0
        TouchControl.B, TouchControl.Y -> 1
        else -> 2
    }
    val upper = id == TouchControl.X || id == TouchControl.Y || id == TouchControl.Z
    val level = (if (upper) .45f else 1.55f) + (1 - column) * .14f
    return DpOffset(x + spacing * column, y + spacing * level)
}

@Composable
internal fun OverlayItem(id: TouchControl, store: DsTouchLayoutStore, editor: DsPlacementEditor?, screen: DpSize,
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

internal val padInk = Color(0xFF191624)
internal val padRim = Color(0xFFD4EEE9)

@Composable
private fun TouchControl.description(console: Console): String =
    if (dsKey != 0 && console == Console.DS) stringResource(R.string.ds_player_button, label()) else label()

@Composable
internal fun DsKey(id: TouchControl, console: Console, hit: Dp, cap: Dp, alpha: Float, button: (TouchControl, Boolean) -> Unit,
    modifier: Modifier = Modifier, pill: Boolean = false, targetShape: Shape? = null) {
    var held by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val description = id.description(console)
    val label = id.label()
    val system = pill && label.length > 1
    val width = if (system) cap * 1.4f else if (pill) cap * 1.16f else cap
    val accent = if (console == Console.N64) when (id) {
        TouchControl.A -> Color(0xFF8FBEFF)
        TouchControl.B -> Color(0xFF69DFB0)
        TouchControl.CUp, TouchControl.CRight, TouchControl.CDown, TouchControl.CLeft -> Color(0xFFFFDA76)
        TouchControl.Start -> Color(0xFFFF968B)
        else -> Color.White
    } else Color.White
    val shape = if (pill) RoundedCornerShape(8.dp) else CircleShape
    val target = modifier.size(maxOf(hit, width), hit)
    Box((if (targetShape != null) target.clip(targetShape) else target).semantics {
        role = Role.Button
        contentDescription = description
        onClick {
            scope.launch {
                button(id, true)
                try { delay(80) } finally { button(id, false) }
            }
            true
        }
    }.pointerInput(id, button) {
        awaitEachGesture {
            awaitFirstDown().consume()
            held = true
            button(id, true)
            try {
                do {
                    val changes = awaitPointerEvent().changes
                    changes.forEach { it.consume() }
                } while (changes.any { it.pressed })
            } finally { held = false; button(id, false) }
        }
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(width, if (pill) cap * .62f else cap)
            .background(if (held) Teal.darkBright else padInk.copy(alpha = alpha), shape)
            .border(1.dp, (if (accent == Color.White) padRim else accent).copy(alpha = alpha), shape), contentAlignment = Alignment.Center) {
            val size = if (system) .25f else if (label.length > 1) .38f else .46f
            val fontSize = with(LocalDensity.current) { (cap * size).toSp() }
            Text(label, color = if (held) padInk else accent, fontWeight = FontWeight.Black,
                fontSize = fontSize, lineHeight = fontSize, maxLines = 1)
        }
    }
}

private val directions = arrayOf(TouchControl.Up, TouchControl.Right, TouchControl.Down, TouchControl.Left)

@Composable
internal fun DsDpad(modifier: Modifier, alpha: Float, cap: Dp, step: Dp, hit: Dp, button: (TouchControl, Boolean) -> Unit) {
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
        directions.forEach { key ->
            if ((held xor mask) and key.dsKey != 0) button(key, mask and key.dsKey != 0)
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
        directions.forEachIndexed { index, key ->
            rotate(index * 90f) {
                val y = mid - step.toPx()
                val ink = if (held and key.dsKey == 0) Color.White else Teal.darkBright
                val tip = Offset(mid, y - arm * .22f)
                drawLine(ink, Offset(mid - arm * .36f, y + arm * .14f), tip, 2.dp.toPx(), StrokeCap.Round)
                drawLine(ink, tip, Offset(mid + arm * .36f, y + arm * .14f), 2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}
