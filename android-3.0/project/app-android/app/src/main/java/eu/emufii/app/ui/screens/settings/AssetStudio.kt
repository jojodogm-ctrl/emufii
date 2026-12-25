package eu.emufii.app.ui.screens.settings

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import eu.emufii.app.gameart.dsModelFiles
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import eu.emufii.app.gameart.gameAssetGroups
import eu.emufii.app.gameart.gameAssetImages
import eu.emufii.app.library.Rom
import eu.emufii.app.theme.replaceMotion
import eu.emufii.app.theme.ArtMotion
import eu.emufii.app.ui.wallpaper.FrameStrip
import eu.emufii.app.theme.ArtScreen
import eu.emufii.app.theme.ArtSurface
import eu.emufii.app.theme.ThemeArtAsset
import eu.emufii.app.theme.ThemeArtLayer
import eu.emufii.app.theme.ThemeArtStore
import eu.emufii.app.theme.ThemeStore
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.library.HomePages
import eu.emufii.app.ui.screens.library.saveSpine
import eu.emufii.app.ui.wallpaper.ArtScenePreview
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
    var ruleId by mutableStateOf<String?>(null)
    var draft by mutableStateOf<ThemeArtLayer?>(null)
    var demo by mutableIntStateOf(0)
    var gameAt by mutableIntStateOf(0)
    var groupPage by mutableIntStateOf(0)
    var groupFilter by mutableIntStateOf(0)
    var imagePage by mutableIntStateOf(0)
    var layer by mutableStateOf<ThemeArtLayer?>(null)
    var bankAsset by mutableStateOf<ThemeArtAsset?>(null)
    var bankGame by mutableStateOf<Rom?>(null)
    var bankGameAt by mutableIntStateOf(0)
    var bankPage by mutableIntStateOf(0)
    var bankFilter by mutableIntStateOf(0)
    var targetGame by mutableStateOf<Rom?>(null)
    var dump by mutableStateOf<TileDump?>(null)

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
    val project by store.project.collectAsStateWithLifecycle()
    val placed = project.layers.filter { it.theme == theme }
    var painting by remember { mutableStateOf(false) }
    if (painting) PaintStudio(host) { painting = false }
    FaceHeader(stringResource(R.string.asset_workshop), null, back)
    SettingLine("paint", stringResource(R.string.paint_open), SettingGlyph.Layout, first = true,
        onClick = { painting = true })
    SettingLine("resources", stringResource(R.string.rack_resources), SettingGlyph.Grid,
        sub = stringResource(R.string.rack_resources_body), value = project.assets.size.toString(),
        opens = SettingsFace.Resources)
    SettingLine("scene", stringResource(R.string.rack_scene), SettingGlyph.Layout,
        sub = stringResource(R.string.rack_scene_body), value = placed.size.toString(), opens = SettingsFace.Scene)
    SettingLine("events", stringResource(R.string.rack_events), SettingGlyph.Clock,
        sub = stringResource(R.string.rack_events_body), opens = SettingsFace.Events)
    SettingLine("behaviors", stringResource(R.string.rack_behaviors), SettingGlyph.Motion,
        sub = stringResource(R.string.rack_behaviors_body), opens = SettingsFace.Behaviors)
}

@Composable
internal fun ResourceHome(host: SettingsHost, back: () -> Unit) {
    val project by ThemeArtStore.get(host.context).project.collectAsStateWithLifecycle()
    FaceHeader(stringResource(R.string.rack_resources), null, back)
    SettingLine("pick-game", stringResource(R.string.asset_choose_game), SettingGlyph.Gamepad,
        opens = SettingsFace.AssetGamePicker, first = true)
    SettingLine("bank", stringResource(R.string.asset_bank), SettingGlyph.Grid,
        opens = SettingsFace.AssetBank, value = project.assets.size.toString())
    SettingLine("tools", stringResource(R.string.rack_tools), SettingGlyph.Folder, opens = SettingsFace.AssetTools)
}

