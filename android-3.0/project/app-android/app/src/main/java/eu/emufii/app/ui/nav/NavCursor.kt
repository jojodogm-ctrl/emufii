package eu.emufii.app.ui.nav

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FloatSpringSpec
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.ThemeRegistry
import eu.emufii.app.ui.theme.Teal
import kotlin.math.sqrt

@Composable
fun cursorShown(): Boolean {
    val layer = LocalNavLayer.current
    return Nav.keyboard && (layer == null || layer === Nav.topLayer)
}

@Composable
internal fun CursorOverlay(
    view: View,
    layer: NavLayerState?,
    wide: Boolean,
    modifier: Modifier,
    enabled: () -> Boolean = { true },
    exitAlpha: (() -> Float)? = null,
) {
    val active = enabled() && cursorAllowed()
    val target = if (active) cursorTarget(view, layer, wide) else null
    val key = target?.owner?.cursorKey
    val animate = rememberAnimationsEnabled()
    val dark = LocalEmufiiDarkTheme.current
    val ring = ThemeRegistry.active.cursor
    val start = (if (dark) ring.startDark else ring.startLight) ?: if (dark) Teal.darkBright else Teal.bright
    val end = ring.end ?: Teal.deep
    val motion = remember { CursorMotion() }
    val paints = remember { CursorPaints() }
    val frame = remember { mutableLongStateOf(0L) }
    val origin = remember { FloatArray(2) }

    LaunchedEffect(active, target, key, animate) {
        if (!active || !animate || target == null && !motion.hasCursor) return@LaunchedEffect
        val first = withFrameNanos { it }
        var next = first
        frame.longValue = first
        while (motion.isAnimating(target, key, System.nanoTime()) ?: (target != null && next - first < MEASUREMENT_WAIT_NS)) {
            next = withFrameNanos { it }
            frame.longValue = next
        }
    }

    Canvas(modifier.onGloballyPositioned {
        val at = it.positionInRoot()
        origin[0] = at.x
        origin[1] = at.y
    }) {
        if (!enabled() || !cursorAllowed()) {
            motion.clear()
            return@Canvas
        }
        if (exitAlpha != null) {
            val last = motion.drawn
            if (animate && Nav.keyboard && last != null) {
                drawCursor(last.copy(alpha = last.alpha * exitAlpha()), origin, view, start, end, paints)
            }
            return@Canvas
        }
        val now = System.nanoTime()
        val stop = cursorTarget(view, layer, wide)
        if (stop == null) {
            val outgoing = motion.release(now, animate && Nav.keyboard) ?: return@Canvas
            frame.longValue
            drawCursor(outgoing, origin, view, start, end, paints)
            return@Canvas
        }
        Nav.moved.intValue
        frame.longValue
        val bounds = stop.ringRect() ?: run {
            val previous = motion.drawn
            // A lazy list can measure the next selected row one frame after the D-pad press.
            if (animate && Nav.keyboard && stop.owner != null && previous != null && previous.stop === stop &&
                now - Nav.steppedAt in 0..MEASUREMENT_WAIT_NS) {
                drawCursor(previous, origin, view, start, end, paints)
            }
            return@Canvas
        }
        val shape = roundRectOf(stop.shape, bounds, this)
        val outline = CursorOutline(shape.first, shape.second, stop.band(shape.first.size, ring.band, this))
        val clip = if (stop.bar) null else stop.cursorClip(bounds, 12.dp.toPx())
        val resolved = motion.sample(stop, stop.owner?.cursorKey, outline, clip, now, density, size.minDimension, animate)
        drawCursor(resolved, origin, view, start, end, paints)
    }
}

private fun cursorAllowed(): Boolean = !Nav.veiled && !Nav.lifted && !Nav.paused && !Nav.departing

internal fun visibleCursorTarget(): NavTarget? {
    if (!cursorAllowed()) return null
    val target = if (Nav.keyboard) Nav.current else Nav.resting?.takeIf { it.owner?.rests == true }
    target ?: return null
    return target.takeIf {
        it.registered && it.enabled && it.held?.value != true && it.within(Nav.topLayer) && it.layer !== Nav.closing
    }
}

