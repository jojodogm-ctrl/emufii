package eu.emufii.app.ui.wallpaper

import android.graphics.BitmapFactory
import android.media.MediaPlayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.LifecycleResumeEffect
import eu.emufii.app.theme.sequence
import eu.emufii.app.theme.ArtMotion
import eu.emufii.app.theme.ArtTrigger
import eu.emufii.app.theme.ThemeArtLayer
import eu.emufii.app.theme.ThemeArtStore
import eu.emufii.app.ui.Sfx
import java.io.File
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

internal class SceneFrame {
    var start = Offset.Zero
    var size = IntSize.Zero

    fun contains(layer: ThemeArtLayer, press: Offset): Boolean {
        val center = start + Offset(layer.x * size.width, layer.y * size.height)
        val radius = minOf(size.width, size.height) * layer.scale / 2
        return radius > 0 && (press - center).getDistance() <= radius
    }
}

internal class SceneInput {
    var down = Offset.Zero
    var point by mutableStateOf(Offset.Unspecified)
    var presses by mutableIntStateOf(0)
}

internal fun Modifier.sceneInput(input: SceneInput) = composed {
    val frame = remember { SceneFrame() }
    onGloballyPositioned { frame.start = it.positionInRoot() }.pointerInput(input) {
        awaitPointerEventScope {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull() ?: continue
                if (change.pressed && size.width > 0 && size.height > 0) {
                    input.point = Offset(change.position.x / size.width, change.position.y / size.height)
                    if (!change.previousPressed) {
                        input.down = frame.start + change.position
                        input.presses++
                    }
                }
            }
        }
    }
}

internal class ClipPlayer {
    private var player: MediaPlayer? = null
    var playing by mutableStateOf<File?>(null)
        private set
    var duration by mutableIntStateOf(0)
        private set

    fun stop() {
        playing = null
        player?.release()
        player = null
    }

    fun play(file: File) {
        stop()
        if (!Sfx.workshopEnabled()) return
        runCatching {
            val next = MediaPlayer()
            player = next
            next.setDataSource(file.path)
            next.setOnPreparedListener {
                if (it !== player) return@setOnPreparedListener
                if (it.duration !in 1..10000) stop() else {
                    duration = it.duration
                    it.start()
                    playing = file
                }
            }
            next.setOnCompletionListener { if (it === player) stop() }
            next.setOnErrorListener { _, _, _ -> stop(); true }
            next.prepareAsync()
        }.onFailure { stop() }
    }
}

@Composable
internal fun rememberClipPlayer(): ClipPlayer {
    val player = remember { ClipPlayer() }
    LifecycleResumeEffect(player) { onPauseOrDispose { player.stop() } }
    return player
}

@Composable
internal fun FrameStrip(bitmap: ImageBitmap, ticks: List<Int>, modifier: Modifier, animate: Boolean) {
    var index by remember(ticks, animate) { mutableIntStateOf(0) }
    LaunchedEffect(ticks, animate) {
        if (!animate || ticks.sum() <= 0) return@LaunchedEffect
        var now = withFrameMillis { it }
        var due = now
        while (true) {
            due = maxOf(due + ticks[index] * 1000L / 60, now)
            delay(due - now)
            // A frame of the screen's own: none come while the app is out of sight, and the strip stops with them.
            now = withFrameMillis { it }
            index = (index + 1) % ticks.size
        }
    }
    Canvas(modifier) {
        val width = bitmap.width / ticks.size
        if (width <= 0) return@Canvas
        val scale = minOf(size.width / width, size.height / bitmap.height)
        val w = (width * scale).toInt()
        val h = (bitmap.height * scale).toInt()
        drawImage(bitmap, IntOffset(width * index, 0), IntSize(width, bitmap.height),
            IntOffset((size.width.toInt() - w) / 2, (size.height.toInt() - h) / 2), IntSize(w, h),
            filterQuality = FilterQuality.None)
    }
}

@Composable
internal fun SavedStrip(file: File, ticks: List<Int>, modifier: Modifier, animate: Boolean) {
    var image by remember(file) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(file) {
        image = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
    }
    image?.let { FrameStrip(it, ticks, modifier, animate) }
}

internal class Actor {
    var progress by mutableFloatStateOf(0f)
    var running by mutableStateOf(false)
    var fired by mutableStateOf(false)
    var opacity by mutableFloatStateOf(1f)
    var effects by mutableStateOf(emptyList<ArtMotion>())
}

private fun ThemeArtLayer.position(actor: Actor, input: SceneInput): Offset {
    val t = actor.progress
    val wave = sin(t * PI * 2).toFloat()
    var point = Offset(x, y)
    for (effect in actor.effects) point += when (effect) {
        ArtMotion.Walk -> Offset(x + travel * wave, y)
        ArtMotion.Fly -> Offset(x + travel * wave, y - travel * sin(t * PI * 4).toFloat() / 3)
        ArtMotion.Bounce -> Offset(x, y - travel * abs(wave))
        ArtMotion.Jump -> Offset(x, y - travel * 4 * t * (1 - t))
        ArtMotion.Follow -> if (actor.running && input.point != Offset.Unspecified) input.point else Offset(x, y)
        else -> Offset(x, y)
    } - Offset(x, y)
    return point
}