@Composable
internal fun SceneHome(host: SettingsHost, back: () -> Unit) {
    val theme = assetTheme()
    val store = remember(host) { ThemeArtStore.get(host.context) }
    val project by store.project.collectAsStateWithLifecycle()
    FaceHeader(stringResource(R.string.rack_scene), stringResource(R.string.rack_scene_body), back)
    val placed = project.layers.filter { it.theme == theme }.sortedBy { it.order }
    SettingLine("add", stringResource(R.string.rack_add), SettingGlyph.Grid, first = true, opens = SettingsFace.AssetBank)
    if (placed.isNotEmpty()) {
        val views = placed.map { Triple(it.screen, it.surface, it.game) }.distinct()
        val chosen = placed.find { it.id == host.assets.ruleId } ?: placed.first()
        var view by remember(views) { mutableStateOf(Triple(chosen.screen, chosen.surface, chosen.game)) }
        val visible = placed.filter { it.screen == view.first && it.surface == view.second && (it.game == null || it.game == view.third) }
        val ratio = if (view.first == ArtScreen.Main) 16f / 9f else 1240f / 1080f
        SettingLine("view", stringResource(R.string.asset_surface), SettingGlyph.Screen, cycle = artCycle(views, view, {
            stringResource(it.first.label) + " · " + stringResource(it.second.label) + if (it.third != null) " · " + it.third else ""
        }) { view = it })
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val scene = visible.mapNotNull { item -> project.asset(item.asset)?.let { item to store.picture(it) } }
            ArtScenePreview(scene, Modifier.widthIn(max = 144.dp * ratio).fillMaxWidth().aspectRatio(ratio)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .pointerInput(visible) {
                    detectTapGestures { point ->
                        val hit = visible.asReversed().firstOrNull {
                            val radius = minOf(size.width, size.height) * it.scale / 2f
                            it.fill || kotlin.math.abs(point.x - it.x * size.width) <= radius &&
                                kotlin.math.abs(point.y - it.y * size.height) <= radius
                        } ?: return@detectTapGestures
                        host.assets.ruleId = hit.id
                        host.assets.layer = hit
                        host.assets.targetGame = null
                        host.nav.open(SettingsFace.AssetEditLayer, "layer-${hit.id}")
                    }
                }, editing = true)
        }
    }
    val scope = rememberCoroutineScope()
    val winter = stringResource(R.string.asset_winter)
    val flake = stringResource(R.string.asset_winter_flake)
    val snow = stringResource(R.string.asset_winter_snow)
    val burst = stringResource(R.string.asset_winter_burst)
    val badge = stringResource(R.string.asset_winter_badge)
    val failure = stringResource(R.string.asset_save_failed)
    val screen = if (eu.emufii.app.ui.dual.dualScreen()) ArtScreen.Panel else ArtScreen.Main
    var adding by remember { mutableStateOf(false) }
    SettingLine("polar-scene", stringResource(R.string.polar_night), SettingGlyph.Magic, blocked = adding,
        sub = stringResource(R.string.polar_body), onClick = {
            adding = true
            scope.launch {
                try {
                    if (store.installPolar(theme, screen)) host.leave() else Notices.error(failure)
                } finally {
                    adding = false
                }
            }
        })
    SettingLine("winter-scene", winter, SettingGlyph.Magic, blocked = adding,
        sub = stringResource(R.string.asset_winter_body), onClick = {
            adding = true
            scope.launch {
                try {
                    if (store.installWinter(theme, screen, flake, snow, burst, badge)) host.leave()
                    else Notices.error(failure)
                } finally {
                    adding = false
                }
            }
        })
    if (placed.isEmpty()) return
    Caption(stringResource(R.string.asset_layers))
    for (layer in placed) {
        val id = "layer-${layer.id}"
        val asset = project.asset(layer.asset) ?: continue
        SettingLine(id, layer.label, SettingGlyph.Image, chevron = true,
            sub = stringResource(layer.screen.label) + " / " + stringResource(layer.surface.label),
            leading = {
                if (asset.ext == "wav") SettingGlyphIcon(SettingGlyph.Sound, eu.emufii.app.ui.theme.accentUi())
                else if (asset.ext == "obj") eu.emufii.app.ui.wallpaper.ModelArt(store.picture(asset), Modifier.size(28.dp))
                else AsyncImage(store.picture(asset), null, Modifier.size(28.dp))
            },
            onClick = {
                host.assets.ruleId = layer.id
                host.assets.layer = layer
                host.assets.targetGame = null
                host.nav.open(SettingsFace.AssetEditLayer, id)
            })
    }
}

