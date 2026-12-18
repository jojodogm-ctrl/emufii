package eu.emufii.app.ui.components

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import coil3.compose.AsyncImage
import eu.emufii.app.R
import eu.emufii.app.ui.TrailerSpinner
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import eu.emufii.app.ui.controlRing
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.plate
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.GameArt
import eu.emufii.app.artwork.LaunchBoxDb
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import eu.emufii.app.artwork.SgdbGame
import eu.emufii.app.artwork.SgdbIcon
import eu.emufii.app.artwork.SteamGridDb
import eu.emufii.app.artwork.SteamGridDbHttpError
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.theme.ArtworkShape
import eu.emufii.app.ui.theme.EdgeLight
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.PlateLightLow
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.SilenceSystemSfx

@Composable
fun IconPickerDialog(
    rom: Rom,
    apiKey: String,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember(context) { ArtworkStore(context.applicationContext) }

    var query by remember { mutableStateOf(SteamGridDb.searchTerm(rom.displayName)) }
    var games by remember { mutableStateOf<List<SgdbGame>>(emptyList()) }
    var selectedGame by remember { mutableStateOf<SgdbGame?>(null) }
    var icons by remember { mutableStateOf<List<SgdbIcon>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var loadingIcons by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<Int?>(null) }
    var imageError by remember { mutableStateOf<Int?>(null) }
    var tab by remember { mutableStateOf(MediaTab.ICON) }
    var picks by remember { mutableStateOf(0) }
    val sources = remember(apiKey) {
        listOfNotNull(PickSource.SGDB.takeIf { apiKey.isNotBlank() }, PickSource.LAUNCHBOX.takeIf { LaunchBoxDb.ready })
    }
    var source by remember { mutableStateOf(sources.firstOrNull() ?: PickSource.SGDB) }
    val launchBoxGame = remember { LaunchBoxDb.find(rom) }
    // The player's own image: copied into Emufii's files, so it survives the gallery being cleaned.
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val dir = java.io.File(context.filesDir, "art").apply { mkdirs() }
            val file = java.io.File(dir, "${store.key(rom).replace(Regex("[^A-Za-z0-9._-]"), "_")}-${tab.name.lowercase()}-${System.currentTimeMillis()}")
            val copied = runCatching {
                context.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
            }.isSuccess
            if (copied) chooseAs(context, store, rom, tab, android.net.Uri.fromFile(file).toString())
            picks++
        }
    }

    // 400 ms so one keystroke is not one API call.
    LaunchedEffect(query, apiKey, source) {
        if (source != PickSource.SGDB) return@LaunchedEffect
        kotlinx.coroutines.delay(400)
        searching = true
        searchError = null
        try {
            val titles = if (query == SteamGridDb.searchTerm(rom.displayName)) rom.artworkTitles else listOf(query)
            games = SteamGridDb.searchGames(titles, apiKey)
            selectedGame = games.firstOrNull()
        } catch (error: java.io.IOException) {
            games = emptyList()
            selectedGame = null
            searchError = steamGridDbErrorMessage(error)
        } finally {
            searching = false
        }
    }

    LaunchedEffect(selectedGame, apiKey, tab, source) {
        imageError = null
        if (source == PickSource.LAUNCHBOX) {
            icons = launchBoxGame?.let { g ->
                tab.launchBoxKinds.flatMap { LaunchBoxDb.images(g, it) }.distinct().map { SgdbIcon(it, it, 0) }
            }.orEmpty()
            return@LaunchedEffect
        }
        val game = selectedGame
        if (game == null) {
            icons = emptyList()
            return@LaunchedEffect
        }
        loadingIcons = true
        try {
            icons = when (tab) {
                MediaTab.ICON -> SteamGridDb.icons(game.id, apiKey)
                MediaTab.HERO -> SteamGridDb.heroes(game.id, apiKey)
                MediaTab.LOGO -> SteamGridDb.logos(game.id, apiKey)
            }
        } catch (error: java.io.IOException) {
            icons = emptyList()
            imageError = steamGridDbErrorMessage(error)
        } finally {
            loadingIcons = false
        }
    }
    val chosen = remember(tab, picks) {
        when (tab) {
            MediaTab.ICON -> store.chosenFor(rom)
            MediaTab.HERO -> GameArt.chosenHero(context, rom)
            MediaTab.LOGO -> GameArt.chosenLogo(context, rom)
        }
    }
    fun choose(url: String?) {
        chooseAs(context, store, rom, tab, url)
        picks++
    }

    // A load shorter than this shows no spinner: the previous images stay instead of flashing one.
    val busy = searching || loadingIcons
    var spinning by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) kotlinx.coroutines.delay(SPIN_AFTER_MS)
        spinning = busy
    }

    SkyDialogFrame(onDismiss = onDismiss, maxWidth = 560.dp) {
        Text(
            stringResource(R.string.media_pick_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Black
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MediaTab.entries.forEach { t ->
                // The landing stop: a field there would open the landscape keyboard over the grid.
                GameChip(label = stringResource(t.label), selected = t == tab, preferred = t == MediaTab.ICON, onClick = { tab = t })
            }
        }
        if (sources.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sources.forEach { src ->
                    GameChip(label = src.label, selected = src == source, onClick = { source = src })
                }
            }
        }

        if (source == PickSource.SGDB) PadTextField(
            value = query,
            onValueChange = { query = it },
            label = stringResource(R.string.icon_pick_search),
            singleLine = true,
            shape = PillShape,
            modifier = Modifier.fillMaxWidth()
        )

        if (source == PickSource.SGDB && games.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                games.take(12).forEach { game ->
                    GameChip(
                        label = game.name,
                        selected = game.id == selectedGame?.id,
                        onClick = { selectedGame = game }
                    )
                }
            }
        }

        val face = when {
            spinning -> PickFace.LOADING
            icons.isEmpty() && !busy -> PickFace.EMPTY
            else -> PickFace.IMAGES
        }
        androidx.compose.animation.AnimatedContent(
            targetState = face,
            transitionSpec = {
                (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160, delayMillis = 60)) togetherWith
                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(100)))
                    .using(androidx.compose.animation.SizeTransform(clip = false) { _, _ -> androidx.compose.animation.core.tween(220) })
            },
            label = "picker-face",
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
        ) { shown ->
            when (shown) {
                PickFace.LOADING -> Box(
                    modifier = Modifier.fillMaxWidth().height(140.dp),
                    contentAlignment = Alignment.Center
                ) { TrailerSpinner(color = MaterialTheme.colorScheme.primary) }

                PickFace.EMPTY -> Box(
                    modifier = Modifier.fillMaxWidth().height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        stringResource(if (source == PickSource.SGDB) searchError ?: imageError ?: R.string.icon_pick_none else R.string.icon_pick_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                // Every image composed, never a lazy grid: the one the pad aims at must exist to be reached.
                PickFace.IMAGES -> androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val gap = 10.dp
                    val columns = ((maxWidth + gap) / (tab.cell + gap)).toInt().coerceAtLeast(1)
                    Column(
                        Modifier.fillMaxWidth().fadingScroll(),
                        verticalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        icons.chunked(columns).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                                row.forEach { icon ->
                                    Box(Modifier.weight(1f)) {
                                        IconChoice(
                                            icon = icon,
                                            tab = tab,
                                            current = icon.url == chosen,
                                            onClick = {
                                                choose(icon.url)
                                                if (tab == MediaTab.ICON) onDismiss()
                                            }
                                        )
                                    }
                                }
                                repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (chosen != null) {
                GhostButton(
                    label = stringResource(if (tab == MediaTab.ICON) R.string.icon_pick_reset else R.string.media_pick_reset),
                    onClick = { choose(null) }
                )
            } else {
                Spacer()
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(
                    label = stringResource(R.string.media_upload),
                    onClick = { upload.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                )
                GhostButton(
                    label = stringResource(R.string.icon_pick_close),
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
private fun Spacer() = Box(Modifier)

@Composable
private fun GameChip(label: String, selected: Boolean, preferred: Boolean = false, onClick: () -> Unit) {
    val dark = LocalEmufiiDarkTheme.current
    val oled = LocalEmufiiOledTheme.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .controlRing(PillShape, width = 3.dp, glowRadius = 18.dp, preferred = preferred)
            .plate(
                shape = PillShape,
                dark = dark,
                oled = oled,
                lift = if (selected) 0.dp else 4.dp,
                pressed = pressed || selected
            )
            .tap(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color =
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface
        )
    }
}

/** What the picker chooses: the tile's icon, the banner behind the library, the logo set over it. */
private enum class MediaTab(val label: Int, val cell: androidx.compose.ui.unit.Dp, val ratio: Float) {
    ICON(R.string.media_tab_icon, 84.dp, 1f),
    HERO(R.string.media_tab_hero, 220.dp, 1920f / 620f),
    LOGO(R.string.media_tab_logo, 150.dp, 2f),
}

@Composable
private fun IconChoice(icon: SgdbIcon, tab: MediaTab, current: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(tab.ratio)
                // The ring before the clip: after it, the glow is sliced at the outline.
                .controlRing(ArtworkShape, width = 3.dp, glowRadius = 18.dp)
                .clip(ArtworkShape)
                // A logo is white on transparent more often than not: it needs the night behind it.
                .background(if (tab == MediaTab.LOGO) themeColor("icon-picker.logo-well", 0xFF15121F) else PlateLightLow)
                .then(if (current) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, ArtworkShape) else Modifier)
                .tap(onClick = onClick)
        ) {
            AsyncImage(
                model = icon.thumb,
                contentDescription = null,
                contentScale = if (tab == MediaTab.HERO) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().aspectRatio(tab.ratio).padding(if (tab == MediaTab.HERO) 0.dp else 6.dp)
            )
        }
        if (icon.width > 0 && icon.height > 0) {
            Text(
                if (tab == MediaTab.ICON) "${icon.px}px" else "${icon.width}×${icon.height}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private enum class PickFace { LOADING, EMPTY, IMAGES }

internal fun steamGridDbErrorMessage(error: java.io.IOException): Int = when ((error as? SteamGridDbHttpError)?.status) {
    401 -> R.string.settings_iidb_key_invalid
    429 -> R.string.flow_too_many_requests
    else -> R.string.friend_request_failed
}

private const val SPIN_AFTER_MS = 180L

private enum class PickSource(val label: String) { SGDB("SteamGridDB"), LAUNCHBOX("LaunchBox") }

/** The LaunchBox image kinds each tab offers, closest first. */
private val MediaTab.launchBoxKinds: List<String>
    get() = when (this) {
        MediaTab.ICON -> listOf("Square", "Icon", LaunchBoxDb.COVER)
        MediaTab.HERO -> listOf(LaunchBoxDb.HERO)
        MediaTab.LOGO -> listOf(LaunchBoxDb.LOGO)
    }

private fun chooseAs(context: android.content.Context, store: ArtworkStore, rom: Rom, tab: MediaTab, url: String?) {
    when (tab) {
        MediaTab.ICON -> if (url == null) store.clearChoice(rom) else store.choose(rom, url)
        MediaTab.HERO -> GameArt.chooseHero(context, rom, url)
        MediaTab.LOGO -> GameArt.chooseLogo(context, rom, url)
    }
}
