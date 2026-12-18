package eu.emufii.app.ui.wallpaper

import android.graphics.Matrix
import android.net.Uri
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.max

/** ExoPlayer rather than MediaPlayer: MediaPlayer seeks back to 0 at the end of each loop and freezes a beat there. */
@OptIn(UnstableApi::class)
@Composable
internal fun WallpaperVideo(
    uri: Uri, opacity: Float, playing: Boolean, modifier: Modifier = Modifier, underlayReady: ((Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context)
            // ExoPlayer's default read-ahead is 50 s, on the Java heap: a high-bitrate clip would cost tens of MB for a local file.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(1_000, 3_000, 250, 500).build())
            .build()
            .apply {
                trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(uri))
            }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    // Embedded cores run in this process: a stopped player hands the decoder and its buffers back to the game.
    LifecycleStartEffect(player) {
        player.prepare()
        onStopOrDispose { player.stop() }
    }
    SideEffect { player.playWhenReady = playing }
    if (underlayReady != null) {
        val ready by rememberUpdatedState(underlayReady)
        DisposableEffect(player) {
            val listener = object : Player.Listener {
                override fun onRenderedFirstFrame() = ready(true)
            }
            player.addListener(listener)
            onDispose { player.removeListener(listener) }
        }
        AndroidView(
            factory = { viewContext ->
                SurfaceView(viewContext).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = Unit
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                        override fun surfaceDestroyed(holder: SurfaceHolder) = ready(false)
                    })
                    player.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
                    player.setVideoSurfaceView(this)
                }
            },
            modifier = modifier,
            onRelease = { player.clearVideoSurfaceView(it) },
        )
        return
    }
    AndroidView(
        factory = { viewContext ->
            TextureView(viewContext).apply {
                isOpaque = false
                player.setVideoTextureView(this)
                addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> cover(player.videoSize) }
                player.addListener(object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: VideoSize) = cover(videoSize)
                })
            }
        },
        modifier = modifier,
        update = { it.alpha = opacity },
    )
}

/** Cropped to cover, like BannerArt: a TextureView stretches its frames to its bounds. */
private fun TextureView.cover(size: VideoSize) {
    val w = size.width * size.pixelWidthHeightRatio
    val h = size.height.toFloat()
    if (w <= 0f || h <= 0f || width == 0 || height == 0) return
    val scale = max(width / w, height / h)
    setTransform(Matrix().apply { setScale(w * scale / width, h * scale / height, width / 2f, height / 2f) })
}
