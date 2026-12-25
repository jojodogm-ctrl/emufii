package eu.emufii.app.ui.screens.settings

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.library.Console
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.rememberElastic
import eu.emufii.app.ui.screens.library.BLOCKED_ALPHA
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.library.CycleValue
import eu.emufii.app.ui.screens.library.MenuEntry
import eu.emufii.app.ui.screens.library.PopupTokens
import eu.emufii.app.ui.screens.library.errorTone
import eu.emufii.app.ui.screens.library.wellInk
import androidx.compose.foundation.clickable
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.WarnType
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import kotlinx.coroutines.flow.collectLatest

/** What the focused line says beyond itself: shown beside the plate, or on the top screen with the panel on. */
class RowInfo(
    val title: String,
    val value: String?,
    val body: String?,
    val preview: (@Composable () -> Unit)? = null,
    val glyph: SettingGlyph? = null,
    val tone: RowTone = RowTone.NORMAL,
    val steps: List<RowStep> = emptyList(),
    val options: List<String> = emptyList(),
    val console: Console? = null,
)

/** A step of a setup the player does once: its text, and whether it is done. */
class RowStep(val text: String, val done: Boolean)

@Stable
internal class SettingsFocus {
    var info by mutableStateOf<RowInfo?>(null)
    var face by mutableStateOf(SettingsFace.Home)

    /** The line explained: the cursor's, or the last one a finger used. */
    var line: NavOwner? = null
        private set

    fun show(on: SettingsFace, row: RowInfo, by: NavOwner? = null) {
        face = on
        info = row
        line = by
    }
}

enum class RowTone { NORMAL, GOOD, WARN, DANGER }

/**
 * Where the plate is: its face, and for each face the line that opened the face after it, so B lands back on it.
 * A face opened afresh lands on its first line.
 */
@Stable
internal class SettingsNav {
    var face by mutableStateOf(SettingsFace.Home)
        private set
    var consoleScroll by mutableStateOf(ScrollState(0))
        private set
    private val openedFrom = mutableStateMapOf<SettingsFace, String>()

    private var bankOrigin = SettingsFace.Resources

    fun open(to: SettingsFace, from: String) {
        if (to == SettingsFace.AssetBank) bankOrigin = face
        openedFrom[face] = from
        enter(to)
    }

    private fun enter(to: SettingsFace) {
        openedFrom.remove(to)
        if (to == SettingsFace.Consoles) consoleScroll = ScrollState(0)
        face = to
    }

    fun back(): Boolean {
        face = if (face == SettingsFace.AssetBank) bankOrigin else face.parent ?: return false
        return true
    }

    fun finishPlacement() {
        face = if (bankOrigin == SettingsFace.Scene) SettingsFace.Scene else SettingsFace.AssetBank
    }

    /** LB and RB: the next section in place of this one, Home remembering it. */
    fun step(by: Int) {
        val sections = SettingsFace.sections
        val at = sections.indexOf(face).takeIf { it >= 0 } ?: return
        val to = sections.getOrNull(at + by) ?: return
        openedFrom[SettingsFace.Home] = to.name
        enter(to)
    }

    /** The line just used: if the plate is rebuilt under it (the panel turned on or off), the cursor lands back on it. */
    fun stay(id: String) {
        if (openedFrom[face] != id) openedFrom[face] = id
    }

    fun preferred(on: SettingsFace, id: String, first: Boolean): Boolean = openedFrom[on]?.let { it == id } ?: first
}

/** The face a line is composed in, and whether that face is the live one rather than the one leaving. */
internal class LineScope(
    val face: SettingsFace,
    val live: Boolean,
    val nav: SettingsNav,
    val focus: SettingsFocus,
    val scroll: ScrollState? = null,
    val reach: FaceReach = FaceReach(),
)

/** Where each stop of a scrolled face sits in its content: the topmost brings the face back to 0, the lowest to its end. */
internal class FaceReach {
    var content: LayoutCoordinates? = null
    val tops = HashMap<String, LayoutCoordinates>()

    private fun at(line: LayoutCoordinates): Float? {
        val box = content?.takeIf { it.isAttached && line.isAttached } ?: return null
        return box.localPositionOf(line, Offset.Zero).y
    }

    private fun all(): List<Float> = tops.values.mapNotNull { at(it) }

