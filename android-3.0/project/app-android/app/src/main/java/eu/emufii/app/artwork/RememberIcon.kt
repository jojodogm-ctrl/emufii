package eu.emufii.app.artwork

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import eu.emufii.app.library.Rom
import eu.emufii.app.settings.SettingsStore

/** [embedded] is pixel art scaled without smoothing; [remote] is smoothed. */
data class TileArt(
    val remote: String?,
    val embedded: java.io.File?,
) {
    val isPixelArt: Boolean get() = remote == null
    val model: Any? get() = remote ?: embedded

    val fitsWhole: Boolean get() = isPixelArt
}

@Composable
fun rememberTileArt(rom: Rom): State<TileArt> {
    val context = LocalContext.current
    val store = remember(context) { ArtworkStore(context.applicationContext) }
    val settings = remember(context) { SettingsStore.get(context) }
    val apiKey by settings.steamGridDbKey.collectAsStateWithLifecycle()
    val revision by ArtworkStore.revision.collectAsStateWithLifecycle()
    val iiDbRevision by IiDb.keyRevision.collectAsStateWithLifecycle()
    val state = remember(rom.libraryKey, apiKey, iiDbRevision) {
        mutableStateOf(resolvedArt[rom.uri] ?: TileArt(null, rom.iconFile))
    }

    LaunchedEffect(rom.libraryKey, apiKey, revision, iiDbRevision) {
        val lookupVersion = settings.steamGridDbLookupVersion(apiKey) ?: return@LaunchedEffect
        val primary = artworkResult { store.primaryTileIconUrl(rom, apiKey) }.getOrNull()
        val remote = primary ?: IiDb.tile(context, rom)
        settings.withCurrentSteamGridDbVersion(lookupVersion) {
            IiDb.withCurrentKeyRevision(iiDbRevision) {
                if (primary == null) resolvedArt.remove(rom.uri) else keepTileArt(rom, primary)
                state.value = TileArt(remote, rom.iconFile)
            }
        }
    }
    return state
}

private val resolvedArt = java.util.concurrent.ConcurrentHashMap<android.net.Uri, TileArt>()

internal fun knownTileArt(uri: android.net.Uri): TileArt? = resolvedArt[uri]

internal fun clearKnownTileArt() = resolvedArt.clear()

/** A cover found ahead of the tile, by the launch's pass over the library. */
internal fun keepTileArt(rom: Rom, url: String) {
    resolvedArt[rom.uri] = TileArt(url, rom.iconFile)
}

/** The cover the last launch found, before this one has looked: never over one already found. */
internal fun seedTileArt(uri: android.net.Uri, url: String) {
    resolvedArt.putIfAbsent(uri, TileArt(url, null))
}
