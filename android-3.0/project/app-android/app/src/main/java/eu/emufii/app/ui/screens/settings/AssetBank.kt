package eu.emufii.app.ui.screens.settings

import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import eu.emufii.app.R
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.artwork.rememberHeroArt
import eu.emufii.app.artwork.rememberLogoArt
import eu.emufii.app.artwork.rememberTileArt
import eu.emufii.app.theme.ThemeArtLayer
import eu.emufii.app.theme.ThemeArtStore
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.wallpaper.ModelArt
import eu.emufii.app.ui.wallpaper.SavedStrip
import eu.emufii.app.ui.wallpaper.rememberClipPlayer
import androidx.compose.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AssetBank(host: SettingsHost, back: () -> Unit) {
    val context = host.context
    val store = remember(context) { ThemeArtStore.get(context) }
    val project by store.project.collectAsStateWithLifecycle()
    val saved = stringResource(R.string.asset_saved)
    val failed = stringResource(R.string.asset_save_failed)
    var busy by remember { mutableStateOf(false) }
    FaceHeader(stringResource(R.string.asset_bank), stringResource(R.string.asset_bank_body), back)
    val filters = listOf(stringResource(R.string.asset_all), stringResource(R.string.asset_imported), stringResource(R.string.asset_artworks))
    val filter = host.assets.bankFilter
    SettingLine("origin", stringResource(R.string.asset_origin), SettingGlyph.Database, first = true,
        cycle = CardCycle(filters[filter], filter, filters.size, filters) {
            host.assets.bankFilter = (filter + it).mod(filters.size)
            host.assets.bankPage = 0
        })
    val assets = project.assets.asReversed().filter { filter == 0 || (it.source == null) == (filter == 1) }
    if (assets.isEmpty()) {
        PlateNote(stringResource(R.string.asset_bank_empty))
    } else {
        val page = host.assets.bankPage.coerceIn(0, (assets.size - 1) / ASSET_PAGE_SIZE)
        AssetPage(page, assets.size) { host.assets.bankPage = it }
        AssetGrid(assets.drop(page * ASSET_PAGE_SIZE).take(ASSET_PAGE_SIZE)) { asset ->
            @Composable fun picture(modifier: Modifier) {
                if (asset.ext == "wav") Box(modifier, contentAlignment = androidx.compose.ui.Alignment.Center) { Text("♫") }
                else if (asset.ticks.isNotEmpty()) SavedStrip(store.picture(asset), asset.ticks, modifier, eu.emufii.app.ui.rememberAnimationsEnabled())
                else if (asset.ext == "obj") ModelArt(store.picture(asset), modifier)
                else AsyncImage(store.picture(asset), null, modifier, filterQuality = FilterQuality.None)
            }
            SettingLine(asset.id, asset.label, SettingGlyph.Image, sub = asset.source ?: stringResource(R.string.asset_imported),
                tile = { picture(Modifier.size(58.dp)) }, preview = { picture(Modifier.size(140.dp)) },
                onClick = {
                    host.assets.bankAsset = asset
                    host.nav.open(SettingsFace.AssetBankItem, asset.id)
                })
        }
    }
    SettingLine("import-images", stringResource(R.string.asset_import_image), SettingGlyph.Folder, blocked = busy,
        onClick = {
            host.workshopDocument(WorkshopDocument.Images, null) { files ->
                busy = true
                try {
                    val unique = files.distinct()
                    var added = 0
                    for (file in unique) if (store.importImage(file) != null) added++
                    if (added > 0) Notices.success(saved)
                    if (added < unique.size) Notices.error(failed)
                    host.assets.bankPage = 0
                } finally {
                    busy = false
                }
            }
        })
    FormatImports(host)
}