private fun cursorTarget(view: View, layer: NavLayerState?, wide: Boolean): NavTarget? =
    visibleCursorTarget()?.takeIf { !it.drawsOwnCursor && it.drawnIn(view, layer, wide) }

/** Whether the overlay of [layer] in [view] is the one that draws over this stop. */
internal fun NavTarget.drawnIn(view: View, layer: NavLayerState?, wide: Boolean): Boolean =
    this.layer.composedIn === view && (this.layer === layer || wide && !this.layer.ringed)

/** How thick this stop's ring is, [share] of it as the theme says. */
internal fun NavTarget.band(size: Size, share: Float, density: Density): Float = with(density) {
    val least = ringWidth.toPx()
    (share * size.minDimension).coerceIn(least, maxOf(least, ringMax.toPx()))
}

/** Where [shape] runs round [bounds], which it may stand inside of, and its corner. */
private fun roundRectOf(shape: Shape, bounds: Rect, density: Density): Pair<Rect, Float> {
    if (shape is RoundedCornerShape) return bounds to shape.topStart.toPx(bounds.size, density)
    val round = (shape.createOutline(bounds.size, LayoutDirection.Ltr, density) as? Outline.Rounded)?.roundRect ?: return bounds to 0f
    return Rect(round.left, round.top, round.right, round.bottom).translate(bounds.topLeft) to round.topLeftCornerRadius.x
}

internal data class CursorOutline(val rect: Rect, val radius: Float, val band: Float) {
    fun blend(to: CursorOutline, progress: Float): CursorOutline =
        CursorOutline(
            lerp(rect, to.rect, progress),
            radius + (to.radius - radius) * progress,
            band + (to.band - band) * progress,
        )

    fun visibleRect(clip: Rect?): Rect? {
        val visible = if (clip == null) rect else rect.intersect(clip.deflate(band))
        return visible.takeUnless { it.isEmpty }
    }

    fun crossesWindow(clip: Rect?, to: CursorOutline, toClip: Rect?): Boolean =
        clip != toClip && (toClip?.contains(rect.center) == false || clip?.contains(to.rect.center) == false)
}

internal class CursorTravel(from: Rect, to: Rect, velocity: Offset, density: Float) {
    private val delta = to.center - from.center
    private val span = maxOf(
        density, (to.topLeft - from.topLeft).getDistance(), (to.bottomRight - from.bottomRight).getDistance(),
    )
    private val spring = FloatSpringSpec(
        dampingRatio = Spring.DampingRatioNoBouncy, stiffness = CURSOR_STIFFNESS, visibilityThreshold = density / 2f,
    )
    private val speed = if (delta.getDistanceSquared() < density * density / 4f) 0f else {
        val along = (velocity.x * delta.x + velocity.y * delta.y) / delta.getDistanceSquared()
        // A critically damped spring can still overshoot if it inherits too much forward speed.
        along.coerceIn(0f, sqrt(CURSOR_STIFFNESS)) * span
    }

    val durationNanos = spring.getDurationNanos(0f, span, speed)
    fun progress(elapsed: Long): Float =
        if (elapsed >= durationNanos) 1f else (spring.getValueFromNanos(elapsed, 0f, span, speed) / span).coerceIn(0f, 1f)

    fun velocity(elapsed: Long): Offset =
        if (elapsed >= durationNanos) Offset.Zero else delta * (spring.getVelocityFromNanos(elapsed, 0f, span, speed) / span)
}

private data class CursorFrame(
    val stop: NavTarget,
    val outline: CursorOutline,
    val targetRect: Rect,
    val clip: Rect?,
    val alpha: Float,
    val landed: Boolean,
    val scale: Float = 1f,
)

private class CursorMotion {
    private var target: NavTarget? = null
    private var key: Any? = null
    var drawn: CursorFrame? = null
        private set
    private var leaving: CursorFrame? = null
    private var from: CursorFrame? = null
    private var flight: CursorTravel? = null
    private var began = 0L
    private var duration = 0L
    private var leaveDuration = LEAVE_NS
    private var drawnAt = 0L

    val hasCursor: Boolean get() = target != null || leaving != null

    fun clear() {
        target = null
        key = null
        drawn = null
        leaving = null
        from = null
        flight = null
        duration = 0L
    }

