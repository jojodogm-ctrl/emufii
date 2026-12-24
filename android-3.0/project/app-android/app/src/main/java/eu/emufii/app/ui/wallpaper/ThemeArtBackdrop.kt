package eu.emufii.app.ui.wallpaper

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyphIcon
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import eu.emufii.app.gameart.ModelPoint
import eu.emufii.app.gameart.WorkshopModel
import eu.emufii.app.theme.ArtTrigger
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

internal data class ArtScene(val game: String?, val change: Int, val direction: Int, val visible: Boolean, val input: SceneInput = SceneInput())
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
internal fun ArtScenePreview(layers: List<Pair<ThemeArtLayer, File>>, modifier: Modifier = Modifier, preview: Int = 0, editing: Boolean = false, silent: Boolean = false) {
    if (layers.isEmpty()) return
    val scene = LocalArtScene.current
    val animate = rememberAnimationsEnabled() && (editing || scene.visible)
    val context = LocalContext.current
    val project by ThemeArtStore.get(context).project.collectAsStateWithLifecycle()
    val items = layers.map { it.first }
    val actors = items.associate { it.id to key(it.id) { remember { Actor() } } }
    val origin = remember { SceneFrame() }
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds().onGloballyPositioned {
        origin.start = it.positionInRoot()
        origin.size = it.size
    }) {
        val width = maxWidth
        val height = maxHeight
        if (width.value <= 0f || height.value <= 0f) return@BoxWithConstraints
        for ((layer, file) in layers) key(layer.id) {
            val side = minOf(width, height) * layer.scale
            val actor = actors.getValue(layer.id)
            val action = playLayer(layer, actor, actors, items, preview, animate, editing, width / height, silent, origin)
            val frame = if (layer.fill) Modifier.fillMaxSize() else Modifier
                .offset(width * layer.x - side / 2, height * layer.y - side / 2).size(side)
            val ticks = project.asset(layer.asset)?.ticks.orEmpty()
            val effects = actor.effects
            for (motion in effects) {
                if (motion == ArtMotion.Snow || motion == ArtMotion.Burst) {
                    if (animate && actor.running) ParticleArt(layer.copy(motion = motion), file, scene.direction) { actor.progress }
                }
            }
            when {
                file.extension == "wav" -> {
                    if (editing && preview == 0) Box(frame.background(accentUi(), CircleShape), contentAlignment = Alignment.Center) {
                        SettingGlyphIcon(SettingGlyph.Sound, onAccentUi(), size = side * 0.6f)
                    }
                }
                effects.isNotEmpty() && effects.all { it == ArtMotion.Snow || it == ArtMotion.Burst } -> Unit
                file.extension == "obj" -> {
                    if (layer.steps.isEmpty() && layer.motion == ArtMotion.Spin) ModelArt(file, frame, phase = { actor.progress })
                    else ModelArt(file, frame.then(action))
                }
                ticks.isNotEmpty() -> SavedStrip(file, ticks, frame.then(action), animate &&
                    (layer.trigger == ArtTrigger.Auto || actor.running))
                else -> AsyncImage(file, layer.label, frame.then(action),
                    contentScale = if (layer.fill) ContentScale.FillBounds else ContentScale.Fit,
                    filterQuality = FilterQuality.None)
            }
        }
    }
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
internal fun loopingTime(): () -> Long {
    var millis by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { millis = (it - start) / 1_000_000 }
    }
    return { millis }
}

@Composable
internal fun ModelArt(file: File, modifier: Modifier, phase: () -> Float = { 0f }) {
    val model by produceState<WorkshopModel?>(null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching { file.reader().use(WorkshopModel::read) }.getOrNull()
        }
    }
    val shape = model ?: return
    Canvas(modifier) {
        val angle = 0.6f + phase() * (2f * PI.toFloat())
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
