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
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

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