    fun isAnimating(next: NavTarget?, item: Any?, now: Long): Boolean? =
        if (target === next && key == item) now - began < duration else null

    fun release(now: Long, animate: Boolean): CursorFrame? {
        if (animate) {
            if (target != null) {
                val previous = drawn?.takeIf { it.alpha > 0f && Nav.leftForSibling(it.stop) }
                clear()
                if (previous != null) {
                    leaving = previous
                    leaveDuration = FACE_LEAVE_NS
                    duration = leaveDuration
                    began = now
                }
            }
            val outgoing = leaving
            if (outgoing != null && Nav.canFadeOn(outgoing.stop.layer)) {
                sampleLeaving(now)?.let { return it }
            }
        }
        clear()
        return null
    }

    fun sample(
        next: NavTarget,
        item: Any?,
        outline: CursorOutline,
        clip: Rect?,
        now: Long,
        density: Float,
        shorter: Float,
        animate: Boolean,
    ): CursorFrame {
        if (target !== next || item != key) {
            val last = target
            val press = Nav.steppedAt
            val sincePress = now - press
            val sameLayer = last?.layer === next.layer
            val moving = animate && Nav.keyboard && sameLayer && (last !== next || sincePress in 0..PRESS_WINDOW_NS)
            val visible = drawn
            val keepLeaving = animate && Nav.keyboard && leaving?.stop?.layer === next.layer &&
                leaving?.stop !== next && now - began < leaveDuration
            val changedFace = moving && last !== next && visible != null && Nav.leftForSibling(visible.stop)
            val changedWindow = moving && visible != null && visible.stop !== next && !visible.stop.bar && !next.bar &&
                visible.outline.crossesWindow(visible.clip, outline, clip)
            val dissolve = changedFace || changedWindow
            val replace = moving && visible != null && (dissolve || visible.stop.bar != next.bar ||
                !next.bar && NavGeometry.distant(visible.targetRect, outline.rect, shorter, density))
            val source = visible?.takeIf { moving && !replace && !keepLeaving && it.alpha > 0f }
            val nextFlight = if (source != null && !next.bar) {
                val velocity = flight?.velocity((drawnAt - began).coerceAtLeast(0L)) ?: Offset.Zero
                CursorTravel(source.outline.rect, outline.rect, velocity, density)
            } else null
            flight = nextFlight
            from = source
            if (!keepLeaving) {
                leaving = visible?.takeIf { replace && it.alpha > 0f }
                leaveDuration = if (dissolve) FACE_LEAVE_NS else LEAVE_NS
            }
            duration = when {
                !animate -> 0L
                nextFlight != null -> maxOf(nextFlight.durationNanos, ARRIVE_NS)
                source != null -> {
                    val distance = (outline.rect.center - source.outline.rect.center).getDistance() / density
                    ((92f + 5.0f * sqrt(distance)) * 1_000_000).toLong().coerceAtMost(MAX_BAR_MOVE_NS)
                }
                leaving != null -> leaveDuration + ARRIVE_NS
                moving -> ARRIVE_NS
                sameLayer && visible != null -> 0L
                else -> ARRIVE_NS
            }
            // The carousel starts moving on the key event, before the next overlay draw.
            if (!keepLeaving) began = when {
                source != null && next.bar && sincePress in 0..PRESS_WINDOW_NS -> press
                leaving != null && !dissolve && sincePress in 0..LEAVE_NS -> press
                else -> now
            }
            target = next
            key = item
        }
        if (animate) sampleLeaving(now)?.let { return it }
        val elapsed = (now - began).coerceAtLeast(0L)
        val outgoing = leaving
        val landed = !animate || elapsed >= duration
        val source = from?.outline
        val travel = flight
        val result = when {
            source == null || landed -> outline
            travel == null -> source.blend(outline, BarTravel.transform(elapsed.toFloat() / duration))
            else -> source.blend(outline, travel.progress(elapsed))
        }
        drawnAt = now
        if (landed) {
            leaving = null
            flight = null
            duration = 0L
        }
        val startAlpha = from?.alpha ?: 0f
        val startScale = from?.scale ?: 0.94f
        val arrival = if (!landed && (startAlpha < 1f || startScale != 1f)) {
            val entrance = if (outgoing == null) elapsed else elapsed - leaveDuration
            Arrival.transform((entrance.toFloat() / ARRIVE_NS).coerceIn(0f, 1f))
        } else 1f
        val alpha = startAlpha + (1f - startAlpha) * arrival
        val scale = startScale + (1f - startScale) * arrival
        return CursorFrame(next, result, outline.rect, clip, alpha, source == null || landed, scale).also { drawn = it }
    }