    fun first(id: String): Boolean = tops[id]?.let { at(it) }?.let { mine -> all().all { it >= mine } } ?: false
    fun last(id: String): Boolean = tops[id]?.let { at(it) }?.let { mine -> all().all { it <= mine } } ?: false

    /** From the stop above [id] to the one below, in [id]'s own pixels; its own bounds when it has no neighbour. */
    fun around(id: String, height: Float): Pair<Float, Float> {
        val mine = tops[id]?.let { at(it) } ?: return 0f to height
        var top = 0f
        var bottom = height
        var above = Float.NEGATIVE_INFINITY
        var below = Float.POSITIVE_INFINITY
        for ((other, line) in tops) {
            if (other == id) continue
            val y = at(line)?.minus(mine) ?: continue
            if (y < 0f && y > above) {
                above = y
                top = y
            } else if (y > 0f && y < below) {
                below = y
                bottom = y + line.size.height
            }
        }
        return top to bottom
    }
}

/**
 * Brings a stop of a scrolled face into view with room for its ring, the face's head with the first, its foot with the
 * last. Its neighbours come in with it: the ring is cut where its stop leaves the plate, and a line reached while the
 * scroll was still bringing it in lost its lower edge until the scroll settled.
 */
internal suspend fun LineScope.reveal(id: String, bring: BringIntoViewRequester, width: Int, height: Int, margin: Float) {
    val scroll = scroll
    when {
        scroll != null && reach.first(id) -> scroll.animateScrollTo(0)
        scroll != null && reach.last(id) -> scroll.animateScrollTo(scroll.maxValue)
        else -> {
            val (top, bottom) = reach.around(id, height.toFloat())
            val viewport = scroll?.viewportSize?.takeIf { it > 0 }?.toFloat() ?: Float.POSITIVE_INFINITY
            val row = minOf(height.toFloat(), viewport)
            val room = (viewport - row) / 2f
            bring.bringIntoView(Rect(0f, maxOf(top - margin, -room), width.toFloat(), minOf(bottom + margin, row + room)))
        }
    }
}

internal val LocalLines = staticCompositionLocalOf<LineScope?> { null }

/** A line holds the cursor itself: Left and Right turn its value when it has one, A runs it, on either screen. */
internal class LineOwner : NavOwner() {
    var turn: ((Int) -> Unit)? = null
    var onActivate: () -> Unit = {}
    override fun move(dir: NavDir): Boolean {
        val turn = turn ?: return false
        return when (dir) {
            NavDir.Left -> { turn(-1); true }
            NavDir.Right -> { turn(1); true }
            else -> false
        }
    }
    // Ringed only while it holds the cursor: under the finger the navigator rests on the first list it finds, and a
    // line is not a list.
    override val rests: Boolean get() = false
    override fun origin(): Rect? = containerBounds()
    override fun activate(): Boolean {
        onActivate()
        return true
    }
}

