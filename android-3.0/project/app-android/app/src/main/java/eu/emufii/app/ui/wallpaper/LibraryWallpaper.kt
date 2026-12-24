package eu.emufii.app.ui.wallpaper

import android.net.Uri
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.notify.AppForeground
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.settings.WallpaperSource
import eu.emufii.app.ui.MotionHold
import eu.emufii.app.ui.SplashGate
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.sky.BannerArt
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme

@Composable
internal fun SingleScreenWallpaper(shelfTop: Dp = 0.dp, still: Boolean = false) {
    val onShelf = shelfTop > 0.dp
    val opacity = when {
        LocalEmufiiOledTheme.current -> if (onShelf) 0.28f else 0.22f
        LocalEmufiiDarkTheme.current -> if (onShelf) 0.40f else 0.28f
        else -> if (onShelf) 0.55f else 0.36f
    }
    val frame = if (onShelf) Modifier
        .padding(top = shelfTop)
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val fade = Brush.verticalGradient(
                0f to Color.Transparent, 0.18f to Color.Black, 1f to Color.Black,
            )
            onDrawWithContent {
                drawContent()
                drawRect(fade, blendMode = BlendMode.DstIn)
            }
        } else Modifier
    LibraryWallpaper(opacity, frame, still = still)
}

@Composable
internal fun LibraryWallpaper(
    opacity: Float, modifier: Modifier = Modifier, opaqueRoom: Boolean = false, still: Boolean = false, room: (@Composable (Float) -> Unit)? = null,
) {
    val context = LocalContext.current
    val settings = remember(context) { SettingsStore.get(context) }
    val selected by settings.libraryWallpaper.collectAsStateWithLifecycle()
    val source = selected
    if (source == null) {
        room?.invoke(1f)
        return
    }
    val file = (source as? WallpaperSource.Custom)?.file
    val visible by AppForeground.launcherVisible.collectAsStateWithLifecycle()
    val animate = visible && !still && !SplashGate.pending && !MotionHold.held
    if (file == null || file.extension == "mp4") {
        val uri = if (file == null) {
            val resource = when {
                LocalEmufiiOledTheme.current -> R.raw.emufii_wallpaper_loop_oled
                LocalEmufiiDarkTheme.current -> R.raw.emufii_wallpaper_loop_dark
                else -> R.raw.emufii_wallpaper_loop
            }
            remember(context, resource) { Uri.parse("android.resource://${context.packageName}/$resource") }
        } else remember(file) { Uri.fromFile(file) }
        key(uri) {
            if (opaqueRoom && room != null && file == null) {
                var ready by remember { mutableStateOf(false) }
                // The opaque room at 1 - opacity over the video gives the same blend on the display compositor.
                WallpaperVideo(uri, 1f, animate && rememberAnimationsEnabled(), modifier.fillMaxSize(), underlayReady = { ready = it })
                room(if (ready) 1f - opacity else 1f)
            } else {
                room?.invoke(1f)
                WallpaperVideo(uri, opacity, animate && rememberAnimationsEnabled(), modifier.fillMaxSize())
            }
        }
    } else key(file) {
        room?.invoke(1f)
        BoxWithConstraints(modifier.fillMaxSize()) {
            BannerArt(
                file = file,
                frame = DpSize(maxWidth, maxHeight),
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = opacity
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
                animate = animate,
                loop = true,
            )
        }
    }
}