@Composable
internal fun AssetGamePicker(host: SettingsHost, back: () -> Unit) {
    val games = rememberGames(host)
    val state = host.assets
    fun open(index: Int) {
        val rom = games.getOrNull(index) ?: return
        state.gameAt = index
        state.select(rom)
        host.nav.open(SettingsFace.AssetGroups, "assets-game")
    }
    FaceHeader(stringResource(R.string.asset_choose_game), stringResource(R.string.asset_game_workshop_body), back)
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
    SettingLine("artworks", stringResource(R.string.asset_artworks), SettingGlyph.Image, opens = SettingsFace.AssetArtworks, first = true)
    if (rom.console == eu.emufii.app.library.Console.DS) {
        SettingLine("sounds", stringResource(R.string.rack_sounds), SettingGlyph.Sound, opens = SettingsFace.AssetSounds)
    }
    val found = groups
    if (found.isNullOrEmpty()) {
        PlateNote(stringResource(if (found == null) R.string.asset_reading else R.string.asset_empty_formats))
        return
    }
    val filters = listOf(stringResource(R.string.asset_all), stringResource(R.string.asset_sprites),
        stringResource(R.string.asset_textures), stringResource(R.string.asset_models), stringResource(R.string.rack_animation))
    SettingLine("format", stringResource(R.string.asset_format), SettingGlyph.Grid, first = true,
        cycle = CardCycle(filters[state.groupFilter], state.groupFilter, filters.size, filters) {
            state.groupFilter = (state.groupFilter + it).mod(filters.size)
            state.groupPage = 0
        })
    val list = found.filter {
        val model = it.tiles.endsWith(".nsbmd", ignoreCase = true)
        when (state.groupFilter) {
            1 -> !it.texture
            2 -> it.texture && !model
            3 -> model
            4 -> it.animation != null
            else -> true
        }
    }
    if (list.isEmpty()) {
        PlateNote(stringResource(R.string.asset_empty))
        return
    }
    AssetPage(state.groupPage, list.size) { state.groupPage = it }
    for (group in list.drop(state.groupPage * ASSET_PAGE_SIZE).take(ASSET_PAGE_SIZE)) {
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
    var raw by remember(group) { mutableStateOf(false) }
    val loaded by produceState<List<ArtImage>?>(state.images, rom, group, raw) {
        if (raw) {
            value = null
            value = gameAssetImages(host.context, rom, group.copy(cells = null))
        } else value = state.images ?: gameAssetImages(host.context, rom, group).also { state.images = it }
    }
    FaceHeader(group.tiles.substringAfterLast('/'), rom.displayName, back)
    if (group.cells != null) {
        SettingLine("raw-tiles", stringResource(R.string.asset_raw_tiles), SettingGlyph.Grid, toggle = raw, first = true,
            onClick = { state.imagePage = 0; raw = !raw })
    }
    if (group.tiles.endsWith(".nsbmd", ignoreCase = true)) DsModelExport(host, rom, group)
    val images = loaded
    if (images.isNullOrEmpty()) {
        PlateNote(stringResource(if (images == null) R.string.asset_reading else R.string.asset_empty))
        return
    }
    val page = state.imagePage.coerceIn(0, (images.size - 1) / ASSET_PAGE_SIZE)
    AssetPage(page, images.size) { state.imagePage = it }
    AssetGrid(images.drop(page * ASSET_PAGE_SIZE).take(ASSET_PAGE_SIZE)) { image ->
        val label = image.label
        SettingLine(image.id, label, SettingGlyph.Image, chevron = true, first = image == images.first(),
            sub = "${image.width} × ${image.height}", tile = { AssetThumbnail(image, Modifier.size(58.dp)) },
            preview = { AssetThumbnail(image, Modifier.size(140.dp)) },
            onClick = {
                state.image = image
                host.nav.open(SettingsFace.AssetUse, image.id)
            })
    }
}

@Composable
private fun DsModelExport(host: SettingsHost, rom: Rom, group: ArtCandidate) {
    val context = host.context
    val saved = stringResource(R.string.asset_saved)
    val failed = stringResource(R.string.asset_save_failed)
    SettingLine("model", stringResource(R.string.asset_export_ds_model), SettingGlyph.Download, first = true, onClick = {
        val label = group.tiles.substringAfterLast('/').substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_")
        host.workshopDocument(WorkshopDocument.Zip, "$label.zip") { files ->
            val uri = files.first()
            val ok = withContext(Dispatchers.IO) {
                val modelFiles = dsModelFiles(context, rom, group)
                modelFiles.isNotEmpty() && artworkResult {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        ZipOutputStream(out).use { zip ->
                            for ((name, data) in modelFiles) {
                                zip.putNextEntry(ZipEntry(name.replace(Regex("[^A-Za-z0-9._-]"), "_")))
                                zip.write(data)
                                zip.closeEntry()
                            }
                        }
                    } != null
                }.getOrDefault(false)
            }
            if (ok) Notices.success(saved) else Notices.error(failed)
        }
    })
}