/**
 * One line of the settings plate, in the game card's family: a 28 dp disc holding the glyph, the label, then a value,
 * a switch or a value Left and Right turn, all changing in place. [opens] makes A open that face; [blocked] dims the
 * line without changing its height and takes it out of the cursor's way.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SettingLine(
    id: String,
    label: String,
    glyph: SettingGlyph,
    onClick: (() -> Unit)? = null,
    sub: String? = null,
    value: String? = null,
    tone: RowTone = RowTone.NORMAL,
    opens: SettingsFace? = null,
    chevron: Boolean = opens != null,
    first: Boolean = false,
    blocked: Boolean = false,
    toggle: Boolean? = null,
    cycle: CardCycle? = null,
    progress: Float? = null,
    leading: (@Composable () -> Unit)? = null,
    body: String? = null,
    steps: List<RowStep> = emptyList(),
    options: List<String> = emptyList(),
    preview: (@Composable () -> Unit)? = null,
    showBody: Boolean = false,
    console: Console? = null,
    tile: (@Composable () -> Unit)? = null,
) {
    val lines = LocalLines.current ?: return
    val enabled = lines.live && !blocked
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    val ink = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val danger = tone == RowTone.DANGER
    val red = errorTone()
    val run: () -> Unit = when {
        opens != null -> ({ lines.nav.open(opens, id) })
        onClick != null -> onClick
        cycle != null -> ({ cycle.turn(1) })
        else -> ({})
    }
    val stateWord = when (toggle) {
        true -> androidx.compose.ui.res.stringResource(eu.emufii.app.R.string.settings_state_on)
        false -> androidx.compose.ui.res.stringResource(eu.emufii.app.R.string.settings_state_off)
        null -> null
    }
    val info = RowInfo(label, cycle?.value ?: value ?: stateWord, listOfNotNull(sub, body).joinToString("\n").ifEmpty { null }, preview, glyph, tone, steps, options, console)
    val latest by rememberUpdatedState(info)
    val owner = remember { LineOwner() }
    val act: () -> Unit = {
        if (opens == null) {
            lines.nav.stay(id)
            lines.focus.show(lines.face, latest, owner)
        }
        run()
    }
    owner.turn = cycle?.turn
    owner.onActivate = act
    val bring = remember { BringIntoViewRequester() }
    var height by remember { mutableIntStateOf(0) }
    var width by remember { mutableIntStateOf(0) }
    val margin = with(LocalDensity.current) { BRING_MARGIN.toPx() }
    // On the rear panel the cursor is virtual: no focus event reaches the line, the owner's flag does.
    LaunchedEffect(owner, lines.live) {
        if (!lines.live) return@LaunchedEffect
        snapshotFlow { owner.focused }.collectLatest { on ->
            if (!on) return@collectLatest
            lines.focus.show(lines.face, latest, owner)
            lines.reveal(id, bring, width, height, margin)
        }
    }
    DisposableEffect(blocked) {
        if (blocked) lines.reach.tops.remove(id)
        onDispose { lines.reach.tops.remove(id) }
    }
    LaunchedEffect(info.value, toggle, tone, sub, label) {
        if (lines.live && lines.focus.line === owner) lines.focus.show(lines.face, info, owner)
    }

    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val sink by animateFloatAsState(if (pressed) 1f else 0f, Motion.press(), label = "line-press")
    val glyphInk = when {
        blocked -> secondary.copy(alpha = 0.55f)
        danger -> red
        opens != null || onClick != null && toggle == null && cycle == null -> accentUi()
        else -> ink.copy(alpha = 0.8f)
    }
    val labelInk = when {
        blocked -> ink.copy(alpha = BLOCKED_ALPHA)
        danger -> red
        else -> ink
    }
    val stop = if (blocked) Modifier else Modifier
        .graphicsLayer {
            val s = 1f - PRESS_DROP * sink
            scaleX = s
            scaleY = s
        }
        .navTarget(owner = owner, preferred = lines.nav.preferred(lines.face, id, first), enabled = enabled, shape = shape, ringMax = 4.dp,
            focusIndicator = if (lines.face.consoleMenu) consoleCursor(shape) else null)
        .clip(shape)
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = if (toggle != null) Role.Switch else Role.Button) {
            if (toggle != null) Sfx.toggle() else Sfx.click()
            act()
        }
    val frame = Modifier
            .fillMaxWidth()
            .heightIn(min = LINE_HEIGHT)
            .onSizeChanged { height = it.height; width = it.width }
            .onGloballyPositioned { if (!blocked) lines.reach.tops[id] = it }
            .bringIntoViewRequester(bring)
            .then(stop)
            .then(if (danger) Modifier else Modifier.background(wellInk(), shape))
    if (tile != null) {
        Column(frame.padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            tile()
            Text(label, fontSize = 11.sp, lineHeight = 14.sp, color = labelInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    Row(
        frame.padding(horizontal = 8.dp, vertical = if (showBody) 8.dp else if (sub != null || progress != null) 5.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(ink.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
            if (leading != null) leading() else Canvas(Modifier.size(16.dp)) { drawSettingGlyph(glyph, glyphInk) }
        }
        Column(Modifier.weight(1f)) {
            // One screen gives the plate half the width: a long label takes a second line inside the line's height.
            Text(
                label,
                fontSize = 14.5.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Bold,
                color = labelInk,
                maxLines = if (sub == null || lines.face.consoleMenu) 2 else 1,
                overflow = TextOverflow.Ellipsis
            )
            if (sub != null) Text(
                sub, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, color = secondary,
                maxLines = if (lines.face.consoleMenu) 2 else 1, overflow = TextOverflow.Ellipsis,
            )
            if (showBody) {
                value?.let {
                    Text(it, fontSize = 12.sp, lineHeight = 16.sp, color = secondary, fontWeight = FontWeight.SemiBold)
                }
                body?.let {
                    Text(it, fontSize = 12.sp, lineHeight = 16.sp, color = secondary, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        if (value != null && cycle == null && !showBody) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (chevron) "$value  ›" else value,
                    fontSize = 13.sp,
                    fontWeight = if (tone == RowTone.NORMAL) FontWeight.SemiBold else FontWeight.ExtraBold,
                    color = toneInk(tone, secondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.valueWidth()
                )
                if (progress != null) {
                    Box(Modifier.width(110.dp).height(3.dp).clip(PillShape).background(ink.copy(alpha = 0.12f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).clip(PillShape).background(accentUi()))
                    }
                }
            }
        } else if (chevron && cycle == null && toggle == null) {
            Text("›", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = secondary)
        }
        if (toggle != null) LineToggle(toggle, if (blocked) Modifier.alpha(BLOCKED_ALPHA) else Modifier)
        if (cycle != null) {
            CycleValue(
                MenuEntry(label = label, glyph = { drawSettingGlyph(glyph, it) }, onClick = act, value = cycle.value, step = cycle.step, steps = cycle.steps, values = cycle.values),
                { step ->
                    lines.focus.show(lines.face, latest, owner)
                    cycle.turn(step)
                },
                enabled = !blocked
            )
        }
    }
}

/** A fact to read on the plate, never a stop. */
@Composable
internal fun FactLine(label: String, value: String, glyph: SettingGlyph, sub: String? = null) {
    val ink = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().heightIn(min = FACT_HEIGHT).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(15.dp)) { drawSettingGlyph(glyph, secondary) }
        }
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, fontSize = 11.5.sp, color = secondary.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(value, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.valueWidth())
    }
}

