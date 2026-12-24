package eu.emufii.app.ui.notify

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.sky.LocalShellNavigation
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.NavStyle
import eu.emufii.app.ui.sky.STATUS_BOX_EDGE
import eu.emufii.app.ui.sky.StatusSpot
import eu.emufii.app.ui.sky.barFootprint
import eu.emufii.app.ui.sky.railFootprint
import eu.emufii.app.ui.sky.railMargin
import eu.emufii.app.ui.sky.safePadding
import eu.emufii.app.ui.sky.statusBoxFoot
import eu.emufii.app.ui.sky.statusBoxTop
import eu.emufii.app.ui.theme.NoticeCorner
import eu.emufii.app.ui.theme.ThemeRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private class Slot(val entry: Notices.Entry) {
    /** 1 past the screen's side edge, 0 at rest; the spring takes it a little past. */
    val out = Animatable(1f)
    val shift = Animatable(0f)
    val bump = Animatable(1f)
    val life = Animatable(1f)
    var height by mutableIntStateOf(0)
    var leaving by mutableStateOf(false)
    /** Out of sight: the others may take its place. */
    var gone by mutableStateOf(false)
    var settled by mutableStateOf(false)
    /** Through the top or bottom edge of its corner instead of the side: kept from the way in to the way out of one move. */
    var upright by mutableStateOf(false)
    var placed = false
    var last: Notice = entry.notice
    private var motion: Job? = null

    /** [room] returns once the plate's place is free: nothing crosses another plate on its way. */
    fun arrive(scope: CoroutineScope, moving: Boolean, upright: Boolean? = null, room: suspend () -> Unit) {
        motion?.cancel()
        leaving = false
        gone = false
        if (upright != null) this.upright = upright
        motion = scope.launch {
            if (moving) {
                room()
                out.animateTo(0f, spring(ENTER_DAMPING, ENTER_STIFFNESS))
            } else out.snapTo(0f)
            settled = true
        }
    }

    fun depart(scope: CoroutineScope, moving: Boolean, upright: Boolean, onGone: (Slot) -> Unit) {
        motion?.cancel()
        leaving = true
        settled = false
        this.upright = upright
        motion = scope.launch {
            if (moving) out.animateTo(1f, tween(LEAVE_MS, easing = LeaveEase)) else out.snapTo(1f)
            gone = true
            onGone(this@Slot)
        }
    }
}

/**
 * The one place notifications show, on the top screen in both modes: its top-right corner, under the notch when the
 * library holds it there. One question at a time, at the head of the stack.
 *
 * A plate slides in from the screen's side edge, whole and opaque, and leaves the same way: only the screen cuts it.
 * One leaves, the others close up or make room, then the new one comes in, so no plate ever crosses another. Its
 * place in the stack is a translation: nothing is laid out again while one moves.
 *
 * A theme may name the corner, and have the plate at the head of the stack come in through that corner's top or
 * bottom edge: only the head, and only while the notch does not stand in that corner, so it still crosses nothing.
 */