@Composable
internal fun AssetUse(host: SettingsHost, back: () -> Unit) {
    val state = host.assets
    val rom = state.game ?: return
    val image = state.image ?: return
    val theme = assetTheme()
    val context = host.context
    val store = remember(context) { ThemeArtStore.get(context) }
    val scope = rememberCoroutineScope()
    val saved = stringResource(R.string.asset_saved)
    val failed = stringResource(R.string.asset_save_failed)
    var saving by remember(image) { mutableStateOf(false) }
    FaceHeader(image.label, rom.displayName, back)
    AssetThumbnail(image, Modifier.fillMaxWidth().size(104.dp).background(MaterialTheme.colorScheme.surfaceVariant))
    val onPage = stringResource(R.string.asset_on_page_now)
    val full = stringResource(R.string.page_add_full)
    fun keep(then: (ThemeArtAsset) -> Unit) {
        saving = true
        scope.launch {
            try {
                val bitmap = image.bitmap()
                val savedAsset = try {
                    store.keep(image.label, rom.displayName, "${rom.uri}:${rom.size}:${image.id}", bitmap, image.ticks)
                } finally {
                    bitmap.recycle()
                }
                if (savedAsset == null) Notices.error(failed) else then(savedAsset)
            } finally {
                saving = false
            }
        }
    }
    SettingLine("place", stringResource(R.string.asset_place), SettingGlyph.Layout, first = true, chevron = true, blocked = saving,
        onClick = {
            keep { asset ->
                state.layer = ThemeArtLayer(asset.label, theme, asset = asset.id)
                state.targetGame = rom
                host.nav.open(SettingsFace.AssetPlace, "place")
            }
        })
    SettingLine("page", stringResource(R.string.asset_put_on_page), SettingGlyph.Grid, blocked = saving,
        onClick = { keep { if (HomePages.pin(it.id, rom.preferenceKey)) Notices.success(onPage) else Notices.error(full) } })
    SettingLine("keep", stringResource(R.string.asset_keep_in_bank), SettingGlyph.Download, blocked = saving,
        onClick = { keep { Notices.success(saved) } })
    for (destination in ArtDestination.entries) {
        SettingLine(destination.name, stringResource(destination.label), SettingGlyph.Image, blocked = saving,
            onClick = {
                saving = true
                scope.launch {
                    try {
                        val ok = withContext(Dispatchers.IO) {
                            val bitmap = image.bitmap()
                            try { applyArt(host, rom, bitmap, destination) } finally { bitmap.recycle() }
                        }
                        if (ok) Notices.success(saved) else Notices.error(failed)
                    } finally {
                        saving = false
                    }
                }
            })
    }
    SettingLine("export", stringResource(R.string.asset_export), SettingGlyph.Download, onClick = {
        val label = image.label.replace(Regex("[^A-Za-z0-9._-]"), "_")
        host.workshopDocument(WorkshopDocument.Png, "$label.png") { files ->
            val ok = withContext(Dispatchers.IO) {
                val bitmap = image.bitmap()
                try {
                    artworkResult {
                        context.contentResolver.openOutputStream(files.first())?.use {
                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                        } == true
                    }.getOrDefault(false)
                } finally {
                    bitmap.recycle()
                }
            }
            if (ok) Notices.success(saved) else Notices.error(failed)
        }
    })
}

