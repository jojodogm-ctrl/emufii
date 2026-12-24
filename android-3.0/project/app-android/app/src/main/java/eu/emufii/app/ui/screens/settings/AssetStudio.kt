package eu.emufii.app.ui.screens.settings

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import eu.emufii.app.R
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.GameArt
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.artwork.saveArtworkBitmap
import eu.emufii.app.gameart.ArtCandidate
import eu.emufii.app.gameart.ArtImage
import eu.emufii.app.gameart.bitmap
import eu.emufii.app.gameart.gameAssetGroups
import eu.emufii.app.gameart.gameAssetImages
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.theme.ArtScreen
import eu.emufii.app.theme.ThemeArtLayer
import eu.emufii.app.theme.ThemeArtStore
import eu.emufii.app.theme.ThemeStore
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.library.saveSpine
import eu.emufii.app.ui.wallpaper.PlacedArt
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class AssetStudioState {
    var game by mutableStateOf<Rom?>(null)
    var groups by mutableStateOf<List<ArtCandidate>?>(null)
    var group by mutableStateOf<ArtCandidate?>(null)
    var images by mutableStateOf<List<ArtImage>?>(null)
    var image by mutableStateOf<ArtImage?>(null)
    var gameAt by mutableIntStateOf(0)
    var groupPage by mutableIntStateOf(0)
    var groupFilter by mutableIntStateOf(0)
    var imagePage by mutableIntStateOf(0)
    var layer by mutableStateOf<ThemeArtLayer?>(null)

    fun select(rom: Rom) {
        if (rom == game) return
        game = rom
        groups = null
        groupPage = 0
        groupFilter = 0
        group = null
        images = null
        image = null
    }
}

@Composable
internal fun AssetHome(host: SettingsHost, back: () -> Unit) {
    val theme = assetTheme()
    val store = remember(host) { ThemeArtStore.get(host.context) }
    val layers by store.layers.collectAsStateWithLifecycle()
    FaceHeader(stringResource(R.string.asset_title), stringResource(R.string.asset_library_body), back)
    SettingLine("pick-game", stringResource(R.string.asset_choose_game), SettingGlyph.Gamepad,
        opens = SettingsFace.AssetGamePicker, first = true)
    val placed = layers.filter { it.theme == theme }
    if (placed.isEmpty()) return
    Caption(stringResource(R.string.asset_layers))
    for (layer in placed) {
        val id = "layer-${layer.id}"
        SettingLine(id, layer.label, SettingGlyph.Image, chevron = true, sub = stringResource(layer.screen.label),
            leading = { AsyncImage(store.picture(layer), null, Modifier.size(28.dp)) },
            onClick = {
                host.assets.layer = layer
                host.nav.open(SettingsFace.AssetEditLayer, id)
            })
    }
}

@Composable
internal fun AssetGamePicker(host: SettingsHost, back: () -> Unit) {
    val all = rememberGames(host)
    val games = remember(all) { all.filter { it.console == Console.DS } }
    val state = host.assets
    fun open(index: Int) {
        val rom = games.getOrNull(index) ?: return
        state.gameAt = index
        state.select(rom)
        host.nav.open(SettingsFace.AssetGroups, "assets-game")
    }
    FaceHeader(stringResource(R.string.asset_choose_game), stringResource(R.string.asset_games_body), back)
    GameList(host, games, state.gameAt, { state.gameAt = it }, { open(state.gameAt) }, onTap = ::open)
}

@Composable
internal fun AssetGroups(host: SettingsHost, back: () -> Unit) {
    val state = host.assets
    val rom = state.game ?: return
    val groups by produceState(state.groups, rom) {
        value = state.groups ?: gameAssetGroups(host.context, rom).also { state.groups = it }
    }
    FaceHeader(stringResource(R.string.asset_title), rom.displayName, back)
    val found = groups
    if (found.isNullOrEmpty()) {
        PlateNote(stringResource(if (found == null) R.string.asset_reading else R.string.asset_empty))
        return
    }
    val filters = listOf(stringResource(R.string.asset_all), stringResource(R.string.asset_sprites), stringResource(R.string.asset_textures))
    SettingLine("format", stringResource(R.string.asset_format), SettingGlyph.Grid, first = true,
        cycle = CardCycle(filters[state.groupFilter], state.groupFilter, filters.size, filters) {
            state.groupFilter = (state.groupFilter + it).mod(filters.size)
            state.groupPage = 0
        })
    val list = found.filter { state.groupFilter == 0 || it.texture == (state.groupFilter == 2) }
    if (list.isEmpty()) {
        PlateNote(stringResource(R.string.asset_empty))
        return
    }
    AssetPage(state.groupPage, list.size) { state.groupPage = it }
    for (group in list.drop(state.groupPage * PAGE_SIZE).take(PAGE_SIZE)) {
        SettingLine(group.id, group.tiles.substringAfterLast('/'), if (group.texture) SettingGlyph.Layout else SettingGlyph.Image,
            chevron = true, sub = group.archive ?: group.tiles.substringBeforeLast('/', "").ifEmpty {
                stringResource(if (group.texture) R.string.asset_textures else R.string.asset_sprites)
            },
            onClick = {
                if (state.group != group) {
                    state.group = group
                    state.images = null
                    state.imagePage = 0
                }
                host.nav.open(SettingsFace.AssetImages, group.id)
            })
    }
}

