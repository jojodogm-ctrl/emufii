package eu.emufii.app.ui.wallpaper

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import eu.emufii.app.gameart.ModelPoint
import eu.emufii.app.gameart.WorkshopModel
import eu.emufii.app.theme.ArtMotion
import eu.emufii.app.theme.ArtScreen
import eu.emufii.app.theme.ArtSurface
import eu.emufii.app.theme.ThemeArtLayer
import eu.emufii.app.theme.ThemeArtStore
import eu.emufii.app.theme.ThemeStore
import eu.emufii.app.ui.rememberAnimationsEnabled
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random

internal data class ArtScene(val game: String?, val change: Int, val direction: Int, val visible: Boolean)
internal val LocalArtScene = staticCompositionLocalOf { ArtScene(null, 0, 1, true) }

@Composable
internal fun ThemeArtBackdrop(
    screen: ArtScreen,
    surface: ArtSurface = ArtSurface.Background,
    modifier: Modifier = Modifier,
    game: String? = LocalArtScene.current.game,
) {
    val context = LocalContext.current
    val store = remember(context) { ThemeArtStore.get(context) }
    val project by store.project.collectAsStateWithLifecycle()
    if (project.layers.isEmpty()) return
    val mix by ThemeStore.mix.collectAsStateWithLifecycle()
    val theme = ThemeArtStore.backdrop(mix)
    val shown = project.layers.filter {
        it.theme == theme && it.screen == screen && it.surface == surface && (it.game == null || it.game == game)
    }.sortedBy { it.order }.mapNotNull { layer -> project.asset(layer.asset)?.let { layer to store.picture(it) } }
    ArtScenePreview(shown, modifier)
}

@Composable
internal fun ArtScenePreview(layers: List<Pair<ThemeArtLayer, File>>, modifier: Modifier = Modifier, preview: Int = 0) {
    if (layers.isEmpty()) return
    val scene = LocalArtScene.current
    val animate = rememberAnimationsEnabled() && scene.visible
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds()) {
        val width = maxWidth
        val height = maxHeight
        for ((layer, file) in layers) key(layer.id) {
            val side = minOf(width, height) * layer.scale
            val frame = Modifier.offset(width * layer.x - side / 2, height * layer.y - side / 2).size(side)
            if (layer.fill) {
                AsyncImage(file, layer.label, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds,
                    filterQuality = FilterQuality.None)
                continue
            }
            val motion = layer.motion
            if (file.extension == "obj" && motion == ArtMotion.Spin) {
                ModelArt(file, frame, if (animate) layer.duration * 4 else 0)
                continue
            }
            if (!animate || motion == ArtMotion.Still) {
                if (motion != ArtMotion.Burst && motion != ArtMotion.Snow) PlacedArt(layer, file, frame)
                continue
            }
            val progress = remember(motion) { Animatable(if (motion == ArtMotion.Burst || motion == ArtMotion.Appear) 1f else 0f) }
            val initial = remember { scene.change }
            val cue = if (motion == ArtMotion.Burst) scene.change else 0
            LaunchedEffect(motion, cue, preview, layer.duration) {
                if (motion == ArtMotion.Burst && cue == initial && preview == 0) return@LaunchedEffect
                if (motion == ArtMotion.Burst || motion == ArtMotion.Appear) {
                    progress.snapTo(0f)
                    progress.animateTo(1f, tween(layer.duration, easing = LinearEasing))
                }
            }
            when (motion) {
                ArtMotion.Snow, ArtMotion.Burst -> ParticleArt(layer, file, scene.direction) { progress.value }
                ArtMotion.Float, ArtMotion.Spin -> {
                    val time = loopingTime()
                    PlacedArt(layer, file, frame.graphicsLayer {
                        val phase = time() / (layer.duration * 4f)
                        if (motion == ArtMotion.Spin) rotationZ = phase * 360f % 360f
                        else translationY = sin(phase * 2f * PI).toFloat() * size.height * 0.16f
                    })
                }
                ArtMotion.Appear -> PlacedArt(layer, file, frame.graphicsLayer { alpha = progress.value })
                ArtMotion.Still -> Unit
            }
        }
    }
}

