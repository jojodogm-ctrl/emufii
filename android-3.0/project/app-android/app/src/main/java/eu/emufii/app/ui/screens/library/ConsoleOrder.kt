package eu.emufii.app.ui.screens.library

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import eu.emufii.app.ui.components.scrollFade
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.Beat
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.GlassPane
import eu.emufii.app.ui.OverAll
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.dual.DualOverlay
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.nav.LocalNavLayer
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.NavPanelOf
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.ShadowTone
import eu.emufii.app.ui.theme.accentUi
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** LB and RB together: the console tabs' order, as a card grown out of the strip they stand in. */
internal object ConsoleOrder {
    var open by mutableStateOf(false)
        private set

    /** The strip's bounds in its own window's root: the top screen's alone, the panel's shelves with two screens. */
    internal var strip: Rect? = null

    fun show() {
        if (open) return
        open = true
        Sfx.pop()
    }

    fun close() {
        if (!open) return
        open = false
        Sfx.click()
    }
}

/**
 * The tabs as a pile, first at the top, each a line with a fan of its covers: All games and the favourites move as
 * the consoles do. Up and Down choose one; A takes it up, Up and Down then carry it through the pile, and A or B
 * sets it down. Every step is the strip's order at once: it slides behind the card as the pile does. Y puts the
 * tabs' own order back.
 */
@Composable
internal fun ConsoleOrderHost(
    tabs: List<TabEntry>,
    current: LibraryTab,
    games: List<Rom>,
    favoritesRevision: Int,
    onOrder: (List<LibraryTab>) -> Unit,
    onReset: () -> Unit,
) {
    val open = ConsoleOrder.open
    var shown by remember { mutableFloatStateOf(0f) }
    if (!open && shown == 0f) return
    // Taken as the card opens, on the tab the strip has open: the pile is this card's own from then on, only sent
    // out. Filled on the first frame, it grows with its lines already in it.
    val owner = remember {
        OrderOwner().apply {
            order.addAll(tabs.map { it.tab })
            selected = order.indexOf(current).coerceAtLeast(0)
        }
    }
    val covers = remember(games, favoritesRevision) {
        val (favorites, others) = games.partition(eu.emufii.app.library.GameOverrides::isFavorite)
        val byConsole = mutableMapOf<LibraryTab, MutableList<Rom>>()
        for (group in listOf(favorites, others)) {
            for (rom in group.sortedBy { it.sortName }) {
                val fan = byConsole.getOrPut(LibraryTab(rom.console)) { mutableListOf() }
                if (fan.size < 3) fan.add(rom)
            }
        }
        byConsole
    }
    val counts = remember(tabs) { tabs.associate { it.tab to it } }
    LaunchedEffect(open) { if (!open) owner.grabbed = false }
    owner.onOrder = onOrder
    owner.revealed = open && shown >= RING_AT
    val dual = dualScreen()
    val reset = {
        val back = owner.order.sortedBy { it.rankIn(emptyList()) }
        if (back != owner.order.toList()) {
            val at = owner.order.getOrNull(owner.selected)
            owner.order.clear()
            owner.order.addAll(back)
            owner.selected = at?.let(back::indexOf)?.coerceAtLeast(0) ?: 0
            owner.contentMoved()
        }
        owner.grabbed = false
        Sfx.toggle()
        onReset()
    }
    val card: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().tap(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = open) { ConsoleOrder.close() })
            val strip = ConsoleOrder.strip
            GrowCard(
                open = open,
                anchor = strip,
                edge = Color.Transparent,
                onProgress = { shown = it },
                modifier = Modifier
                    .stripPlace()
                    .width(CARD_WIDTH)
                    .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
            ) { OrderFace(owner, open, covers, counts) }
        }
    }
    // The layer lasts until the card has folded: popped at once, the page's ring grew in over the card going out.
    NavLayer(onBack = { ConsoleOrder.close() }, active = open || shown > 0f) {
        NavShortcut(NavKey.Shoulders, enabled = open, priority = 3) { ConsoleOrder.close() }
        NavShortcut(NavKey.Y, enabled = open, priority = 3) { reset() }
        val locals = androidx.compose.runtime.currentCompositionLocalContext
        if (!dual) OverAll {
            androidx.compose.runtime.CompositionLocalProvider(locals) {
                GlassPane {
                    Box(Modifier.fillMaxSize()) {
                        Veil { shown }
                        card()
                    }
                }
            }
        } else {
            val home = LocalNavLayer.current
            DualOverlay {
                NavPanelOf(home) {
                    Box(Modifier.fillMaxSize()) {
                        Veil { shown }
                        card()
                    }
                }
            }
        }
    }
}

