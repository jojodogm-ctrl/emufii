package eu.emufii.app.ui.screens.library

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomTagReader
import eu.emufii.app.settings.EmufiiOnline
import eu.emufii.app.ui.Swap
import eu.emufii.app.ui.rememberAnimationsEnabled
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Under the selected cover, its title being on the art above: console, region, genre and year, online, who plays it now. */
@Composable
internal fun GameCaption(
    rom: Rom?,
    friends: List<LibraryFriend>,
    titleSize: TextUnit = 18.sp,
    modifier: Modifier = Modifier,
    onArt: Boolean = false,
    onWidth: (Float) -> Unit = {},
    ready: suspend () -> Unit = {},
    fade: LineFade? = null,
) {
    // On the art the plate behind the line eases its own width: the line changes size once, out of sight.
    if (onArt) {
        SettledLine(rom, key = { it?.libraryKey }, modifier = modifier, onWidth = onWidth, ready = ready, fade = fade) { shown -> if (shown != null) CaptionLine(shown, friends, true) }
        return
    }
    Swap(rom, modifier = modifier, key = { it?.libraryKey }, resize = true) { shown ->
        if (shown == null) return@Swap
        CaptionLine(shown, friends, onArt)
    }
}

@Composable
internal fun CaptionLine(shown: Rom, friends: List<LibraryFriend>, onArt: Boolean) {
    val facts = rememberGameFacts(shown)
    val online by EmufiiOnline.enabled.collectAsStateWithLifecycle()
    val verdict = emufiiOnlineRating(shown, facts.compat, online)
    val who = friendsOn(shown, friends)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(shown.console.label, RomTagReader.read(shown).region, facts.genre, facts.year).joinToString("  ·  "),
                fontSize = 12.5.sp,
                fontWeight = if (onArt) FontWeight.ExtraBold else FontWeight.Bold,
                color = if (onArt) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                // Straight on the art: a soft shadow under white keeps it legible on light and busy pictures.
                style = if (onArt) androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.75f), androidx.compose.ui.geometry.Offset(0f, 2f), 10f)) else androidx.compose.ui.text.TextStyle.Default,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (rememberIsNew(shown)) NewPill()
            if (verdict != null) {
                if (onArt) {
                    Text("·", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                    OnlinePill(verdict, height = 22.dp, fontSize = 12.5.sp, plate = false, ink = Color.White)
                } else {
                    OnlinePill(verdict, height = 22.dp, fontSize = 11.5.sp)
                }
            }
            if (shown.dsGoldMedal) {
                if (onArt) Text("·", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                LeapInfo(shown)
            }
            if (who.playingNow.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                    who.playingNow.take(3).forEach { FriendFace(it, 18.dp, live = true) }
                }
            }
        }
    }
}

/**
 * Waits for a plate easing to its line's new width: two frames for the line to be measured, then until the plate
 * is within a hair of it.
 */
internal suspend fun plateSettled(width: () -> Float, target: () -> Float, hair: Float) {
    repeat(2) { androidx.compose.runtime.withFrameNanos { } }
    androidx.compose.runtime.snapshotFlow { target() > 0f && kotlin.math.abs(width() - target()) <= hair }.first { it }
}

/** The line's fade, held by its plate: while the line is out, the plate shows its skeleton. */
@androidx.compose.runtime.Stable
internal class LineFade {
    val alpha = Animatable(1f)
    val sweep = Animatable(0f)
}

/** A [LineFade] whose skeleton shimmers only while the line is out: still, the plate is not drawn again. */
@Composable
internal fun rememberLineFade(): LineFade {
    val fade = androidx.compose.runtime.remember { LineFade() }
    val out by androidx.compose.runtime.remember { androidx.compose.runtime.derivedStateOf { fade.alpha.value < 1f } }
    LaunchedEffect(out) {
        if (!out) return@LaunchedEffect
        while (true) {
            fade.sweep.snapTo(0f)
            fade.sweep.animateTo(1f, tween(SWEEP_MS, easing = androidx.compose.animation.core.LinearEasing))
        }
    }
    return fade
}