@Composable
internal fun <T> AssetGrid(items: List<T>, content: @Composable (T) -> Unit) {
    for (row in items.chunked(4)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (item in row) Box(Modifier.weight(1f)) { content(item) }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
internal fun AssetBankItem(host: SettingsHost, back: () -> Unit) {
    val asset = host.assets.bankAsset ?: return
    val store = remember(host) { ThemeArtStore.get(host.context) }
    val theme = assetTheme()
    val project by store.project.collectAsStateWithLifecycle()
    val used = project.layers.count { it.asset == asset.id || it.sound == asset.id }
    val scope = rememberCoroutineScope()
    val failure = stringResource(R.string.asset_save_failed)
    FaceHeader(asset.label, asset.source, back)
    if (asset.ext == "wav") {
        val player = rememberClipPlayer()
        SettingLine("hear", stringResource(R.string.rack_hear), SettingGlyph.Sound, first = true,
            onClick = { player.play(store.picture(asset)) })
        PlateNote(stringResource(R.string.rack_bind))
    } else {
        val frame = Modifier.fillMaxWidth().size(104.dp)
        if (asset.ticks.isNotEmpty()) SavedStrip(store.picture(asset), asset.ticks, frame, eu.emufii.app.ui.rememberAnimationsEnabled())
        else if (asset.ext == "obj") ModelArt(store.picture(asset), frame)
        else AsyncImage(store.picture(asset), asset.label, frame, filterQuality = FilterQuality.None)
        SettingLine("place", stringResource(R.string.asset_place), SettingGlyph.Layout, first = true, chevron = true,
            onClick = {
                host.assets.layer = ThemeArtLayer(asset.label, theme, asset = asset.id)
                host.assets.targetGame = null
                host.nav.open(SettingsFace.AssetBankPlace, "place")
            })
        SettingLine("game", stringResource(R.string.asset_use_in_game), SettingGlyph.Gamepad,
            opens = SettingsFace.AssetBankGame)
        if (asset.ext == "png" && asset.ticks.isEmpty()) {
            var columns by remember(asset) { mutableIntStateOf(1) }
            var row by remember(asset) { mutableIntStateOf(1) }
            var rows by remember(asset) { mutableIntStateOf(1) }
            var fps by remember(asset) { mutableIntStateOf(12) }
            val saved = stringResource(R.string.asset_saved)
            SettingLine("columns", stringResource(R.string.rack_strip), SettingGlyph.Grid,
                cycle = artCycle((1..32).toList(), columns, { it.toString() }) { columns = it })
            if (columns > 1) {
                SettingLine("rows", stringResource(R.string.rack_rows), SettingGlyph.Grid,
                    cycle = artCycle((1..32).toList(), rows, { it.toString() }) {
                        rows = it
                        row = row.coerceAtMost(it)
                    })
                if (rows > 1) SettingLine("row", stringResource(R.string.rack_row), SettingGlyph.List,
                    cycle = artCycle((1..rows).toList(), row, { it.toString() }) { row = it })
                SettingLine("fps", stringResource(R.string.rack_fps), SettingGlyph.Clock,
                    cycle = artCycle(listOf(4, 5, 6, 10, 12, 15, 20, 30, 60), fps, { it.toString() }) { fps = it })
                SettingLine("strip", stringResource(R.string.rack_slice), SettingGlyph.Motion, onClick = {
                    val count = columns
                    val height = rows
                    val selected = row
                    val rate = fps
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            val bitmap = BitmapFactory.decodeFile(store.picture(asset).path) ?: return@withContext null
                            try {
                                if (bitmap.width % count != 0 || bitmap.height % height != 0) return@withContext null
                                val h = bitmap.height / height
                                val strip = android.graphics.Bitmap.createBitmap(bitmap, 0, (selected - 1) * h, bitmap.width, h)
                                try {
                                    store.keep("${asset.label} · $selected · $rate fps", asset.source,
                                        "${asset.id}:$count:$height:$selected:$rate", strip, List(count) { 60 / rate })
                                } finally {
                                    if (strip !== bitmap) strip.recycle()
                                }
                            } finally {
                                bitmap.recycle()
                            }
                        }
                        if (result == null) Notices.error(failure) else {
                            host.assets.bankPage = 0
                            Notices.success(saved)
                            back()
                        }
                    }
                })
            }
        }
    }
    SettingLine("delete-asset", stringResource(R.string.asset_remove_from_bank), SettingGlyph.Trash, blocked = used != 0,
        sub = if (used == 0) null else stringResource(R.string.asset_used_by_layer),
        onClick = { scope.launch { if (store.remove(asset)) back() else Notices.error(failure) } })
}

