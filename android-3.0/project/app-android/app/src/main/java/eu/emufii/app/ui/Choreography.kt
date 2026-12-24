package eu.emufii.app.ui

import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The desktop's curves (`theme.css`, `motion.css`, `shell.css`), by name. */
object Ease {
    /** `--ease-glide`: screens, pages, lists rising in, the sky. */
    val Glide: Easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

    /** `--rail-ease`: the cursor, the rail, the horizon, tab indicators. */
    val Rail: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** `dialog-in`: a sheet or prompt arriving. */
    val Dialog: Easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

    /** `--spring-pop`: a slight overshoot, for a press released or a badge appearing. */
    val Pop: Easing = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

    /** CSS `ease-in`: everything leaving. */
    val Out: Easing = CubicBezierEasing(0.42f, 0f, 1f, 1f)

    /** A popup arriving: moving from its first frame, half way at a third of its time, a soft landing. */
    val Settle: Easing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

    /** A card flying out of what opened it: most of the way in a third of its time, then a long landing, never past its place. */
    val Land: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** A popup leaving: moving from its first frame and gathering speed, so it ends on no tail. */
    val Leave: Easing = CubicBezierEasing(0.4f, 0.25f, 0.8f, 0.7f)

    /** One page dissolving into another: even at both ends, where [Glide] had covered the old page in three frames. */
    val Dissolve: Easing = CubicBezierEasing(0.45f, 0f, 0.4f, 1f)
}

/** Durations from `motion.css`, so every page agrees. */
object Beat {
    const val SCREEN_IN = 300
    const val SCREEN_OUT = 220
    /** A destination of the rail, on both screens: at the desktop's 340 / 180 ms the Thor's change read as a cut. */
    const val PAGE_IN = 460
    const val PAGE_OUT = 320
    const val PAGE_OVERLAP = 90
    const val RISE = 300
    const val SWAP_IN = 260
    const val SWAP_OUT = 140
    const val INDICATOR = 300
    const val PRESS = 240
}

/**
 * What every popup, card and prompt opens and closes with, so they read as one family: Cocoon's, read from its code.
 * Opening, the plate grows out of what opened it, whole and opaque, and its rows come in as it lands. Closing, as
 * Cocoon's dialogs fold back into their icon: the rows shrink with the plate as they fade, the plate goes back into
 * its source, and only there does it fade, the source showing again. Faded on a plate still whole, the rows were gone
 * before anything moved, and the empty plate then shrank and vanished in two frames.
 */
object PopupMotion {
    const val PLATE_IN_MS = 205
    const val ROWS_IN_DELAY_MS = 135
    const val ROWS_IN_MS = 205
    const val SEAT_IN_MS = 40
    const val IN_MS = ROWS_IN_DELAY_MS + ROWS_IN_MS

    const val PLATE_OUT_MS = 260
    /** Cocoon's dialog content leaves in 0.7 of the fold. A ring on the rows leaves with them, never after them. */
    const val ROWS_OUT_MS = 180
    const val SEAT_OUT_DELAY_MS = 200
    const val SEAT_OUT_MS = 120
    const val OUT_MS = SEAT_OUT_DELAY_MS + SEAT_OUT_MS

    /** Where on their way in the rows count as settled: the cursor's ring grows in from there, never on a plate still moving. */
    const val RING_AT = 0.97f

    fun <T> opening(durationMillis: Int = IN_MS): FiniteAnimationSpec<T> = tween(durationMillis, easing = LinearEasing)

    fun <T> closing(durationMillis: Int = OUT_MS): FiniteAnimationSpec<T> = tween(durationMillis, easing = LinearEasing)

    /**
     * A popup fades in where it stands and fades out there: nothing travels, nothing grows. [v] is how far in it is.
     * The one frame before the clock starts is drawn at [WARM], too faint to see: its rows are recorded, their
     * shaders built and the sheet it fades on made before the fade shows.
     */
    fun plateAlpha(v: Float, opening: Boolean = true): Float = if (v >= 1f) 1f else if (v > 0f) v else if (opening) WARM else 0f