@Composable
internal fun AssetImages(host: SettingsHost, back: () -> Unit) {
    val state = host.assets
    val rom = state.game ?: return
    val group = state.group ?: return
    val loaded by produceState(state.images, rom, group) {
        value = state.images ?: gameAssetImages(host.context, rom, group).also { state.images = it }
    }
    FaceHeader(group.tiles.substringAfterLast('/'), rom.displayName, back)
    val images = loaded
    if (images.isNullOrEmpty()) {
        PlateNote(stringResource(if (images == null) R.string.asset_reading else R.string.asset_empty))
        return
    }
    AssetPage(state.imagePage, images.size) { state.imagePage = it }
    for (image in images.drop(state.imagePage * PAGE_SIZE).take(PAGE_SIZE)) {
        val label = image.label
        SettingLine(image.id, label, SettingGlyph.Image, chevron = true, first = image == images.first(),
            sub = "${image.width} × ${image.height}", leading = { AssetThumbnail(image, Modifier.size(32.dp)) },
            onClick = {
                state.image = image
                host.nav.open(SettingsFace.AssetUse, image.id)
            })
    }
}

@Composable
internal fun AssetUse(host: SettingsHost, back: () -> Unit) {
    val state = host.assets
    val rom = state.game ?: return
    val image = state.image ?: return
    val theme = assetTheme()
    val context = host.context
    val scope = rememberCoroutineScope()
    val saved = stringResource(R.string.asset_saved)
    val failed = stringResource(R.string.asset_save_failed)
    var saving by remember(image) { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val bitmap = image.bitmap()
                try {
                    artworkResult {
                        context.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } == true
                    }.getOrDefault(false)
                } finally {
                    bitmap.recycle()
                }
            }
            if (ok) Notices.success(saved) else Notices.error(failed)
        }
    }

    FaceHeader(image.label, rom.displayName, back)
    AssetThumbnail(image, Modifier.fillMaxWidth().size(104.dp).background(MaterialTheme.colorScheme.surfaceVariant))
    SettingLine("place", stringResource(R.string.asset_place), SettingGlyph.Layout, first = true, chevron = true,
        onClick = {
            state.layer = ThemeArtLayer(image.label, theme)
            host.nav.open(SettingsFace.AssetPlace, "place")
        })
    for (destination in ArtDestination.entries) {
        SettingLine(destination.name, stringResource(destination.label), SettingGlyph.Image, blocked = saving,
            onClick = {
                saving = true
                scope.launch {
                    try {
                        val ok = withContext(Dispatchers.IO) { applyArt(host, rom, image, destination) }
                        if (ok) Notices.success(saved) else Notices.error(failed)
                    } finally {
                        saving = false
                    }
                }
            })
    }
    SettingLine("export", stringResource(R.string.asset_export), SettingGlyph.Download,
        onClick = { export.launch(image.label.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".png") })
}