    private fun sampleLeaving(now: Long): CursorFrame? {
        val outgoing = leaving ?: return null
        val elapsed = (now - began).coerceAtLeast(0L)
        if (elapsed >= leaveDuration) return null
        val rest = 1f - elapsed.toFloat() / leaveDuration
        val alpha = if (leaveDuration == FACE_LEAVE_NS) 1f - Ease.Dissolve.transform(1f - rest) else rest * rest
        return outgoing.copy(alpha = outgoing.alpha * alpha, scale = outgoing.scale * (0.94f + 0.06f * rest))
            .also { drawn = it; drawnAt = now }
    }
}

private fun DrawScope.drawCursor(
    sample: CursorFrame,
    origin: FloatArray,
    view: View,
    start: Color,
    end: Color,
    paints: CursorPaints,
) {
    val opacity = sample.stop.cursorOpacity?.value ?: 1f
    val frame = if (opacity < 1f) sample.copy(alpha = sample.alpha * opacity) else sample
    if (frame.alpha <= 0f) return
    val stop = frame.stop
    if (stop.bar) {
        val local = frame.outline.rect.translate(-origin[0], -origin[1])
        if (local.isEmpty) return
        drawBar(local, frame, start, end, paints)
        return
    }
    val local = frame.outline.visibleRect(frame.clip)?.translate(-origin[0], -origin[1]) ?: return
    val cut = frame.clip?.translate(-origin[0], -origin[1])
    val hole = stop.ringAbove?.coordinates?.windowRect()?.takeIf { frame.landed }
        ?.translate(-origin[0], -origin[1])?.inflate(1.5.dp.toPx())
    val render: DrawScope.() -> Unit = {
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save()
            if (hole != null) {
                paints.path.rewind()
                paints.path.addOval(hole.left, hole.top, hole.right, hole.bottom, Path.Direction.CW)
                native.clipOutPath(paints.path)
            }
            for (cover in Nav.covers) {
                if (cover.view != null && cover.view !== view) continue
                val box = cover.coordinates?.windowRect() ?: continue
                val r = box.translate(-origin[0], -origin[1])
                paints.path.rewind()
                paints.path.addRoundRect(r.left, r.top, r.right, r.bottom, cover.radius, cover.radius, Path.Direction.CW)
                if (cover.tilt != 0f) {
                    paints.transform.setRotate(cover.tilt, r.center.x, r.center.y)
                    paints.path.transform(paints.transform)
                }
                native.clipOutPath(paints.path)
            }
            if (frame.scale != 1f) native.scale(frame.scale, frame.scale, local.center.x, local.center.y)
            drawRing(native, local, frame, start, end, paints)
            native.restore()
        }
    }
    if (cut == null) render() else clipRect(cut.left, cut.top, cut.right, cut.bottom) { render() }
}

private fun NavTarget.cursorClip(item: Rect, slack: Float): Rect? {
    (ringClip ?: window)?.invoke()?.let { return Rect(-FAR, it.top, FAR, it.bottom) }
    val visible = visible() ?: return null
    if (visible.isEmpty) return Rect.Zero
    val left = if (visible.left > item.left + slack) visible.left else -FAR
    val top = if (visible.top > item.top + slack) visible.top else -FAR
    val right = if (visible.right < item.right - slack) visible.right else FAR
    val bottom = if (visible.bottom < item.bottom - slack) visible.bottom else FAR
    return Rect(left, top, right, bottom).takeUnless { left == -FAR && top == -FAR && right == FAR && bottom == FAR }
}