@Composable
fun NoticeHost(enabled: Boolean = true) {
    val scope = rememberCoroutineScope()
    val moving by rememberUpdatedState(rememberAnimationsEnabled())
    val slots = remember { mutableStateListOf<Slot>() }
    val wanted = if (!enabled) emptyList() else shownNotices(Notices.entries.toList(), { it.notice.asks }, MAX_SHOWN)
    val wantedIds = wanted.map { it.id }
    val themed = ThemeRegistry.active.layout.notices
    val edge by rememberUpdatedState(themed.vertical && themed.corner?.let { edgeFree(it) } == true)

    LaunchedEffect(wantedIds) {
        val next = ArrayList<Slot>()
        val fresh = ArrayList<Slot>()
        for (entry in wanted) {
            val known = slots.firstOrNull { it.entry === entry }
            val slot = known ?: Slot(entry).also {
                fresh += it
                if (entry.notice.chime) Sfx.alert()
            }
            // One on its way out that is wanted again turns round where it is.
            if (known != null && known.leaving) slot.arrive(scope, moving) {}
            next += slot
        }
        slots.forEachIndexed { i, old ->
            if (next.any { it === old }) return@forEachIndexed
            next.add(i.coerceAtMost(next.size), old)
            if (!old.leaving) old.depart(scope, moving, edge && slots.firstOrNull { !it.gone } === old) { slots.remove(it) }
        }
        for (slot in fresh) {
            val pushes = next.drop(next.indexOf(slot) + 1).any { it !in fresh && !it.leaving }
            slot.arrive(scope, moving, edge && next.firstOrNull { !it.leaving } === slot) {
                snapshotFlow { slots.none { it.leaving && !it.gone } }.first { it }
                if (pushes) delay(ROOM_MS)
            }
        }
        slots.clear()
        slots.addAll(next)
    }

    for (slot in slots) {
        if (slot.leaving || slot.entry.standing || slot.entry.notice.asks) continue
        key(slot.entry.id, slot.entry.stamp) {
            LaunchedEffect(Unit) {
                val hold = slot.entry.notice.hold()
                slot.life.snapTo(1f)
                // Apart from the clock: with the system's animations off the line would end at once, the notice with it.
                if (moving) launch { slot.life.animateTo(0f, tween(hold.toInt(), easing = LinearEasing)) }
                delay(hold)
                Notices.remove(slot.entry)
            }
        }
    }

    if (slots.isEmpty()) return
    val top = themed.corner?.top ?: true
    val atStart = themed.corner?.start == true
    val density = LocalDensity.current
    val anchorPx = with(density) {
        when {
            atStart -> if (top) StatusSpot.topPadding ?: railMargin() else startBottom()
            top -> cornerTop()
            else -> cornerBottom()
        }.toPx()
    }
    val anchor = remember { Animatable(anchorPx) }
    // The notch leaving the corner, or coming back: the stack glides to its new place.
    LaunchedEffect(anchorPx) {
        if (moving) anchor.animateTo(anchorPx, spring(1f, CLOSE_STIFFNESS)) else anchor.snapTo(anchorPx)
    }

    val gap = with(density) { STACK_GAP.roundToPx() }
    val targets = stackOffsets(slots.map { it.height }, slots.map { !it.gone }, gap)
    val leaving = slots.any { it.leaving && !it.gone }
    slots.forEachIndexed { i, slot ->
        key(slot) {
            val target = targets[i].toFloat()
            LaunchedEffect(target, slot.height > 0, slot.leaving, leaving) {
                if (slot.height == 0 || slot.leaving) return@LaunchedEffect
                when {
                    !slot.placed || !moving -> slot.shift.snapTo(target)
                    // The place of one still on its way out is not taken.
                    leaving -> return@LaunchedEffect
                    else -> slot.shift.animateTo(target, spring(1f, CLOSE_STIFFNESS))
                }
                slot.placed = true
            }
        }
    }

    val layout = LocalSkyLayout.current
    val inset = if (atStart) startInset() else safePadding().calculateEndPadding(LocalLayoutDirection.current) + STATUS_BOX_EDGE
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = TICKET_WIDTH.coerceAtMost(maxWidth - layout.gutter * 2)
        slots.forEachIndexed { i, slot ->
            key(slot) {
                NoticeSlot(
                    slot = slot,
                    top = top,
                    atStart = atStart,
                    anchor = { anchor.value },
                    inset = inset,
                    busy = { anchor.isRunning },
                    moving = { moving },
                    modifier = Modifier
                        .align(
                            when {
                                atStart -> if (top) Alignment.TopStart else Alignment.BottomStart
                                top -> Alignment.TopEnd
                                else -> Alignment.BottomEnd
                            }
                        )
                        .zIndex(-i.toFloat())
                        .padding(start = if (atStart) inset else 0.dp, end = if (atStart) 0.dp else inset)
                        .width(width),
                )
            }
        }
    }
}

@Composable
private fun notchAbove(): Boolean = !dualScreen() && !StatusSpot.hidden && LocalSkyLayout.current.hasRail

/** Under the notch while it shows top-right on one screen, else at the pages' own margin. */
@Composable
private fun cornerTop(): Dp = if (notchAbove()) statusBoxFoot() + STACK_GAP else StatusSpot.topPadding ?: railMargin()

/** Beside a rail the notch leaves this corner free. */
@Composable
private fun cornerBottom(): Dp =
    if (LocalSkyLayout.current.hasRail && !dualScreen()) railMargin() else statusBoxTop() + STACK_GAP

/** The start side holds no notch: level with the rail's foot, or over the bottom bar. */
@Composable
private fun startBottom(): Dp {
    val layout = LocalSkyLayout.current
    if (layout.hasRail) return railMargin()
    val bar = LocalShellNavigation.current?.isShown == true
    return safePadding().calculateBottomPadding() + if (bar) barFootprint(LocalDensity.current) else STATUS_BOX_EDGE
}