@Composable
internal fun PlacedArt(layer: ThemeArtLayer, model: Any, modifier: Modifier) {
    if (model is File && model.extension == "obj") ModelArt(model, modifier)
    else AsyncImage(model, layer.label, modifier, filterQuality = FilterQuality.None)
}

@Composable
private fun ParticleArt(layer: ThemeArtLayer, model: File, direction: Int, event: () -> Float) {
    val painter = rememberAsyncImagePainter(model, filterQuality = FilterQuality.None)
    val seeds = remember(layer.id, layer.intensity) {
        val random = Random(layer.id.hashCode())
        List(layer.intensity) { (random.nextFloat() - 0.5f) to random.nextFloat() }
    }
    val snow = layer.motion == ArtMotion.Snow
    val time = if (snow) loopingTime() else null
    Canvas(Modifier.fillMaxSize()) {
        val t = event()
        if (!snow && t >= 1f) return@Canvas
        val intrinsic = painter.intrinsicSize
        val side = size.minDimension * layer.scale * 0.30f
        val aspect = if (intrinsic != Size.Unspecified && intrinsic.width > 0f && intrinsic.height > 0f &&
            intrinsic.width.isFinite() && intrinsic.height.isFinite()) intrinsic.width / intrinsic.height else 1f
        val particle = if (aspect >= 1f) Size(side, side / aspect) else Size(side * aspect, side)
        val center = Offset(size.width * layer.x, size.height * layer.y)
        for ((spread, offset) in seeds) {
            val x: Float
            val y: Float
            if (snow) {
                val cycle = (offset + time!!() / (layer.duration * 8f) * (0.8f + offset * 0.4f)) % 1f
                x = center.x + size.width * (spread + sin(cycle * PI * 2).toFloat() * 0.035f)
                y = center.y + (cycle - 0.5f) * size.height
            } else {
                x = center.x + direction * t * size.width * (0.12f + offset * 0.45f)
                y = center.y + spread * size.height * t * 0.65f + t * t * size.height * 0.13f
            }
            translate(x - particle.width / 2, y - particle.height / 2) {
                with(painter) { draw(particle, alpha = if (snow) 0.45f + offset * 0.5f else 1f - t) }
            }
        }
    }
}

@Composable
private fun loopingTime(): () -> Long {
    var millis by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { millis = (it - start) / 1_000_000 }
    }
    return { millis }
}

@Composable
internal fun ModelArt(file: File, modifier: Modifier, turnMillis: Int = 0) {
    val model by produceState<WorkshopModel?>(null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching { file.reader().use(WorkshopModel::read) }.getOrNull()
        }
    }
    val shape = model ?: return
    val time = if (turnMillis > 0) loopingTime() else null
    Canvas(modifier) {
        val angle = if (time == null) 0.6f else (time() % turnMillis) * (2f * PI.toFloat() / turnMillis)
        val sine = sin(angle)
        val cosine = cos(angle)
        val points = shape.vertices.map { vertex ->
            val x = vertex.x * cosine + vertex.z * sine
            val z = vertex.z * cosine - vertex.x * sine
            ModelPoint(x, vertex.y * 0.97f - z * 0.24f, z * 0.97f + vertex.y * 0.24f)
        }
        val scale = size.minDimension * 0.84f
        val path = Path()
        val pieces = shape.faces.sortedBy { face -> face.sumOf { points[it].z.toDouble() } }
        for (face in pieces) {
            val a = points[face[0]]
            val b = points[face[1]]
            val c = points[face[2]]
            val cross = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
            val light = (0.50f + cross * 0.7f).coerceIn(0.30f, 0.90f)
            path.reset()
            path.moveTo(center.x + a.x * scale, center.y - a.y * scale)
            path.lineTo(center.x + b.x * scale, center.y - b.y * scale)
            path.lineTo(center.x + c.x * scale, center.y - c.y * scale)
            path.close()
            drawPath(path, Color(light * 0.72f, light * 0.9f, light))
        }
    }
}
