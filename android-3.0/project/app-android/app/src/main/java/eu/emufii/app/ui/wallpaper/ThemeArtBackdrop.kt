package eu.emufii.app.ui.wallpaper

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import eu.emufii.app.theme.ArtScreen
import eu.emufii.app.theme.ThemeArtLayer
import eu.emufii.app.theme.ThemeArtStore
import eu.emufii.app.theme.ThemePart
import eu.emufii.app.theme.ThemeStore

@Composable
internal fun ThemeArtBackdrop(screen: ArtScreen) {
    val context = LocalContext.current
    val store = remember(context) { ThemeArtStore.get(context) }
    val layers by store.layers.collectAsStateWithLifecycle()
    if (layers.isEmpty()) return
    val mix by ThemeStore.mix.collectAsStateWithLifecycle()
    val theme = mix[ThemePart.BACKDROP] ?: ThemeStore.DEFAULT_ID
    val shown = layers.filter { it.theme == theme && it.screen == screen }
    if (shown.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width = maxWidth
        val height = maxHeight
        for (layer in shown) key(layer.id) {
            PlacedArt(layer, store.picture(layer), Modifier
                .offset(width * layer.x - minOf(width, height) * layer.scale / 2,
                    height * layer.y - minOf(width, height) * layer.scale / 2)
                .size(minOf(width, height) * layer.scale))
        }
    }
}

@Composable
internal fun PlacedArt(layer: ThemeArtLayer, model: Any, modifier: Modifier) {
    AsyncImage(model, layer.label, modifier, filterQuality = FilterQuality.None)
}