@Composable
internal fun Caption(label: String) {
    Text(
        label.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 0.9.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        modifier = Modifier.padding(start = 6.dp, top = 3.dp)
    )
}

@Composable
internal fun Rule() {
    Box(Modifier.padding(horizontal = 6.dp, vertical = 3.dp).fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)))
}

/** A sentence on the plate itself: what a face is about to do, or why it cannot. */
@Composable
internal fun PlateNote(text: String, warn: Boolean = false) {
    Text(
        text,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (warn) toneInk(RowTone.WARN, MaterialTheme.colorScheme.onSurfaceVariant) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

/** The game card's switch, its thumb stretching toward where it goes. */
@Composable
internal fun LineToggle(on: Boolean, modifier: Modifier = Modifier) {
    val track by animateColorAsState(if (on) accentUi() else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f), Motion.tint(), label = "line-toggle")
    val knob = rememberElastic(if (on) 16.dp else 2.dp, 16.dp)
    val density = LocalDensity.current
    Box(modifier.size(width = 34.dp, height = 20.dp).clip(CircleShape).background(track), contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier
                .offset { IntOffset(with(density) { knob.start.roundToPx() }, 0) }
                .size(width = knob.length, height = 16.dp)
                .clip(CircleShape)
                .background(if (on) onAccentUi() else Color.White)
        )
    }
}

@Composable
internal fun toneInk(tone: RowTone, normal: Color): Color = when (tone) {
    RowTone.NORMAL -> normal
    RowTone.GOOD -> accentUi()
    RowTone.WARN -> WARN_INK
    RowTone.DANGER -> errorTone()
}

internal fun DrawScope.drawSettingGlyph(glyph: SettingGlyph, color: Color, stroke: Float = 2.1f) {
    val unit = size.minDimension / 24f
    scale(unit, unit, pivot = Offset.Zero) {
        if (glyph.filled) drawPath(glyph.path, color = color)
        else drawPath(glyph.path, color = color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** At most [VALUE_WIDTH], and never more than half of what the row has left: a folder's path does not crush the label. */
private fun Modifier.valueWidth(): Modifier = layout { measurable, constraints ->
    val max = minOf(VALUE_WIDTH.roundToPx(), constraints.maxWidth / 2).coerceAtLeast(constraints.minWidth)
    val placeable = measurable.measure(constraints.copy(maxWidth = max))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

internal val WARN_INK: Color
    @Composable get() = if (LocalEmufiiDarkTheme.current) themeColor("settings.warn-ink", 0xFFF2B65C) else WarnType
private val LINE_HEIGHT = 38.dp
private val FACT_HEIGHT = 32.dp
private val VALUE_WIDTH = 190.dp
// Over the ring's band and the plate's 14 dp edge fade, so a line brought in is never drawn under the fade.
internal val BRING_MARGIN = 26.dp
private const val PRESS_DROP = 0.03f