@Composable
internal fun AssetPlace(host: SettingsHost, back: () -> Unit) {
    val existing = LocalLines.current?.face == SettingsFace.AssetEditLayer
    val initial = host.assets.layer ?: return
    val source = host.assets.image
    val store = remember(host) { ThemeArtStore.get(host.context) }
    val scope = rememberCoroutineScope()
    val layers by store.layers.collectAsStateWithLifecycle()
    var layer by remember(initial) { mutableStateOf(initial) }
    var writing by remember(initial) { mutableStateOf(false) }
    val failed = stringResource(R.string.asset_save_failed)
    val screen = layer.screen
    val bitmap = remember(source, existing) { if (existing) null else source?.bitmap() }
    val model = bitmap ?: store.picture(initial)
    FaceHeader(stringResource(R.string.asset_place), layer.label, back)
    val ratio = if (screen == ArtScreen.Main) 16f / 9f else 1240f / 1080f
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.widthIn(max = 132.dp * ratio).fillMaxWidth().aspectRatio(ratio)
            .clipToBounds().background(MaterialTheme.colorScheme.surfaceVariant)
            .pointerInput(initial.id) {
                detectTapGestures { point ->
                    layer = layer.copy(x = (point.x / size.width).coerceIn(0f, 1f), y = (point.y / size.height).coerceIn(0f, 1f))
                }
            }.pointerInput(initial.id) {
                detectDragGestures { change, delta ->
                    change.consume()
                    layer = layer.copy(x = (layer.x + delta.x / size.width).coerceIn(0f, 1f),
                        y = (layer.y + delta.y / size.height).coerceIn(0f, 1f))
                }
            }) {
            val unit = minOf(maxWidth, maxHeight)
            val others = layers.filter { it.id != layer.id && it.theme == layer.theme && it.screen == screen }
            for (item in others + layer) {
                val side = unit * item.scale
                PlacedArt(item, if (item.id == layer.id) model else store.picture(item),
                    Modifier.offset(maxWidth * item.x - side / 2, maxHeight * item.y - side / 2).size(side))
            }
        }
    }
    val screens = ArtScreen.entries.map { stringResource(it.label) }
    SettingLine("screen", stringResource(R.string.asset_screen), SettingGlyph.Screen, first = true,
        cycle = CardCycle(screens[screen.ordinal], screen.ordinal, screens.size, screens) { step ->
            layer = layer.copy(screen = ArtScreen.entries[(screen.ordinal + step).mod(screens.size)])
        })
    ArtAmount("horizontal", R.string.asset_x, layer.x, 0f) { layer = layer.copy(x = it) }
    ArtAmount("vertical", R.string.asset_y, layer.y, 0f) { layer = layer.copy(y = it) }
    ArtAmount("scale", R.string.asset_scale, layer.scale, 0.05f) { layer = layer.copy(scale = it) }
    SettingLine("save", stringResource(R.string.asset_save), SettingGlyph.Check, blocked = writing, onClick = {
        val current = layer
        writing = true
        scope.launch {
            if (store.put(current, bitmap)) back() else Notices.error(failed)
            writing = false
        }
    })
    if (existing) SettingLine("remove", stringResource(R.string.asset_remove), SettingGlyph.Trash, blocked = writing, onClick = {
        writing = true
        scope.launch {
            if (store.remove(initial)) back() else Notices.error(failed)
            writing = false
        }
    })
}

@Composable
private fun AssetThumbnail(image: ArtImage, modifier: Modifier) {
    val bitmap = remember(image) { image.bitmap().asImageBitmap() }
    Image(bitmap, image.label, modifier, filterQuality = FilterQuality.None)
}

@Composable
private fun AssetPage(page: Int, count: Int, set: (Int) -> Unit) {
    val pages = (count + PAGE_SIZE - 1) / PAGE_SIZE
    if (pages <= 1) return
    val labels = remember(pages) { List(pages) { "${it + 1} / $pages" } }
    SettingLine("page", stringResource(R.string.asset_page), SettingGlyph.List, first = true,
        cycle = CardCycle(labels[page], page, 0) { set((page + it).mod(pages)) })
}

@Composable
private fun ArtAmount(id: String, label: Int, value: Float, minimum: Float, set: (Float) -> Unit) {
    val first = (minimum * 100).roundToInt()
    val percent = (value * 100).roundToInt()
    SettingLine(id, stringResource(label), SettingGlyph.Sliders,
        cycle = CardCycle("$percent%", percent / 5, 0) { step ->
            set((percent + step * 5).coerceIn(first, 100) / 100f)
        })
}

@Composable
private fun assetTheme(): String {
    val mix by ThemeStore.mix.collectAsStateWithLifecycle()
    return ThemeArtStore.backdrop(mix)
}

private enum class ArtDestination(val label: Int) {
    Cover(R.string.studio_tab_cover), Banner(R.string.studio_tab_banner), Logo(R.string.studio_tab_logo),
    Spine(R.string.studio_tab_spine),
}

private fun applyArt(host: SettingsHost, rom: Rom, image: ArtImage, destination: ArtDestination): Boolean {
    val context = host.context
    val bitmap = image.bitmap()
    return try {
        if (destination == ArtDestination.Spine) return saveSpine(context, rom, bitmap)
        val file = File(context.filesDir, "art/game-asset-${UUID.randomUUID()}.webp")
        if (!saveArtworkBitmap(file, bitmap, 100)) return false
        val url = android.net.Uri.fromFile(file).toString()
        when (destination) {
            ArtDestination.Cover -> ArtworkStore(context).choose(rom, url)
            ArtDestination.Banner -> GameArt.chooseHero(context, rom, url)
            ArtDestination.Logo -> GameArt.chooseLogo(context, rom, url)
            ArtDestination.Spine -> Unit
        }
        true
    } finally {
        bitmap.recycle()
    }
}

private val ArtImage.label get() = id.substringAfter('#', "").ifEmpty { id.substringAfterLast('/') }
private val ArtScreen.label get() = if (this == ArtScreen.Main) R.string.asset_main_screen else R.string.asset_panel_screen
private const val PAGE_SIZE = 8