/**
 * The line's shape while it is out, in the plate from [left] [width] wide: the console, the region, the genre, the
 * year and Emufii Online as soft bars, the verdict's disc at the end, a light passing over them. It comes in as
 * the line goes and goes as the next comes, one for the other.
 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLineSkeleton(left: Float, width: Float, fade: LineFade) {
    val shown = 1f - fade.alpha.value
    if (shown <= 0f || width <= 0f) return
    val start = left + 12.dp.toPx()
    val end = left + width - 8.dp.toPx()
    val disc = 14.dp.toPx()
    val gap = 9.dp.toPx()
    val bar = 7.dp.toPx()
    val cy = size.height / 2f
    val room = end - start - disc - gap - gap * (SKELETON_BARS.size - 1)
    if (room <= 0f) return
    val base = Color.White.copy(alpha = 0.15f * shown)
    val band = 90.dp.toPx()
    val sweepX = start - band + (end - start + band * 2) * fade.sweep.value
    val light = androidx.compose.ui.graphics.Brush.horizontalGradient(
        0f to Color.Transparent, 0.5f to Color.White.copy(alpha = 0.22f * shown), 1f to Color.Transparent,
        startX = sweepX - band / 2f, endX = sweepX + band / 2f,
    )
    val total = SKELETON_BARS.sum()
    var x = start
    val radius = androidx.compose.ui.geometry.CornerRadius(bar / 2f)
    for (share in SKELETON_BARS) {
        val w = room * share / total
        val at = androidx.compose.ui.geometry.Offset(x, cy - bar / 2f)
        val box = androidx.compose.ui.geometry.Size(w, bar)
        drawRoundRect(base, at, box, radius)
        drawRoundRect(light, at, box, radius)
        x += w + gap
    }
    val c = androidx.compose.ui.geometry.Offset(end - disc / 2f, cy)
    drawCircle(base, disc / 2f, c)
    drawCircle(light, disc / 2f, c)
}

/** The facts line's parts, in the shares of its width they usually take. */
private val SKELETON_BARS = floatArrayOf(0.10f, 0.15f, 0.27f, 0.11f, 0.30f)
private const val SWEEP_MS = 1100

/** The facts plate's fill on the art, and on the panel's floor. */
@Composable
internal fun factsFill(): Color = if (eu.emufii.app.ui.sky.oledInk()) Color.Black.copy(alpha = 0.78f) else FACTS_INK

@Composable
internal fun factsRim(): Color = if (eu.emufii.app.ui.sky.oledInk()) eu.emufii.app.ui.theme.Oled.hairline else Color.Transparent

internal val FACTS_HEIGHT = 30.dp
private val FACTS_INK: Color get() = themeColor("library.caption.facts-ink", 0xFF14111C).copy(alpha = 0.62f)

private class Faded<T>(val key: Any?, initial: T, val alpha: Animatable<Float, AnimationVector1D>) {
    var value by mutableStateOf(initial)
}

/**
 * A crossfade that keeps two layers, the one leaving and the one coming. Crossfade keeps every target until its
 * fades all end, which a held pad never lets happen: after six seconds the panel composed 45 captions per step.
 */
@Composable
internal fun <T> FadeToLatest(target: T, modifier: Modifier, ms: Int, sizeToLatest: Boolean = false,
    contentKey: (T) -> Any? = { it }, content: @Composable (T) -> Unit) {
    val targetKey = contentKey(target)
    val layers = remember { mutableStateListOf(Faded(targetKey, target, Animatable(1f))) }
    val existing = layers.firstOrNull { it.key == targetKey }
    if (existing != null) SideEffect { existing.value = target }
    LaunchedEffect(targetKey, ms) {
        if (ms == 0) {
            if (existing === layers.last() && layers.size == 1) return@LaunchedEffect
            val coming = existing ?: Faded(targetKey, target, Animatable(1f))
            coming.alpha.snapTo(1f)
            layers.clear()
            layers += coming
            return@LaunchedEffect
        }
        if (existing === layers.last()) return@LaunchedEffect
        val leaving = layers.filterNot { it === existing }.maxBy { it.alpha.value }
        val coming = existing ?: Faded(targetKey, target, Animatable((1f - leaving.alpha.value).coerceIn(0f, 1f)))
        layers.clear()
        layers += leaving
        layers += coming
        coroutineScope {
            launch { leaving.alpha.animateTo(0f, tween(ms)) }
            coming.alpha.animateTo(1f, tween(ms))
        }
        layers.remove(leaving)
    }
    if (!sizeToLatest) {
        Box(modifier) {
            for (layer in layers) key(layer.key) {
                Box(Modifier.graphicsLayer { alpha = layer.alpha.value }) { content(layer.value) }
            }
        }
        return
    }
    // The leaving layer is centred on the coming one and takes no room: the size changes once, to the new content's.
    androidx.compose.ui.layout.Layout(
        content = {
            for (layer in layers) key(layer.key) {
                Box(Modifier.graphicsLayer { alpha = layer.alpha.value }) { content(layer.value) }
            }
        },
        modifier = modifier
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val last = placeables.lastOrNull()
        val w = (last?.width ?: 0).coerceIn(constraints.minWidth, constraints.maxWidth)
        val h = (last?.height ?: 0).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(w, h) {
            placeables.forEach { it.place((w - it.width) / 2, (h - it.height) / 2) }
        }
    }
}

/**
 * The facts of the game the cursor rests on, one line at a time. The line leaves quickly, stays out while the
 * cursor keeps moving, and the next one rises in once it stops. Crossfaded at every step, two lines of different
 * widths showed through each other and the fade restarted under a held pad: the line flickered as it went.
 * Its size changes once, with the line out of sight, so the plate behind it eases to the new width unseen.
 */