@Composable
internal fun AssetPlace(host: SettingsHost, back: () -> Unit) {
    val existing = LocalLines.current?.face == SettingsFace.AssetEditLayer
    val initial = host.assets.layer ?: return
    val store = remember(host) { ThemeArtStore.get(host.context) }
    val scope = rememberCoroutineScope()
    val project by store.project.collectAsStateWithLifecycle()
    var layer by remember(initial) { mutableStateOf(initial) }
    val undo = remember(initial) { mutableStateListOf<ThemeArtLayer>() }
    val redo = remember(initial) { mutableStateListOf<ThemeArtLayer>() }
    fun checkpoint() {
        if (undo.size == 32) undo.removeAt(0)
        undo.add(layer)
        redo.clear()
    }
    fun change(next: ThemeArtLayer) {
        if (next != layer) {
            checkpoint()
            layer = next
        }
    }
    var writing by remember(initial) { mutableStateOf(false) }
    val failed = stringResource(R.string.asset_save_failed)
    val screen = layer.screen
    val asset = project.asset(initial.asset) ?: return
    var replay by remember(initial) { mutableIntStateOf(0) }
    FaceHeader(stringResource(R.string.asset_place), layer.label, back)
    ShareDraft(host, layer, replay)
    val ratio = if (screen == ArtScreen.Main) 16f / 9f else 1240f / 1080f
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.widthIn(max = 132.dp * ratio).fillMaxWidth().aspectRatio(ratio)
            .clipToBounds().background(MaterialTheme.colorScheme.surfaceVariant)
            .pointerInput(initial.id) {
                detectTapGestures { point ->
                    change(layer.copy(x = (point.x / size.width).coerceIn(0f, 1f), y = (point.y / size.height).coerceIn(0f, 1f)))
                }
            }.pointerInput(initial.id) {
                detectDragGestures(onDragStart = { checkpoint() }) { change, delta ->
                    change.consume()
                    layer = layer.copy(x = (layer.x + delta.x / size.width).coerceIn(0f, 1f),
                        y = (layer.y + delta.y / size.height).coerceIn(0f, 1f))
                }
            }) {
            val others = project.layers.filter {
                it.id != layer.id && it.theme == layer.theme && it.screen == screen && it.surface == layer.surface &&
                    (it.game == null || it.game == layer.game)
            }
            val shown = (others + layer).sortedBy { it.order }.mapNotNull { item ->
                project.asset(item.asset)?.let { item to store.picture(it) }
            }
            ArtScenePreview(shown, preview = replay, editing = true)
        }
    }
    val screens = ArtScreen.entries.map { stringResource(it.label) }
    SettingLine("screen", stringResource(R.string.asset_screen), SettingGlyph.Screen, first = true,
        cycle = CardCycle(screens[screen.ordinal], screen.ordinal, screens.size, screens) { step ->
            change(layer.copy(screen = ArtScreen.entries[(screen.ordinal + step).mod(screens.size)]))
        })
    SettingLine("surface", stringResource(R.string.asset_surface), SettingGlyph.Layout,
        cycle = artCycle(ArtSurface.entries, layer.surface, { stringResource(it.label) }) {
            change(layer.copy(surface = it, motion = if (layer.motion == ArtMotion.Burst &&
                (it == ArtSurface.Card || it == ArtSurface.Page)) ArtMotion.Still else layer.motion))
        })
    val target = host.assets.targetGame
    if (target != null || layer.game != null) {
        SettingLine("game", stringResource(R.string.asset_game_visibility), SettingGlyph.Gamepad,
            sub = target?.displayName, toggle = layer.game != null, onClick = {
                change(layer.copy(game = if (layer.game == null) target?.preferenceKey else null))
            })
    }
    if (asset.ext != "obj" && asset.ext != "wav" && asset.ticks.isEmpty()) {
        SettingLine("fill", stringResource(R.string.polar_fill), SettingGlyph.Screen, toggle = layer.fill,
            onClick = { change(layer.copy(fill = !layer.fill)) })
    }
    if (!layer.fill) {
        val anchor = artAnchors.indexOfFirst { it.x == layer.x && it.y == layer.y }.takeIf { it >= 0 } ?: 0
        SettingLine("anchor", stringResource(R.string.asset_anchor), SettingGlyph.Grid,
            cycle = artCycle(artAnchors, artAnchors[anchor], { stringResource(it.label) }) {
                change(layer.copy(x = it.x, y = it.y))
            })
        ArtAmount("horizontal", R.string.asset_x, layer.x, 0f) { change(layer.copy(x = it)) }
        ArtAmount("vertical", R.string.asset_y, layer.y, 0f) { change(layer.copy(y = it)) }
        ArtAmount("scale", R.string.asset_scale, layer.scale, 0.05f) { change(layer.copy(scale = it)) }
    }
    val layerOrder = layer.order
    SettingLine("order", stringResource(R.string.asset_layer_order), SettingGlyph.Layout,
        cycle = CardCycle(layerOrder.toString(), layerOrder + 50, 0) { delta ->
            change(layer.copy(order = (layerOrder + delta).coerceIn(-50, 50)))
        })
    if (!layer.fill && asset.ext != "wav") {
        SettingLine("motion", stringResource(R.string.asset_motion), SettingGlyph.Motion,
            cycle = artCycle(ArtMotion.entries.filter {
                (asset.ext != "obj" && asset.ticks.isEmpty() || it != ArtMotion.Snow && it != ArtMotion.Burst) &&
                    (it != ArtMotion.Burst || layer.surface == ArtSurface.Background || layer.surface == ArtSurface.Foreground)
            },
                layer.motion, { stringResource(it.label) }) {
                change(layer.replaceMotion(it))
                replay++
            })
        if (layer.motion != ArtMotion.Still) {
            SettingLine("duration", stringResource(R.string.asset_duration), SettingGlyph.Clock,
                cycle = CardCycle("${layer.duration} ms", layer.duration / 100, 0) { delta ->
                    change(layer.copy(duration = (layer.duration + delta * 100).coerceIn(200, 3000)))
                })
            if (layer.motion == ArtMotion.Snow || layer.motion == ArtMotion.Burst) {
                SettingLine("particles", stringResource(R.string.asset_intensity), SettingGlyph.Magic,
                    cycle = CardCycle(layer.intensity.toString(), layer.intensity, 0) { delta ->
                        change(layer.copy(intensity = (layer.intensity + delta).coerceIn(2, 32)))
                    })
            }
            SettingLine("preview-animation", stringResource(R.string.asset_preview_motion), SettingGlyph.Eye, onClick = { replay++ })
        }
    }
    SettingLine("undo", stringResource(R.string.asset_undo), SettingGlyph.Refresh, blocked = undo.isEmpty(), onClick = {
        val last = undo.removeLastOrNull() ?: return@SettingLine
        redo.add(layer)
        layer = last
    })
    SettingLine("redo", stringResource(R.string.asset_redo), SettingGlyph.Refresh, blocked = redo.isEmpty(), onClick = {
        val next = redo.removeLastOrNull() ?: return@SettingLine
        undo.add(layer)
        layer = next
    })
    fun save(done: () -> Unit) {
        val current = layer
        writing = true
        scope.launch {
            try {
                if (store.put(current)) {
                    host.assets.ruleId = current.id
                    done()
                } else Notices.error(failed)
            } finally {
                writing = false
            }
        }
    }
    SettingLine("save", stringResource(R.string.asset_save), SettingGlyph.Check, blocked = writing, onClick = {
        save {
            if (host.nav.face == SettingsFace.AssetBankPlace || host.nav.face == SettingsFace.AssetBankGamePlace) {
                host.nav.finishPlacement()
            } else back()
        }
    })
    SettingLine("show-in-library", stringResource(R.string.asset_save_and_preview), SettingGlyph.Eye,
        blocked = writing, onClick = { save(host.leave) })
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
    if (image.ticks.isEmpty()) Image(bitmap, image.label, modifier, filterQuality = FilterQuality.None)
    else FrameStrip(bitmap, image.ticks, modifier, eu.emufii.app.ui.rememberAnimationsEnabled())
}