private fun DrawScope.drawRing(
    canvas: android.graphics.Canvas,
    rect: Rect,
    frame: CursorFrame,
    start: Color,
    end: Color,
    paints: CursorPaints,
) {
    val spec = ThemeRegistry.active.cursor
    val outline = frame.outline
    val band = outline.band
    val radius = outline.radius.coerceAtMost(minOf(rect.width, rect.height) / 2f)
    val hair = (0.16f * band).coerceIn(1.5f * density, 4f * density)
    val blur = (0.7f * band).coerceIn(4f * density, 14f * density)
    val half = band / 2f
    val outset = band + blur * 0.8f + 1f
    val layer = if (frame.alpha < 1f) canvas.saveLayerAlpha(
        rect.left - outset, rect.top - outset, rect.right + outset, rect.bottom + outset,
        (frame.alpha * 255f).toInt(),
    ) else null
    fun halo(width: Float, share: Float) {
        paints.glow.strokeWidth = width
        paints.glow.color = start.copy(alpha = start.alpha * share).toArgb()
        canvas.stroke(rect, half, radius + half, paints.glow)
    }
    halo(band + blur * 1.6f, spec.haloFar)
    halo(band + blur * 0.8f, spec.haloNear)
    halo(band, spec.haloCore)

    paints.gradient(rect, start, end, 1f, filled = false)
    paints.band.strokeWidth = band
    canvas.stroke(rect, half, radius + half, paints.band)
    paints.edge.strokeWidth = hair
    paints.edge.color = Color.White.copy(alpha = spec.edgeTop).toArgb()
    canvas.stroke(rect, band - hair / 2f, radius + band - hair / 2f, paints.edge)
    paints.edge.color = Color.White.copy(alpha = spec.edgeInner).toArgb()
    canvas.stroke(rect, hair / 2f, radius + hair / 2f, paints.edge)
    if (layer != null) canvas.restoreToCount(layer)
}

private fun DrawScope.drawBar(cover: Rect, frame: CursorFrame, start: Color, end: Color, paints: CursorPaints) {
    val half = cover.width * 0.22f * frame.scale
    val height = 5.dp.toPx() * frame.scale
    val centerY = cover.bottom + 14.5.dp.toPx()
    val bar = Rect(cover.center.x - half, centerY - height / 2f, cover.center.x + half, centerY + height / 2f)
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        paints.fill.color = start.copy(alpha = start.alpha * frame.alpha * 0.18f).toArgb()
        native.stroke(bar, height, height * 1.5f, paints.fill)
        paints.gradient(bar, start, end, frame.alpha, filled = true)
        native.stroke(bar, 0f, height / 2f, paints.band)
    }
}

private fun android.graphics.Canvas.stroke(rect: Rect, spread: Float, radius: Float, paint: Paint) =
    drawRoundRect(rect.left - spread, rect.top - spread, rect.right + spread, rect.bottom + spread, radius, radius, paint)

private class CursorPaints {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val band = Paint(Paint.ANTI_ALIAS_FLAG)
    val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val path = Path()
    val transform = Matrix()
    private var palette: Pair<Color, Color>? = null
    private var shader: LinearGradient? = null

    fun gradient(rect: Rect, start: Color, end: Color, alpha: Float, filled: Boolean) {
        if (palette?.first != start || palette?.second != end) {
            palette = start to end
            shader = LinearGradient(0f, 0f, 1f, 0.55f, start.toArgb(), end.toArgb(), Shader.TileMode.CLAMP)
        }
        transform.setScale(rect.width.coerceAtLeast(1f), rect.height.coerceAtLeast(1f))
        transform.postTranslate(rect.left, rect.top)
        shader?.setLocalMatrix(transform)
        band.shader = shader
        band.style = if (filled) Paint.Style.FILL else Paint.Style.STROKE
        band.alpha = (alpha * 255).toInt()
    }
}

private const val FAR = 100_000f
private const val PRESS_WINDOW_NS = 120_000_000L
private const val MEASUREMENT_WAIT_NS = 188_000_000L
private const val MAX_BAR_MOVE_NS = 188_000_000L
private const val LEAVE_NS = 34_000_000L
private const val FACE_LEAVE_NS = 90_000_000L
private const val ARRIVE_NS = 100_000_000L
private const val CURSOR_STIFFNESS = 600f
private val BarTravel = CubicBezierEasing(0.20f, 0.76f, 0.28f, 1f)
private val Arrival = CubicBezierEasing(0.20f, 0.70f, 0.30f, 1f)