@Composable
internal fun <T> SettledLine(
    target: T,
    key: (T) -> Any?,
    modifier: Modifier = Modifier,
    onWidth: (Float) -> Unit = {},
    ready: suspend () -> Unit = {},
    fade: LineFade? = null,
    content: @Composable (T) -> Unit,
) {
    val moving = rememberAnimationsEnabled()
    var shown by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(target) }
    val own = androidx.compose.runtime.remember { Animatable(1f) }
    val alpha = fade?.alpha ?: own
    val rise = androidx.compose.runtime.remember { Animatable(0f) }
    LaunchedEffect(key(target)) {
        if (key(shown) == key(target) || !moving) {
            shown = target
            alpha.snapTo(1f)
            rise.snapTo(0f)
            return@LaunchedEffect
        }
        if (alpha.value > 0f) alpha.animateTo(0f, tween((LINE_OUT_MS * alpha.value).toInt().coerceAtLeast(1), easing = androidx.compose.animation.core.LinearEasing))
        // A held pad steps again within this: the line stays out until the cursor rests.
        kotlinx.coroutines.delay(LINE_SETTLE_MS)
        shown = target
        // The plate behind takes the new width first: risen at once, a much longer or shorter line stood past its
        // edge, or inside a plate still too wide, while the plate caught up.
        kotlinx.coroutines.withTimeoutOrNull(PLATE_WAIT_MS) { ready() }
        rise.snapTo(1f)
        coroutineScope {
            launch { rise.animateTo(0f, tween(LINE_IN_MS, easing = eu.emufii.app.ui.Ease.Glide)) }
            alpha.animateTo(1f, tween(LINE_IN_MS, easing = eu.emufii.app.ui.Ease.Out))
        }
    }
    // The same game with its facts read since: taken at once, in place.
    if (key(shown) == key(target)) shown = target
    val coming = key(shown) != key(target)
    // The next line is measured, unseen, as soon as the cursor moves: the plate sets off for its width while the
    // line before is still going, instead of after it.
    androidx.compose.ui.layout.Layout(
        content = {
            androidx.compose.foundation.layout.Box(Modifier.graphicsLayer {
                this.alpha = alpha.value
                translationY = rise.value * LINE_RISE.toPx()
            }) { content(shown) }
            if (coming) androidx.compose.foundation.layout.Box(Modifier.graphicsLayer { this.alpha = 0f }) { content(target) }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val line = placeables[0]
        val next = placeables.getOrNull(1)?.width ?: line.width
        // Wider, the plate opens at once; narrower, it waits for the line still in it to be gone, or cuts it.
        onWidth((if (next < line.width && alpha.value > 0f) line.width else next).toFloat())
        layout(line.width, line.height) { line.place(0, 0) }
    }
}

private const val LINE_OUT_MS = 90
private const val PLATE_WAIT_MS = 700L
private const val LINE_SETTLE_MS = 60L
private const val LINE_IN_MS = 220
private val LINE_RISE = 4.dp

/**
 * A pad key's cap: a plain disc for a face button, a pill for Select, Start, the shoulders and the arrows. The legend
 * is placed from its ink bounds, as `PadKeyCap` does: centred on Figtree's line box, a letter sits off the disc's middle.
 */
@Composable
internal fun KeyFace(
    key: String,
    height: androidx.compose.ui.unit.Dp,
    fill: androidx.compose.ui.graphics.Color,
    tint: androidx.compose.ui.graphics.Color,
    textSize: androidx.compose.ui.unit.TextUnit,
    round: Boolean = key.length == 1,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val paint = androidx.compose.runtime.remember(context, density, tint, textSize) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            val built = KeyInk.typeface
            if (built != null) typeface = built else {
                typeface = runCatching { androidx.core.content.res.ResourcesCompat.getFont(context, eu.emufii.app.R.font.figtree) }
                    .getOrNull() ?: android.graphics.Typeface.DEFAULT_BOLD
                // One variable file whose default instance is regular: the weight is an axis.
                fontVariationSettings = "'wght' 850"
                KeyInk.typeface = typeface
            }
            this.textSize = with(density) { textSize.toPx() }
            textAlign = android.graphics.Paint.Align.LEFT
            color = tint.toArgb()
        }
    }
    val ink = androidx.compose.runtime.remember(paint, key) {
        android.graphics.Rect().also { paint.getTextBounds(key, 0, key.length, it) }
    }
    val width = if (round) height else with(density) { (ink.width().toDp() + KEY_PAD * 2).coerceAtLeast(height) }
    androidx.compose.foundation.Canvas(
        Modifier
            .size(width, height)
            .clip(if (round) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(height / 2))
            .background(fill)
    ) {
        drawContext.canvas.nativeCanvas.drawText(
            key,
            size.width / 2f - (ink.left + ink.right) / 2f,
            size.height / 2f - (ink.top + ink.bottom) / 2f,
            paint
        )
    }
}

/** Each variation built a new native typeface, about 4 ms a cap on the Thor: a footer of four cost a frame. Built once. */
private object KeyInk {
    @Volatile
    var typeface: android.graphics.Typeface? = null
}

private val KEY_PAD = 7.dp

@Composable
internal fun KeyCap(key: String, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        KeyFace(key, 22.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f), MaterialTheme.colorScheme.onSurface, 11.sp)
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f), maxLines = 1)
    }
}