@Composable
private fun Veil(shown: () -> Float) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = (shown() * 1.2f).coerceIn(0f, 1f) }
            .background(PopupTokens.veilInk.copy(alpha = PopupTokens.VEIL))
    )
}

/**
 * Centred on the screen, a gap under the strip or over it, on the side with more room; never past the screen's edges.
 * With the strip near the middle neither side held the pile, and squeezed over it the card showed one line: then it
 * stands centred on the whole screen, over the strip.
 */
private fun Modifier.stripPlace(): Modifier = layout { measurable, constraints ->
    val edge = EDGE.roundToPx()
    val gap = GAP.roundToPx()
    val strip = ConsoleOrder.strip
    val under = strip?.let { constraints.maxHeight - it.bottom.roundToInt() - gap - edge } ?: 0
    val over = strip?.let { it.top.roundToInt() - gap - edge } ?: 0
    val side = when {
        strip == null || maxOf(under, over) < constraints.maxHeight * SIDE_SHARE -> 0
        under >= over -> 1
        else -> -1
    }
    val room = when (side) {
        1 -> under
        -1 -> over
        else -> constraints.maxHeight - edge * 2
    }.coerceAtLeast(0)
    val placeable = measurable.measure(
        constraints.copy(minWidth = 0, minHeight = 0, maxWidth = (constraints.maxWidth - edge * 2).coerceAtLeast(0), maxHeight = room)
    )
    layout(constraints.maxWidth, constraints.maxHeight) {
        val x = (constraints.maxWidth - placeable.width) / 2
        val y = when (side) {
            1 -> strip!!.bottom.roundToInt() + gap
            -1 -> strip!!.top.roundToInt() - gap - placeable.height
            else -> (constraints.maxHeight - placeable.height) / 2
        }
        placeable.place(
            x.coerceIn(edge, (constraints.maxWidth - placeable.width - edge).coerceAtLeast(edge)),
            y.coerceIn(edge, (constraints.maxHeight - placeable.height - edge).coerceAtLeast(edge)),
        )
    }
}

/** Below this share of the screen, the room beside the strip is too short for the pile. */
private const val SIDE_SHARE = 0.55f

@Composable
private fun ColumnScope.OrderFace(owner: OrderOwner, live: Boolean, covers: Map<LibraryTab, List<Rom>>, counts: Map<LibraryTab, TabEntry>) {
    PopupHeader(
        stringResource(R.string.console_order_title),
        stringResource(R.string.console_order_subtitle, owner.order.count { it.console != null }),
        Modifier.padding(start = 4.dp, top = 2.dp, bottom = 6.dp)
    )
    Pile(owner, live, covers, counts, Modifier.weight(1f, fill = false))
    Spacer(Modifier.height(6.dp))
    // Folding away, the card keeps the keys it showed.
    val grabbed = remember { booleanArrayOf(false) }
    if (live) grabbed[0] = owner.grabbed
    if (grabbed[0]) PopupFooter(
        "▲ ▼" to stringResource(R.string.console_order_hint_slide),
        "A" to stringResource(R.string.console_order_hint_drop),
    ) else PopupFooter(
        "A" to stringResource(R.string.console_order_hint_grab),
        "Y" to stringResource(R.string.console_order_hint_reset),
        "B" to stringResource(R.string.panel_hint_close),
    )
}

