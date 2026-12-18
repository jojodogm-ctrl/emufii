package eu.emufii.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Composable
fun rememberSlowMillis(): Double = rememberSlowClock().value

/** The same clock as a state, for reading in a layer or draw block without recomposing on every tick. */
@Composable
fun rememberSlowClock(): androidx.compose.runtime.State<Double> {
    val running = rememberAnimationsEnabled()
    val held = MotionHold.held
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, running, held) {
        if (held) return@LaunchedEffect
        if (!running) {
            slowMillis.doubleValue = FROZEN_MS
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            ticker.withLock {
                var frame = 0L
                while (true) {
                    slowMillis.doubleValue = ((System.nanoTime() - ORIGIN_NANOS) / 1_000_000).toDouble()
                    delay(FRAME_INTERVAL_MS - HALF_RATE_NANOS / 2_000_000)
                    frame = halfRateFrame(frame)
                }
            }
        }
    }
    return slowMillis
}

/** 0 to 1 and back over [periodMs] each way, stepped on the 30 Hz grid: an infinite transition redrew its screen at every vsync for a caret. */
@Composable
fun rememberHalfRateWave(periodMs: Int): androidx.compose.runtime.State<Float> {
    val running = rememberAnimationsEnabled()
    val wave = androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, running, periodMs) {
        if (!running) {
            wave.floatValue = 0f
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val start = androidx.compose.runtime.withFrameNanos { it }
            var frame = start
            while (true) {
                frame = halfRateFrame(frame)
                val p = ((frame - start) / 1e6 / periodMs) % 2.0
                wave.floatValue = (if (p <= 1.0) p else 2.0 - p).toFloat()
            }
        }
    }
    return wave
}

/**
 * The first frame past [previous]'s on a 30 Hz grid, its time returned. Whatever moves slowly steps on it, so the
 * slow things of a screen redraw it together on the same frames: each on its own beat, a Ken Burns, a live dot and
 * the cursor's glow kept the top screen drawing at nearly 60 fps, one buffer ahead of the display, and the rear
 * panel's frames waited behind it on the RenderThread both windows share.
 */
suspend fun halfRateFrame(previous: Long): Long {
    while (true) {
        val now = androidx.compose.runtime.withFrameNanos { it }
        // The grid's first vsync only: after a delay any frame is past [previous]'s, and one on the odd vsync drew between two of the others'.
        if (now / HALF_RATE_NANOS != previous / HALF_RATE_NANOS && now % HALF_RATE_NANOS < HALF_RATE_NANOS / 2) return now
    }
}

private const val HALF_RATE_NANOS = 33_333_333L

private val ticker = Mutex()

/** Shared so every layer drawing the waves stays in phase. */
private val slowMillis = mutableDoubleStateOf(FROZEN_MS)

private val ORIGIN_NANOS = System.nanoTime()

internal const val FRAME_INTERVAL_MS = 1_000L / 12

/** Not zero: at zero the waves show nothing. */
private const val FROZEN_MS = 8_000.0

/** A 0.6..0.95 glow breathing over 1.8 s, on the shared 12 fps clock: an infinite transition redraws every display frame. */
internal fun slowBreath(millis: Double): Float {
    val phase = (millis % (2 * BREATH_MS)) / BREATH_MS
    val t = if (phase <= 1.0) phase else 2.0 - phase
    val eased = 1.0 - (1.0 - t) * (1.0 - t)
    return (0.6 + 0.35 * eased).toFloat()
}

private const val BREATH_MS = 1_800.0