@Composable
internal fun AssetPage(page: Int, count: Int, set: (Int) -> Unit) {
    val pages = (count + ASSET_PAGE_SIZE - 1) / ASSET_PAGE_SIZE
    if (pages <= 1) return
    val labels = remember(pages) { List(pages) { "${it + 1} / $pages" } }
    SettingLine("page", stringResource(R.string.asset_page), SettingGlyph.List, first = true,
        cycle = CardCycle(labels[page.coerceIn(labels.indices)], page, 0) { set((page + it).mod(pages)) })
}

@Composable
internal fun ArtAmount(id: String, label: Int, value: Float, minimum: Float, set: (Float) -> Unit) {
    val first = (minimum * 100).roundToInt()
    val percent = (value * 100).roundToInt()
    SettingLine(id, stringResource(label), SettingGlyph.Sliders,
        cycle = CardCycle("$percent%", percent / 5, 0) { step ->
            set((percent + step * 5).coerceIn(first, 100) / 100f)
        })
}

@Composable
internal fun assetTheme(): String {
    val mix by ThemeStore.mix.collectAsStateWithLifecycle()
    return ThemeArtStore.backdrop(mix)
}

internal enum class ArtDestination(val label: Int) {
    Cover(R.string.studio_tab_cover), Banner(R.string.studio_tab_banner), Logo(R.string.studio_tab_logo),
    Spine(R.string.studio_tab_spine),
}