@Composable
private fun Pile(owner: OrderOwner, live: Boolean, covers: Map<LibraryTab, List<Rom>>, counts: Map<LibraryTab, TabEntry>, modifier: Modifier) {
    val scroll = rememberScrollState()
    val moving = rememberAnimationsEnabled()
    val lines = remember { HashMap<LibraryTab, Rect>() }
    // The chosen line kept in view, with most of the next one's room on its side when there is more that way.
    LaunchedEffect(owner.selected, owner.order.toList()) {
        val r = owner.order.getOrNull(owner.selected)?.let(lines::get) ?: return@LaunchedEffect
        val viewport = scroll.viewportSize
        if (viewport <= 0) return@LaunchedEffect
        val room = r.height * 0.8f
        val to = when {
            r.top - room < scroll.value -> r.top - room
            r.bottom + room > scroll.value + viewport -> r.bottom + room - viewport
            else -> return@LaunchedEffect
        }
        val at = to.roundToInt().coerceIn(0, scroll.maxValue)
        if (moving) scroll.animateScrollTo(at, tween(Beat.INDICATOR, easing = Ease.Rail)) else scroll.scrollTo(at)
    }
    Box(
        modifier
            .fillMaxWidth()
            .navTarget(owner = owner, preferred = true, enabled = live, shape = RoundedCornerShape(LINE_CORNER), ringWidth = 4.dp, ringMax = 7.dp)
            // Out into the card's margin: the layer below cuts what it draws at its edges, a lifted line's shadow with it.
            .layout { measurable, constraints ->
                val out = PILE_BLEED.roundToPx()
                val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + out * 2, maxWidth = constraints.maxWidth + out * 2))
                layout(placeable.width - out * 2, placeable.height) { placeable.place(-out, 0) }
            }
            // The pile fades out at an end it goes on past.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (scroll.maxValue == 0) return@drawWithContent
                val fade = 22.dp.toPx() / size.height
                val top = if (scroll.value > 0) 0f else 1f
                val bottom = if (scroll.value < scroll.maxValue) 0f else 1f
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = top), fade to Color.Black,
                        1f - fade to Color.Black, 1f to Color.Black.copy(alpha = bottom)
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
    ) {
        Column(
            // Room round the lines for a taken-up one to rise and grow without being cut; its shadow falls below it, so
            // the last line needs the most.
            Modifier.scrollFade(scroll).verticalScroll(scroll).padding(start = HELD_ROOM + PILE_BLEED, end = HELD_ROOM + PILE_BLEED, top = 8.dp, bottom = HELD_SHADOW * 3),
            verticalArrangement = Arrangement.spacedBy(LINE_GAP),
        ) {
            owner.order.forEachIndexed { i, tab ->
                val entry = counts[tab] ?: return@forEachIndexed
                key(tab) {
                    OrderLine(
                        entry = entry,
                        index = i,
                        owner = owner,
                        covers = covers[tab].orEmpty(),
                        modifier = Modifier.onGloballyPositioned { lines[tab] = it.boundsInParent() },
                    )
                }
            }
        }
    }
}

@Composable
private fun OrderLine(entry: TabEntry, index: Int, owner: OrderOwner, covers: List<Rom>, modifier: Modifier) {
    val on = owner.selected == index
    val held = on && owner.grabbed
    val accent = accentUi()
    val ink = MaterialTheme.colorScheme.onSurface
    val plate = plateInk()
    val well = wellInk(onGlass = false)
    val lift by animateFloatAsState(if (held) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 420f), label = "order-lift")
    // Opaque, every one: a see-through fill let the lifted line's own shadow show through it.
    val fill by animateColorAsState(
        when {
            held -> plate
            on && owner.focused -> lerp(well, ink, 0.05f)
            else -> well
        },
        tween(160),
        label = "order-fill",
    )
    val mark by animateColorAsState(if (held) accent else ink.copy(alpha = 0.34f), tween(160), label = "order-mark")
    Row(
        modifier
            // Over the others while it is up or still settling: the column draws top to bottom, and carried upwards it
            // went under the line it changed places with.
            .zIndex(if (held || lift > 0f) 1f else 0f)
            .slideOnReorder(owner, vertical = true)
            .graphicsLayer {
                val s = 1f + HELD_SCALE * lift
                scaleX = s
                scaleY = s
                shadowElevation = HELD_SHADOW.toPx() * lift
                ambientShadowColor = ShadowTone.ambient
                spotShadowColor = ShadowTone.spot
                shape = RoundedCornerShape(LINE_CORNER)
                clip = false
            }
            .navItem(owner, index)
            .fillMaxWidth()
            .height(LINE_HEIGHT)
            .background(fill, RoundedCornerShape(LINE_CORNER))
            .focusProperties { canFocus = false }
            .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button) { owner.touch(index) }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Grip(mark)
        Text(
            (index + 1).toString(),
            fontSize = 14.sp,
            fontWeight = FontWeight.Black,
            color = mark,
            maxLines = 1,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier.width(RANK_WIDTH).padding(start = 10.dp)
        )
        if (entry.tab.console != null) Fan(covers, Modifier.padding(start = 6.dp, end = 12.dp))
        else TabIcon(entry.tab.favorites, ink, Modifier.padding(start = 6.dp, end = 12.dp))
        Text(
            entry.label(),
            fontSize = 15.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            pluralStringResource(R.plurals.console_order_games, entry.count, entry.count),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = ink.copy(alpha = 0.42f),
            maxLines = 1,
        )
    }
}

