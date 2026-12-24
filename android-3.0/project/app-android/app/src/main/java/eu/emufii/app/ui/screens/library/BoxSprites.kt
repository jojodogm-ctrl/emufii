package eu.emufii.app.ui.screens.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.artwork.ShellColors
import eu.emufii.app.gameart.bitmap
import eu.emufii.app.gameart.gameAssetGroups
import eu.emufii.app.gameart.gameAssetImages
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.accentUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun rememberBoxSprites(rom: Rom, enabled: Boolean): State<List<Bitmap>> {
    val context = LocalContext.current
    return key(rom.libraryKey) {
        produceState(emptyList(), context, enabled) {
            if (!enabled) return@produceState
            val icon = withContext(Dispatchers.IO) { rom.iconFile?.let { BitmapFactory.decodeFile(it.path) } }
            value = listOfNotNull(icon)
            if (rom.console != Console.DS) return@produceState
            val sprites = withTimeoutOrNull(1_800L) {
                val groups = gameAssetGroups(context, rom).filter { !it.texture && it.cells != null }.take(8)
                buildList {
                    for (group in groups) {
                        val sprite = gameAssetImages(context, rom, group).firstOrNull { image ->
                            image.width in 16..96 && image.height in 16..96 && image.pixels.any { it == 0 }
                        }
                        sprite?.let { add(it.bitmap()) }
                        if (size == 3) break
                    }
                }
            }.orEmpty()
            if (sprites.isNotEmpty()) value = sprites + listOfNotNull(icon)
        }
    }
}

@Composable
internal fun BoxScope.BoxSprite(sprite: Bitmap?, pose: BoxPreviewPose, colors: ShellColors, label: String?, onNext: (() -> Unit)?) {
    val moving = rememberAnimationsEnabled()
    val loop = if (moving) rememberInfiniteTransition(label = "sprite-idle").animateFloat(
        0f, 1f, infiniteRepeatable(tween(3_200, easing = LinearEasing)), label = "sprite-phase",
    ) else null
    val hop = remember { Animatable(0f) }
    val entrance = remember { Animatable(1f) }
    LaunchedEffect(moving, pose, colors, label) {
        hop.snapTo(if (moving) 1f else 0f)
        if (moving) hop.animateTo(0f, spring(dampingRatio = .58f, stiffness = 240f))
    }
    LaunchedEffect(moving, sprite) {
        if (!moving) entrance.snapTo(1f)
        else {
            entrance.snapTo(0f)
            entrance.animateTo(1f, tween(280))
        }
    }
    val tint = (if (pose == BoxPreviewPose.Cartridge) colors.cartridge else colors.box)
        ?.let { Color(it or 0xFF000000.toInt()) } ?: accentUi()
    Canvas(Modifier.matchParentSize()) {
        val pixel = 2.dp.toPx()
        val glow = .3f + hop.value.coerceIn(0f, 1f) * .5f
        for (i in 0..3) {
            val x = size.width * if (i % 2 == 0) .08f else .88f
            val wave = sin(2 * PI * ((loop?.value ?: 0f) + i * .23)).toFloat()
            val y = size.height * if (i < 2) .25f else .68f
            val at = Offset(x, y + pixel * 2 * wave)
            drawRect(tint.copy(alpha = glow), at - Offset(pixel, 0f), Size(3 * pixel, pixel))
            drawRect(tint.copy(alpha = glow), at - Offset(0f, pixel), Size(pixel, 3 * pixel))
        }
    }
    if (sprite != null) {
        val action = stringResource(R.string.studio_next_sprite)
        val tap = if (onNext == null) Modifier else Modifier.skyTap(CircleShape, name = action, onClick = onNext)
            .semantics { contentDescription = action }
        val (x, y) = when (pose) {
            BoxPreviewPose.Closed -> 0.dp to 0.dp
            BoxPreviewPose.Open -> (-8).dp to (-19).dp
            BoxPreviewPose.Cartridge -> (-24).dp to (-9).dp
        }
        val slide by animateDpAsState(x, if (moving) spring() else snap(), label = "sprite-slide")
        val rise by animateDpAsState(y, if (moving) spring() else snap(), label = "sprite-rise")
        Image(
            bitmap = remember(sprite) { sprite.asImageBitmap() },
            contentDescription = null,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 8.dp).size(44.dp)
                .graphicsLayer {
                    val air = sin(2 * PI * (loop?.value ?: 0f)).toFloat()
                    translationY = rise.toPx() + (-4 * air - 13 * hop.value).dp.toPx()
                    translationX = slide.toPx() + ((1 - entrance.value) * 28).dp.toPx()
                    alpha = entrance.value
                }
                .then(tap).padding(5.dp),
            filterQuality = FilterQuality.None,
        )
    }
}