internal fun applyArt(host: SettingsHost, rom: Rom, bitmap: Bitmap, destination: ArtDestination): Boolean {
    val context = host.context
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
    return true
}

@Composable
internal fun <T> artCycle(items: List<T>, selected: T, label: @Composable (T) -> String, set: (T) -> Unit): CardCycle {
    val index = items.indexOf(selected).coerceAtLeast(0)
    val labels = items.map { label(it) }
    return CardCycle(labels[index], index, items.size, labels) { set(items[(index + it).mod(items.size)]) }
}

private data class ArtAnchor(val label: Int, val x: Float, val y: Float)
private val artAnchors = listOf(
    ArtAnchor(R.string.asset_center, 0.5f, 0.5f), ArtAnchor(R.string.asset_top_left, 0.15f, 0.15f),
    ArtAnchor(R.string.asset_top_right, 0.85f, 0.15f), ArtAnchor(R.string.asset_bottom_left, 0.15f, 0.85f),
    ArtAnchor(R.string.asset_bottom_right, 0.85f, 0.85f),
)

internal val ArtSurface.label get() = when (this) {
    ArtSurface.Background -> R.string.asset_background
    ArtSurface.Foreground -> R.string.asset_foreground
    ArtSurface.Page -> R.string.page_open
    ArtSurface.Card -> R.string.asset_card
}

internal val ArtMotion.label get() = when (this) {
    ArtMotion.Still -> R.string.asset_still
    ArtMotion.Float -> R.string.asset_float
    ArtMotion.Spin -> R.string.asset_spin
    ArtMotion.Snow -> R.string.asset_snow
    ArtMotion.Burst -> R.string.asset_burst
    ArtMotion.Appear -> R.string.asset_appear
    ArtMotion.Walk -> R.string.rack_walk
    ArtMotion.Fly -> R.string.rack_fly
    ArtMotion.Jump -> R.string.rack_jump
    ArtMotion.Follow -> R.string.rack_follow
    ArtMotion.Bounce -> R.string.rack_bounce
    ArtMotion.Hide -> R.string.rack_hide
}

private val ArtImage.label get() = id.substringAfter('#', "").ifEmpty { id.substringAfterLast('/') }
internal val ArtScreen.label get() = if (this == ArtScreen.Main) R.string.asset_main_screen else R.string.asset_panel_screen
internal const val ASSET_PAGE_SIZE = 8