/** Six dots: the line can be taken up. */
@Composable
private fun Grip(ink: Color) {
    Canvas(Modifier.size(GRIP_WIDTH, 16.dp)) {
        val r = 1.6.dp.toPx()
        val dx = size.width - r * 2
        val dy = (size.height - r * 2) / 2f
        for (row in 0..2) for (col in 0..1) drawCircle(ink, r, Offset(r + col * dx, r + row * dy))
    }
}

/** All games and the favourites are no console: their mark alone, on the line, in the fan's place. */
@Composable
private fun TabIcon(favorites: Boolean, ink: Color, modifier: Modifier) {
    Box(modifier.size(FAN_WIDTH, COVER_HEIGHT + 4.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(ICON_SIZE)) {
            val mark = ink.copy(alpha = 0.78f)
            if (favorites) {
                val c = center
                val outer = size.minDimension * 0.5f
                val inner = outer * 0.47f
                val star = androidx.compose.ui.graphics.Path()
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) outer else inner
                    val a = Math.toRadians(-90.0 + i * 36.0)
                    val x = c.x + r * kotlin.math.cos(a).toFloat()
                    val y = c.y + r * kotlin.math.sin(a).toFloat() + outer * 0.09f
                    if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
                }
                star.close()
                drawPath(star, mark)
                drawPath(star, mark, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx(), join = androidx.compose.ui.graphics.StrokeJoin.Round))
            } else {
                val gap = size.minDimension * 0.14f
                val cell = (size.minDimension - gap) / 2f
                for (row in 0..1) for (col in 0..1) drawRoundRect(
                    mark,
                    topLeft = Offset(col * (cell + gap), row * (cell + gap)),
                    size = androidx.compose.ui.geometry.Size(cell, cell),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(cell * 0.3f),
                )
            }
        }
    }
}

/** Up to three of the console's covers, fanned: the console told by its games, the colour coming from them. */
@Composable
private fun Fan(covers: List<Rom>, modifier: Modifier) {
    Box(modifier.size(FAN_WIDTH, COVER_HEIGHT + 4.dp), contentAlignment = Alignment.CenterStart) {
        val shown = covers.take(3)
        val tilts = when (shown.size) {
            1 -> listOf(0f)
            2 -> listOf(-5f, 4f)
            else -> listOf(-7f, 0f, 7f)
        }
        val step = (FAN_WIDTH - COVER_WIDTH) / 2
        shown.forEachIndexed { i, rom ->
            val x = if (shown.size == 1) step else step * i
            CoverArt(
                rom,
                Modifier
                    .offset(x = x)
                    .graphicsLayer {
                        rotationZ = tilts[i]
                        shadowElevation = 2.dp.toPx()
                        ambientShadowColor = ShadowTone.ambient
                        spotShadowColor = ShadowTone.spot
                        shape = RoundedCornerShape(4.dp)
                        clip = false
                    }
                    .size(COVER_WIDTH, COVER_HEIGHT),
                shape = RoundedCornerShape(4.dp),
                initialsSize = 8.sp,
            )
        }
    }
}