    const val WARM = 0.02f

    /** One frame drawn before the clock starts: the popup's first composition never eats the start of its way in. */
    suspend fun warm() { androidx.compose.runtime.withFrameNanos { } }

    /**
     * A plate's shadow at [alpha] of the plate. A shadow lies under the whole plate, not only round it: under a plate
     * half faded it showed through as a grey slab with a hard edge, most of all on the way out. It is all but gone
     * by the time the plate is a fifth see-through, and comes last on the way in.
     */
    fun shadowAt(alpha: Float): Float = alpha.coerceIn(0f, 1f).let { val a2 = it * it; val a4 = a2 * a2; a4 * a4 }
}

/**
 * A popup's plate at [v] of its fade, as one sheet: faded draw by draw, its rows showed through each other and the
 * page read through them line by line.
 */
fun androidx.compose.ui.graphics.GraphicsLayerScope.plateFade(v: Float, opening: Boolean = true) {
    val a = PopupMotion.plateAlpha(v, opening)
    alpha = a
    compositingStrategy = if (a < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
}

/** A plate's elevation shadow, fading ahead of the plate's own [alpha]: see [PopupMotion.shadowAt]. */
fun androidx.compose.ui.graphics.GraphicsLayerScope.plateShadow(alpha: Float, elevation: Dp = 22.dp) {
    val s = PopupMotion.shadowAt(alpha)
    shadowElevation = elevation.toPx()
    val ambient = eu.emufii.app.ui.theme.ShadowTone.ambient
    val spot = eu.emufii.app.ui.theme.ShadowTone.spot
    ambientShadowColor = ambient.copy(alpha = ambient.alpha * s)
    spotShadowColor = spot.copy(alpha = spot.alpha * s)
}

/**
 * A popup's three clocks, one per part as Cocoon keeps them: the plate's way out of its source, its rows' light, and
 * the plate's own light. Each goes on from where it stands: run as one clock backwards, a popup closed while it opened
 * jumped to another size.
 */
@Stable
class PopupClock internal constructor(start: Float, together: Boolean = false) {
    internal val plate = Animatable(start)
    internal val rows = if (together) plate else Animatable(start)
    internal val seat = if (together) plate else Animatable(start)
    internal var open = start > 0f

    /** How far the plate is out of its source: veils and scrims follow it. */
    val value: Float get() = plate.value

    /** Nothing of it left on screen. */
    val gone: Boolean get() = plate.value <= 0f && rows.value <= 0f && seat.value <= 0f

    /** Once the plate stops moving, the ring can fade in with the rows. */
    val settled: Boolean get() = plate.value >= 1f && rows.value > 0f

    val grown: Float get() = plate.value

    /** The one frame before the plate moves records the rows and builds their shaders at [PopupMotion.WARM]. */
    val rowsLight: Float get() = if (open && plate.value <= 0f) maxOf(rows.value, PopupMotion.WARM) else rows.value

    val plateLight: Float get() = if (open && plate.value <= 0f) maxOf(seat.value, PopupMotion.WARM) else seat.value
}

@Composable
internal fun rememberOptionsClock(open: Boolean): PopupClock {
    val moving = rememberAnimationsEnabled()
    val clock = remember { PopupClock(if (open && !moving) 1f else 0f, together = true) }
    clock.open = open
    LaunchedEffect(open, moving) {
        val target = if (open) 1f else 0f
        if (!moving) clock.plate.snapTo(target)
        else if (clock.value != target) {
            clock.plate.animateTo(target, tween(if (open) 170 else 150, easing = if (open) Ease.Dialog else Ease.Leave))
        }
    }
    return clock
}

@Composable
fun rememberPopupClock(open: Boolean, closeTogether: FiniteAnimationSpec<Float>? = null): PopupClock {
    val moving = rememberAnimationsEnabled()
    val clock = remember { PopupClock(if (!moving && open) 1f else 0f) }
    clock.open = open
    LaunchedEffect(open) {
        val to = if (open) 1f else 0f
        if (!moving) {
            clock.plate.snapTo(to)
            clock.rows.snapTo(to)
            clock.seat.snapTo(to)
            return@LaunchedEffect
        }
        if (open) {
            if (clock.plate.value == 0f) PopupMotion.warm()
            launch { clock.seat.animateTo(1f, tween(PopupMotion.SEAT_IN_MS, easing = LinearEasing)) }
            launch { clock.rows.animateTo(1f, tween(PopupMotion.ROWS_IN_MS, PopupMotion.ROWS_IN_DELAY_MS, LinearEasing)) }
            clock.plate.animateTo(1f, tween(PopupMotion.PLATE_IN_MS, easing = FastOutSlowInEasing))
        } else {
            launch { clock.rows.animateTo(0f, closeTogether ?: tween(PopupMotion.ROWS_OUT_MS, easing = FastOutSlowInEasing)) }
            launch { clock.seat.animateTo(0f, closeTogether ?: tween(PopupMotion.SEAT_OUT_MS, PopupMotion.SEAT_OUT_DELAY_MS, FastOutSlowInEasing)) }
            clock.plate.animateTo(0f, closeTogether ?: tween(PopupMotion.PLATE_OUT_MS, easing = FastOutSlowInEasing))
        }
    }
    return clock
}

/**
 * A popup's plate on its [clock], grown out of [from] (root pixels) or, with none, out of its own middle as Cocoon's
 * dialogs are. It is drawn whole at its size of the moment, past its own bounds while still out at its source, its
 * shadow with it: cut out of its final bounds, a plate showed nothing until the cut reached them. [whole] draws it
 * settled. [paint] dresses it inside its outline; what the modifier holds rides in it as rows. [intoRound]: closing, it
 * folds into a round source as a disc of its size, melting on its way, instead of a square laid over it. [backdrop] is
 * frosted under it inside its final bounds only: with [spill], what is still out at its source wears [fill] alone.
 */
@Composable
fun Modifier.grownPlate(
    clock: PopupClock,
    from: () -> Rect?,
    corner: Dp,
    fill: Color,
    whole: () -> Boolean = { false },
    elevation: Dp = 22.dp,
    intoRound: Boolean = false,
    backdrop: Backdrop? = null,
    spill: Boolean = false,
    paint: DrawScope.(RoundRect) -> Unit = {},
): Modifier {
    val at = remember { floatArrayOf(0f, 0f) }
    val cut = remember { Path() }
    val g = { if (whole()) 1f else clock.grown }
    val round = { intoRound && !clock.open && !whole() }
    return this
        .onGloballyPositioned {
            val p = it.positionInRoot()
            at[0] = p.x
            at[1] = p.y
        }
        .graphicsLayer {
            val a = (if (whole()) 1f else clock.plateLight) * if (round()) (g() / MELT_FROM).coerceAtMost(1f) else 1f
            alpha = a
            compositingStrategy = CompositingStrategy.ModulateAlpha
            shape = GrownShape(g(), from(), at, corner, round())
            clip = false
            plateShadow(a, elevation)
        }
        .then(if (backdrop == null) Modifier else Modifier
            .drawBehind {
                if (!spill || g() >= 1f) return@drawBehind
                val r = GrownShape(g(), from(), at, corner, round()).round(size, this)
                clipRect(0f, 0f, size.width, size.height, ClipOp.Difference) {
                    drawRoundRect(fill, Offset(r.left, r.top), Size(r.width, r.height), CornerRadius(r.topLeftCornerRadius.x))
                }
            }
            .drawBackdrop(
                backdrop = backdrop, shape = { GrownShape(g(), from(), at, corner, round()) },
                effects = { blur(10.dp.toPx()) }, highlight = null, shadow = null,
            ))
        .drawBehind {
            val r = GrownShape(g(), from(), at, corner, round()).round(size, this)
            drawRoundRect(fill, Offset(r.left, r.top), Size(r.width, r.height), CornerRadius(r.topLeftCornerRadius.x))
            cut.rewind()
            cut.addRoundRect(r)
            clipPath(cut) { paint(r) }
        }
        .graphicsLayer {
            val r = GrownShape(g(), from(), at, corner, round()).round(size, this)
            rowsIn(Rect(r.left, r.top, r.right, r.bottom), if (whole()) 1f else clock.rowsLight)
        }
}

/**
 * Rows on a plate whose outline is [r] at the moment, in this layer's own pixels: fitted whole in it, at [light], as
 * Cocoon's content scales with its dialog. Kept at their size on a plate folding away, they faded before it moved.
 */
fun androidx.compose.ui.graphics.GraphicsLayerScope.rowsIn(r: Rect, light: Float) {
    alpha = light
    compositingStrategy = CompositingStrategy.ModulateAlpha
    if (size.width <= 0f || size.height <= 0f) return
    val s = minOf(r.width / size.width, r.height / size.height).coerceIn(0f, 1f)
    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
    scaleX = s
    scaleY = s
    translationX = r.center.x - size.width * s / 2f
    translationY = r.center.y - size.height * s / 2f
}

private class GrownShape(private val g: Float, private val from: Rect?, private val at: FloatArray, private val corner: Dp, private val round: Boolean = false) : Shape {
    fun round(size: Size, density: Density): RoundRect {
        val full = Rect(Offset.Zero, size)
        val source = from?.translate(-at[0], -at[1]) ?: with(density) {
            val w = maxOf(size.width * SOURCE_SHARE, SOURCE_MIN.toPx()).coerceAtMost(size.width)
            val h = maxOf(size.height * SOURCE_SHARE, SOURCE_MIN.toPx()).coerceAtMost(size.height)
            Rect(full.center.x - w / 2f, full.center.y - h / 2f, full.center.x + w / 2f, full.center.y + h / 2f)
        }
        val c = with(density) { corner.toPx() }
        val sourceCorner = if (round) source.minDimension / 2f else minOf(source.minDimension / 2f, c)
        return RoundRect(lerp(source, full, g), CornerRadius(androidx.compose.ui.util.lerp(sourceCorner, c, g)))
    }

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = Outline.Rounded(round(size, density))
}

/**
 * A prompt in its own window, grown out of its middle on [progress] like [grownPlate], the plate cut to its outline of
 * the moment: a window draws nothing past its bounds, and from its middle the outline never reaches them. Whole, it is
 * cut no more, so its shadows show; they come in with its rows.
 */
fun Modifier.grownFromMiddle(clock: PopupClock, corner: Dp): Modifier = this.graphicsLayer {
    val g = clock.grown
    alpha = clock.plateLight
    compositingStrategy = CompositingStrategy.ModulateAlpha
    shape = GrownShape(g, null, NOWHERE, corner)
    clip = g < 1f
}

/** A prompt's rows in its [grownFromMiddle] plate, through [rowsIn]. */
fun Modifier.rowsFromMiddle(clock: PopupClock): Modifier = this.graphicsLayer {
    val r = GrownShape(clock.grown, null, NOWHERE, 0.dp).round(size, this)
    rowsIn(Rect(r.left, r.top, r.right, r.bottom), clock.rowsLight)
}

private val NOWHERE = floatArrayOf(0f, 0f)

/** Out of nothing, as Cocoon's dialogs: from this share of the plate, never smaller than [SOURCE_MIN]. */
private const val SOURCE_SHARE = 0.18f
/** Folding [intoRound], the plate melts over the last of its way, from this much of its growth: never a disc over the avatar. */
private const val MELT_FROM = 0.35f
private val SOURCE_MIN = 72.dp

/** A tween that collapses to a snap when the system's animator scale is 0. */
@Composable
fun <T> beat(durationMillis: Int, easing: Easing = Ease.Glide, delayMillis: Int = 0): FiniteAnimationSpec<T> =
    if (rememberAnimationsEnabled()) tween(durationMillis, delayMillis, easing) else snap()

internal val ScreenEnter = tween<Float>(Beat.SCREEN_IN, easing = Ease.Out)
internal val ScreenExit = tween<Float>(Beat.SCREEN_OUT, easing = Ease.Dissolve)
internal val LocalReturningFromSettings = compositionLocalOf { false }

fun <S> AnimatedContentTransitionScope<S>.screenSwap(moving: Boolean, settingsReturn: Boolean): ContentTransform {
    if (!moving) return fadeIn(snap()) togetherWith fadeOut(snap())
    if (settingsReturn) return (EnterTransition.None togetherWith fadeOut(ScreenExit)).apply { targetContentZIndex = -1f }
    return fadeIn(ScreenEnter) togetherWith fadeOut(ScreenExit)
}

/**
 * A list rising in cascade when its page opens: item [index] waits [cascadeDelay], then fades in 10 dp lower, in
 * 300 ms. Items composed later (scrolled in) appear at rest: nothing moves under a moving cursor.
 */
@Composable
fun Modifier.riseIn(index: Int, cap: Int = CASCADE_CAP): Modifier {
    val moving = rememberAnimationsEnabled()
    val opening = rememberPartOfOpening()
    val a = remember { Animatable(if (moving && opening) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (a.value < 1f) {
            delay(cascadeDelay(index.coerceAtMost(cap)))
            a.animateTo(1f, tween(Beat.RISE, easing = Ease.Glide))
        }
    }
    return this.graphicsLayer {
        val v = a.value
        alpha = v
        translationY = (1f - v) * RISE_DP.toPx()
        val s = 0.995f + 0.005f * v
        scaleX = s
        scaleY = s
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

/**
 * The hero or the selection changing: the new one fades in rising 6 dp while the old fades out faster, both in
 * the same place. [key] decides what counts as a change (a game's id, not its whole object).
 */
@Composable
fun <T> Swap(
    target: T,
    modifier: Modifier = Modifier,
    key: (T) -> Any? = { it },
    contentAlignment: Alignment = Alignment.TopStart,
    resize: Boolean = true,
    content: @Composable (T) -> Unit,
) {
    val moving = rememberAnimationsEnabled()
    AnimatedContent(
        targetState = target,
        modifier = modifier,
        contentKey = key,
        contentAlignment = contentAlignment,
        transitionSpec = {
            val change = if (!moving) fadeIn(snap()) togetherWith fadeOut(snap())
            else (fadeIn(tween(Beat.SWAP_IN, Beat.SWAP_OUT / 2, Ease.Glide)) +
                slideInVertically(tween(Beat.SWAP_IN, easing = Ease.Glide)) { (it * SWAP_SHARE).toInt() }) togetherWith
                fadeOut(tween(Beat.SWAP_OUT, easing = Ease.Out))
            change.using(if (resize) androidx.compose.animation.SizeTransform() else null)
        },
        label = "swap"
    ) { content(it) }
}

/** A prompt arriving on [progress]: faded in where it stands, and out there. */
fun Modifier.dialogIn(progress: () -> Float): Modifier = this.graphicsLayer { plateFade(progress()) }

@Composable
fun Modifier.dialogIn(open: Boolean = true): Modifier {
    val a = rememberPopupClock(open)
    return dialogIn { a.value }
}

/**
 * How long item [index] of a cascade waits: each step shorter than the last, and none past the sixth. At an even
 * 45 ms up to the ninth, a grid of covers was still arriving 680 ms after its page.
 */
fun cascadeDelay(index: Int): Long = CASCADE_DELAYS[index.coerceIn(0, CASCADE_DELAYS.lastIndex)]

private val CASCADE_DELAYS = longArrayOf(0, 50, 90, 120, 140, 150)

private const val CASCADE_CAP = 8
private val RISE_DP = 10.dp
/** 10 dp of a 468 dp tall Thor page, as a share so the slide does not need a density. */
private const val SWAP_SHARE = 0.03f