@Composable
internal fun playLayer(
    layer: ThemeArtLayer, actor: Actor, actors: Map<String, Actor>, layers: List<ThemeArtLayer>,
    preview: Int, animate: Boolean, editing: Boolean, aspect: Float, silent: Boolean, frame: SceneFrame,
): Modifier {
    val scene = LocalArtScene.current
    val input = scene.input
    val context = LocalContext.current
    val player = rememberClipPlayer()
    val trigger = when {
        layer.trigger != ArtTrigger.Auto -> layer.trigger
        layer.motion == ArtMotion.Burst -> ArtTrigger.Change
        else -> ArtTrigger.Enter
    }
    val consumed = remember { intArrayOf(scene.change, input.presses) }
    val revision = if (trigger == ArtTrigger.Change || trigger == ArtTrigger.Idle) scene.change else 0
    val press = if (trigger == ArtTrigger.Touch || trigger == ArtTrigger.Idle) input.presses else 0
    val target = layers.firstOrNull { it.id == layer.target }
    val other = layer.target?.let { actors[it] }
    LaunchedEffect(layer, revision, press, preview, animate, scene.visible, target, other) {
        player.stop()
        actor.progress = 0f
        actor.running = false
        actor.fired = false
        actor.effects = layer.sequence().first()
        actor.opacity = if (ArtMotion.Appear in actor.effects && animate) 0f else 1f
        if (!scene.visible && !editing) {
            consumed[0] = scene.change
            consumed[1] = input.presses
            return@LaunchedEffect
        }
        suspend fun run() {
            delay(layer.delayMs.toLong())
            if (!silent && (!editing || preview > 0)) {
                val store = ThemeArtStore.get(context)
                layer.sound?.let { store.project.value.asset(it) }?.let { player.play(store.picture(it)) }
            }
            actor.fired = true
            if (!animate) return
            actor.running = true
            if (layer.steps.isNotEmpty()) {
                val clock = Animatable(0f)
                do {
                    for (group in layer.steps) {
                        actor.effects = group
                        actor.progress = 0f
                        clock.snapTo(0f)
                        clock.animateTo(1f, tween(layer.duration, easing = LinearEasing)) { actor.progress = value }
                        if (ArtMotion.Hide in group) actor.opacity = 0f
                        if (ArtMotion.Appear in group) actor.opacity = 1f
                    }
                } while (layer.repeat)
                actor.running = false
                return
            }
            if (layer.motion in listOf(ArtMotion.Still, ArtMotion.Follow, ArtMotion.Snow)) return
            val loop = layer.loops
            val speed = if (layer.motion == ArtMotion.Float || layer.motion == ArtMotion.Spin) 4 else 1
            val clock = Animatable(0f)
            do {
                clock.snapTo(0f)
                clock.animateTo(1f, tween(layer.duration * speed, easing = LinearEasing)) { actor.progress = value }
            } while (loop)
            actor.running = false
        }
        if (editing && preview > 0) run()
        else when (trigger) {
            ArtTrigger.Change -> if (revision != consumed[0]) {
                consumed[0] = revision
                run()
            }
            ArtTrigger.Touch -> if (press != consumed[1]) {
                consumed[1] = press
                if (layer.asset != layer.sound || frame.contains(layer, input.down)) run()
            }
            ArtTrigger.Idle -> {
                delay(layer.condition.coerceAtLeast(1) * 1000L)
                run()
            }
            ArtTrigger.Hour, ArtTrigger.Month -> {
                flow {
                    while (true) {
                        val now = Calendar.getInstance()
                        emit(if (trigger == ArtTrigger.Hour) now.get(Calendar.HOUR_OF_DAY) else now.get(Calendar.MONTH) + 1)
                        delay(30000)
                    }
                }.distinctUntilChanged().collectLatest { value ->
                    actor.fired = false
                    actor.running = false
                    actor.progress = 0f
                    if (value == layer.condition) run()
                }
            }
            ArtTrigger.Contact -> if (target != null && other != null) {
                snapshotFlow {
                    val delta = target.position(other, input) - Offset(layer.x, layer.y)
                    val radius = (target.scale + layer.scale) / 2
                    abs(delta.x) * maxOf(aspect, 1f) < radius && abs(delta.y) < radius * minOf(aspect, 1f)
                }.collect { if (it) run() }
            }
            else -> run()
        }
    }
    return Modifier.graphicsLayer {
        val t = actor.progress
        val p = layer.position(actor, input)
        translationX = (p.x - layer.x) * size.width / layer.scale * maxOf(aspect, 1f)
        translationY = (p.y - layer.y) * size.height / layer.scale / minOf(aspect, 1f)
        alpha = actor.opacity
        rotationZ = 0f
        scaleX = 1f
        for (effect in actor.effects) when (effect) {
            ArtMotion.Float -> translationY += sin(t * 2 * PI).toFloat() * size.height * 0.16f
            ArtMotion.Spin -> rotationZ = t * 360f
            ArtMotion.Hide -> alpha = 1f - t
            ArtMotion.Appear -> alpha = if (!animate && actor.fired) 1f else t
            ArtMotion.Walk -> scaleX = if (t in 0.25f..0.75f) -1f else 1f
            else -> Unit
        }
    }
}