/**
 * A tab, a chip or a line that changed place glides from where it stood to where it now is, on the indicator's own
 * beat, so that the strip's dot and the tab it marks arrive together. The offset is taken in the same placement
 * pass that moved it: applied a frame later, it was first drawn once at its new place, then sent back and slid.
 */
@Composable
internal fun Modifier.slideOnReorder(owner: NavOwner? = null, vertical: Boolean = false): Modifier {
    val moving = rememberAnimationsEnabled()
    val scope = rememberCoroutineScope()
    val target = remember { floatArrayOf(Float.NaN) }
    val drawn = remember { arrayOfNulls<Animatable<Float, AnimationVector1D>>(1) }
    return this
        // Called before the offset below is placed, in the same pass.
        .onPlaced { target[0] = it.positionInParent().let { p -> if (vertical) p.y else p.x } }
        .offset {
            val to = target[0]
            if (to.isNaN()) return@offset IntOffset.Zero
            val anim = drawn[0] ?: Animatable(to).also { drawn[0] = it }
            if (anim.targetValue != to) scope.launch {
                if (moving) anim.animateTo(to, tween(Beat.INDICATOR, easing = Ease.Rail)) { owner?.contentMoved() } else anim.snapTo(to)
            }
            val d = (anim.value - to).roundToInt()
            if (vertical) IntOffset(0, d) else IntOffset(d, 0)
        }
}

private class OrderOwner : NavOwner() {
    val order = mutableStateListOf<LibraryTab>()
    var selected by mutableIntStateOf(0)
    var grabbed by mutableStateOf(false)
    var revealed by mutableStateOf(false)
    var onOrder: (List<LibraryTab>) -> Unit = {}

    override fun move(dir: NavDir): Boolean {
        val step = when (dir) {
            NavDir.Up -> -1
            NavDir.Down -> 1
            else -> return false
        }
        val to = selected + step
        if (to !in order.indices) return false
        if (grabbed) carry(to) else selected = to
        contentMoved()
        return true
    }

    /** The taken-up tab to [to], the others closing up behind it, and the strip told at once. */
    private fun carry(to: Int) {
        val tab = order.removeAt(selected)
        order.add(to, tab)
        selected = to
        onOrder(order.toList())
    }

    override fun activate(): Boolean {
        if (order.isEmpty()) return false
        grabbed = !grabbed
        if (grabbed) Sfx.pop() else Sfx.cardSeat()
        contentMoved()
        return true
    }

    /** B sets a taken-up console down where it is, before it closes the card. */
    override fun back(): Boolean {
        if (!grabbed) return false
        grabbed = false
        Sfx.cardSeat()
        contentMoved()
        return true
    }

    /** By the finger: a first tap takes the console up, a tap on another line carries it there and sets it down. */
    fun touch(index: Int) {
        if (!grabbed) {
            selected = index
            grabbed = true
            Sfx.pop()
        } else {
            if (index != selected) carry(index)
            grabbed = false
            Sfx.cardSeat()
        }
        contentMoved()
    }

    override fun origin(): Rect? = if (revealed) itemRect(selected) else null
    // Carried, the line is the stop, not its rank: keyed on the rank, each step read as a move to another line and left a
    // second ring fading where the line had been.
    override val cursorKey: Any? get() = if (!revealed) null else if (grabbed) order.getOrNull(selected) else selected
}

private val CARD_WIDTH = 440.dp
private val EDGE = 12.dp
private val GAP = 10.dp
private val LINE_HEIGHT = 50.dp
private val LINE_GAP = 6.dp
private val LINE_CORNER = 13.dp
private val GRIP_WIDTH = 8.dp
private val RANK_WIDTH = 30.dp
private val COVER_WIDTH = 24.dp
private val COVER_HEIGHT = 33.dp
private val FAN_WIDTH = 50.dp
private val ICON_SIZE = 20.dp
private val HELD_ROOM = 8.dp
// GrowCard's side padding: past it, the card's plate cuts.
private val PILE_BLEED = 12.dp
private val HELD_SHADOW = 12.dp
private const val HELD_SCALE = 0.03f
