package eu.emufii.app.ui.sky

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.OpenSession
import eu.emufii.app.ui.rememberAnimationsEnabled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.ceil
import kotlin.math.max

/**
 * The open rooms last listed, for the rail's Sessions line and the library's page: the finder publishes each list, the
 * others ask again only when it is stale.
 */
object OpenSessions {
    private val _rooms = MutableStateFlow<List<OpenSession>?>(null)
    val rooms: StateFlow<List<OpenSession>?> = _rooms.asStateFlow()
    private var at = 0L

    fun publish(rooms: List<OpenSession>) {
        _rooms.value = rooms
        at = SystemClock.elapsedRealtime()
    }

    suspend fun refreshIfStale(client: CoordinatorClient) {
        if (_rooms.value != null && SystemClock.elapsedRealtime() - at < STALE_MS) return
        client.listSessions().onSuccess(::publish).onFailure {
            if (SystemClock.elapsedRealtime() - at > GONE_MS) _rooms.value = null
        }
    }

    const val STALE_MS = 30_000L
    private const val GONE_MS = 180_000L
}

/**
 * Decodes the player's banner for [frame] and crops it to [cropWidth] as the header changes size.
 * The animated drawable advances on the RenderThread without recomposing the header.
 */
@Composable
internal fun BannerArt(file: File, frame: DpSize, modifier: Modifier = Modifier, animate: Boolean = true, loop: Boolean = false, cropWidth: Dp = frame.width) {
    val banner = rememberBanner(file, frame, animate, loop) ?: return
    banner(modifier, cropWidth)
}

internal typealias BannerLayer = @Composable (Modifier, Dp) -> Unit

@Composable
internal fun rememberBanner(file: File?, frame: DpSize, animate: Boolean, loop: Boolean = false): BannerLayer? {
    if (file == null) return null
    val density = LocalDensity.current
    val target = with(density) { IntSize(frame.width.roundToPx(), frame.height.roundToPx()) }
    val drawable by produceState<Drawable?>(null, file.path, file.lastModified(), target) {
        value = withContext(Dispatchers.IO) { runCatching { decodeBanner(file, target) }.getOrNull() }
    }
    val art = drawable ?: return null
    val started by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val playing = animate && rememberAnimationsEnabled() && started.isAtLeast(Lifecycle.State.STARTED)
    var tick by remember(art) { mutableIntStateOf(0) }
    DisposableEffect(art) {
        val main = Handler(Looper.getMainLooper())
        art.callback = object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) {
                main.post { tick++ }
            }

            override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
                main.postAtTime(what, who, `when`)
            }

            override fun unscheduleDrawable(who: Drawable, what: Runnable) {
                main.removeCallbacks(what, who)
            }
        }
        onDispose {
            (art as? AnimatedImageDrawable)?.stop()
            art.callback = null
            main.removeCallbacksAndMessages(null)
        }
    }
    LaunchedEffect(art, playing, loop) {
        val gif = art as? AnimatedImageDrawable ?: return@LaunchedEffect
        if (loop) gif.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
        if (playing) gif.start() else gif.stop()
    }
    return { modifier, cropWidth ->
        Spacer(modifier.drawBehind {
            @Suppress("UNUSED_EXPRESSION") tick
            val iw = art.intrinsicWidth.coerceAtLeast(1)
            val ih = art.intrinsicHeight.coerceAtLeast(1)
            val scale = max(cropWidth.toPx() / iw, size.height / ih)
            art.setBounds(0, 0, iw, ih)
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.save()
                native.clipRect(0f, 0f, size.width, size.height)
                native.translate((size.width - iw * scale) / 2f, (size.height - ih * scale) / 2f)
                native.scale(scale, scale)
                art.draw(native)
                native.restore()
            }
        })
    }
}

/** Decoded no larger than the cover needs: a phone photo at full size is 48 MB of bitmap for a 600 px strip. */
private fun decodeBanner(file: File, target: IntSize): Drawable =
    ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, info, _ ->
        val w = info.size.width
        val h = info.size.height
        val scale = max(target.width / w.toFloat(), target.height / h.toFloat())
        if (scale < 1f) decoder.setTargetSize(ceil(w * scale).toInt().coerceAtLeast(1), ceil(h * scale).toInt().coerceAtLeast(1))
    }