@Composable
internal fun AssetBankGame(host: SettingsHost, back: () -> Unit) {
    val games = rememberGames(host)
    val state = host.assets
    fun open(index: Int) {
        state.bankGame = games.getOrNull(index) ?: return
        state.bankGameAt = index
        host.nav.open(SettingsFace.AssetBankGameArt, "bank-games")
    }
    FaceHeader(stringResource(R.string.asset_choose_game), state.bankAsset?.label, back)
    GameList(host, games, state.bankGameAt, { state.bankGameAt = it }, { open(state.bankGameAt) }, onTap = ::open)
}

@Composable
internal fun AssetBankGameArt(host: SettingsHost, back: () -> Unit) {
    val game = host.assets.bankGame ?: return
    val asset = host.assets.bankAsset ?: return
    val store = remember(host) { ThemeArtStore.get(host.context) }
    val theme = assetTheme()
    val scope = rememberCoroutineScope()
    val saved = stringResource(R.string.asset_saved)
    val failure = stringResource(R.string.asset_save_failed)
    var busy by remember { mutableStateOf(false) }
    val panel = eu.emufii.app.ui.dual.dualScreen()
    FaceHeader(game.displayName, asset.label, back)
    SettingLine("game-layer", stringResource(R.string.asset_game_layer), SettingGlyph.Layout, first = true, chevron = true,
        onClick = {
            host.assets.layer = ThemeArtLayer(asset.label, theme, asset = asset.id, game = game.preferenceKey,
                surface = eu.emufii.app.theme.ArtSurface.Card,
                screen = if (panel) eu.emufii.app.theme.ArtScreen.Panel else eu.emufii.app.theme.ArtScreen.Main)
            host.assets.targetGame = game
            host.nav.open(SettingsFace.AssetBankGamePlace, "game-layer")
        })
    for (destination in ArtDestination.entries.takeUnless { asset.ext == "obj" }.orEmpty()) {
        SettingLine(destination.name, stringResource(destination.label), SettingGlyph.Image, blocked = busy, onClick = {
            busy = true
            scope.launch {
                try {
                    val ok = withContext(Dispatchers.IO) {
                        val image = BitmapFactory.decodeFile(store.picture(asset).path) ?: return@withContext false
                        try { applyArt(host, game, image, destination) } finally { image.recycle() }
                    }
                    if (ok) Notices.success(saved) else Notices.error(failure)
                } finally {
                    busy = false
                }
            }
        })
    }
}

@Composable
internal fun AssetArtworks(host: SettingsHost, back: () -> Unit) {
    val rom = host.assets.game ?: return
    val context = host.context
    val cover by rememberTileArt(rom)
    val banner by rememberHeroArt(rom, fallbackToCover = false)
    val logo by rememberLogoArt(rom)
    val store = remember(context) { ThemeArtStore.get(context) }
    val scope = rememberCoroutineScope()
    val saved = stringResource(R.string.asset_saved)
    val failure = stringResource(R.string.asset_save_failed)
    var busy by remember(rom) { mutableStateOf(false) }
    FaceHeader(stringResource(R.string.asset_artworks), rom.displayName, back)
    val choices = listOf(R.string.studio_tab_cover to cover.model, R.string.studio_tab_banner to banner, R.string.studio_tab_logo to logo)
    for ((id, model) in choices) {
        val label = stringResource(id)
        SettingLine(id.toString(), label, SettingGlyph.Image, first = id == R.string.studio_tab_cover, blocked = model == null || busy,
            sub = stringResource(R.string.asset_keep_in_bank),
            leading = { AsyncImage(model, null, Modifier.size(32.dp)) },
            onClick = {
                busy = true
                scope.launch {
                    try {
                        val savedArt = withContext(Dispatchers.IO) {
                            artworkResult {
                                val request = ImageRequest.Builder(context).data(model).size(1024).allowHardware(false).build()
                                val loaded = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return@artworkResult null
                                val bitmap = loaded.image.toBitmap()
                                store.keep("${rom.displayName} - $label", rom.displayName, "${rom.uri}|$id|$model", bitmap)
                            }.getOrNull()
                        }
                        if (savedArt == null) Notices.error(failure) else Notices.success(saved)
                    } finally {
                        busy = false
                    }
                }
            })
    }
}