/** Beside the rail while it shows, else at the screen's edge. */
@Composable
private fun startInset(): Dp {
    val layout = LocalSkyLayout.current
    val safe = safePadding().calculateStartPadding(LocalLayoutDirection.current)
    val rail = layout.hasRail && LocalShellNavigation.current?.isShown == true
    return safe + if (rail) railFootprint(if (dualScreen()) layout.nav else NavStyle.RailFolded) else STATUS_BOX_EDGE
}

/**
 * Nothing stands between [corner] and its top or bottom edge: the notch keeps the end side, top beside a rail, bottom
 * without one, and the bottom bar runs under both bottom corners.
 */
@Composable
private fun edgeFree(corner: NoticeCorner): Boolean {
    if (!corner.top && !LocalSkyLayout.current.hasRail && LocalShellNavigation.current?.isShown == true) return false
    if (corner.start || dualScreen() || StatusSpot.hidden) return true
    if (ThemeRegistry.active.layout.blocks["shell.status"]?.hidden == true) return true
    return corner.top != LocalSkyLayout.current.hasRail
}

@Composable
private fun NoticeSlot(
    slot: Slot,
    top: Boolean,
    atStart: Boolean,
    anchor: () -> Float,
    inset: Dp,
    busy: () -> Boolean,
    moving: () -> Boolean,
    modifier: Modifier,
) {
    if (!slot.leaving) slot.last = slot.entry.notice
    val notice = slot.last
    val scope = rememberCoroutineScope()
    val past = with(LocalDensity.current) { (inset + SHADOW_ROOM).toPx() }
    val shadow = with(LocalDensity.current) { SHADOW_ROOM.toPx() }
    val side = (if (LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) -1f else 1f) * (if (atStart) -1f else 1f)
    // The ring waits for a plate that has stopped: it is placed once, where the button then is.
    val hold = remember(slot) { derivedStateOf { !slot.settled || slot.leaving || slot.shift.isRunning || busy() } }
    val since = rememberArmed()
    val armed = { since() && !slot.leaving }
    val timed = !slot.entry.standing && !notice.asks
    val plate = @Composable {
        CompositionLocalProvider(LocalNavHold provides hold) {
            NoticePlate(
                notice = notice,
                armed = armed,
                onDismiss = { Notices.remove(slot.entry) },
                life = if (timed) ({ slot.life.value }) else null,
                moved = { anchor() + slot.shift.value + slot.out.value },
                onReplaced = {
                    // Not under a question: its buttons hold the ring, which would not follow the plate.
                    if (moving() && !notice.asks) scope.launch {
                        slot.bump.snapTo(1f)
                        slot.bump.animateTo(1f, keyframes {
                            durationMillis = BUMP_MS
                            BUMP_SCALE at BUMP_PEAK_MS
                        })
                    }
                },
            )
        }
    }
    Box(
        modifier
            .onSizeChanged { slot.height = it.height }
            .graphicsLayer {
                val rest = anchor() + slot.shift.value
                // Past the edge with its shadow: nothing of it shows before it starts in.
                val y = if (slot.upright) rest - slot.out.value * (rest + size.height + shadow) else rest
                translationY = if (top) y else -y
                translationX = if (slot.upright) 0f else side * slot.out.value * (size.width + past)
                val s = slot.bump.value
                scaleX = s
                scaleY = s
            }
    ) {
        if (notice.asks) {
            NavLayer(onBack = { if (armed()) backOf(notice)?.invoke() }, active = !slot.leaving) { plate() }
        } else plate()
    }
}

private fun backOf(notice: Notice): (() -> Unit)? = notice.onBack ?: notice.actions.firstOrNull { !it.primary }?.run

/** A question takes the pad at once, but a press meant for the page underneath must not answer it. */
@Composable
private fun rememberArmed(): () -> Boolean {
    val since = remember { android.os.SystemClock.uptimeMillis() }
    return { android.os.SystemClock.uptimeMillis() - since >= ARM_MS }
}

private val LeaveEase = CubicBezierEasing(0.4f, 0f, 1f, 1f)
private val STACK_GAP = 8.dp
private val SHADOW_ROOM = 28.dp
private const val MAX_SHOWN = 2
private const val ARM_MS = 450L
private const val ENTER_DAMPING = 0.86f
private const val ENTER_STIFFNESS = 420f
private const val CLOSE_STIFFNESS = 480f
private const val LEAVE_MS = 190
/** The others are most of the way to their new places before the new plate comes in beside them. */
private const val ROOM_MS = 150L
private const val BUMP_MS = 260
private const val BUMP_PEAK_MS = 110
private const val BUMP_SCALE = 1.035f
