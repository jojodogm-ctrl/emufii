package eu.emufii.app.ui.screens.music

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.rememberAnimationsEnabled
import kotlinx.coroutines.launch

private class MusicLayer<T>(val id: Any, var value: T) {
    var motion by mutableStateOf<MusicMotion?>(null)
}

private class MusicMotion(
    val entering: Boolean,
    val direction: Int,
    val horizontal: Boolean,
    val quick: Boolean,
    val album: Boolean,
    val initial: Float,
) {
    val clock = Animatable(0f)
    val length = if (quick) 200 else if (album) 320 else 404

    fun amount(delay: Int): Float {
        val offset = if (quick) minOf(38, delay / 3) else delay
        val duration = when {
            quick -> if (entering) 116 else 52
            album -> if (entering) 158 else 78
            entering -> 195
            else -> 96
        }
        val start = offset + when {
            !entering -> 0
            quick -> 46
            album -> 68
            else -> 86
        }
        val fraction = ((clock.value - start) / duration).coerceIn(0f, 1f)
        return if (entering) initial + (1f - initial) * Ease.Glide.transform(fraction) else initial * (1f - fraction * fraction)
    }
}

private val LocalMusicMotion = compositionLocalOf<MusicMotion?> { null }

@Composable
internal fun Modifier.musicStep(delay: Int = 0): Modifier {
    val motion = LocalMusicMotion.current ?: return this
    return graphicsLayer {
        alpha = motion.amount(delay)
        val distance = when {
            motion.quick -> 5.dp
            motion.horizontal -> 11.dp
            else -> 7.dp
        }
        val shift = (1f - alpha) * distance.toPx() * motion.direction * if (motion.entering) 1 else -1
        if (motion.horizontal) translationX = shift else translationY = shift
    }
}

@Composable
internal fun <T> MusicSwap(
    target: T,
    id: Any,
    modifier: Modifier = Modifier,
    direction: Int = 1,
    horizontal: Boolean = false,
    album: Boolean = false,
    stagger: Boolean = false,
    content: @Composable (T, Boolean) -> Unit,
) {
    val moving = rememberAnimationsEnabled()
    val layers = remember { mutableStateListOf(MusicLayer(id, target)) }
    var lastChange by remember { mutableStateOf(0L) }
    LaunchedEffect(id, moving) {
        val last = layers.last()
        if (!moving) {
            layers.clear()
            last.motion = null
            layers.add(if (last.id == id) last else MusicLayer(id, target))
            return@LaunchedEffect
        }
        if (last.id == id) return@LaunchedEffect
        val now = SystemClock.uptimeMillis()
        val quick = now - lastChange < 185
        lastChange = now
        val old = layers.maxBy { it.motion?.amount(48) ?: 1f }
        val visible = old.motion?.amount(48) ?: 1f
        if (old.id == id) {
            layers.retainAll { it === old }
            val resume = MusicMotion(true, direction, horizontal, true, album, visible)
            old.motion = resume
            resume.clock.animateTo(resume.length.toFloat(), tween(resume.length, easing = LinearEasing))
            old.motion = null
            return@LaunchedEffect
        }
        val incoming = MusicLayer(id, target)
        val enter = MusicMotion(true, direction, horizontal, quick, album, 0f)
        val exit = MusicMotion(false, direction, horizontal, quick, album, visible)
        layers.clear()
        old.motion = exit
        layers.add(old)
        incoming.motion = enter
        layers.add(incoming)
        kotlinx.coroutines.coroutineScope {
            launch { exit.clock.animateTo(exit.length.toFloat(), tween(exit.length, easing = LinearEasing)) }
            enter.clock.animateTo(enter.length.toFloat(), tween(enter.length, easing = LinearEasing))
        }
        layers.remove(old)
        incoming.motion = null
    }
    val parentHold = LocalNavHold.current
    Box(modifier) {
        for (frame in layers) key(frame.id) {
            val current = frame.id == id
            if (current) SideEffect { frame.value = target }
            val motion = frame.motion
            val hold = remember(parentHold, motion) {
                derivedStateOf { parentHold?.value == true || motion != null && motion.amount(48) < .8f }
            }
            CompositionLocalProvider(LocalNavHold provides hold, LocalMusicMotion provides motion) {
                val semantics = if (current) Modifier else Modifier.clearAndSetSemantics {}
                val frameModifier = if (stagger) semantics else semantics.musicStep()
                CompositionLocalProvider(LocalMusicMotion provides motion.takeIf { stagger }) {
                    Box(frameModifier) { content(if (current) target else frame.value, current) }
                }
            }
        }
    }
}
