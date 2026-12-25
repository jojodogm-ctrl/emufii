package eu.emufii.app.ui.screens.settings

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.R
import eu.emufii.app.ds.DsPlacementBar
import eu.emufii.app.ds.DsPlacementEditor
import eu.emufii.app.ds.DsTouchLayoutStore
import eu.emufii.app.ds.DsTouchOverlay
import eu.emufii.app.ds.GoldTouchProfile
import eu.emufii.app.ds.handheldTouchLayout
import eu.emufii.app.ds.touchPad
import eu.emufii.app.ds.viewport
import eu.emufii.app.library.Console
import eu.emufii.app.library.EmulatorLaunchGuard
import eu.emufii.app.library.EmulatorVariant
import eu.emufii.app.retro.RetroCoreSettings
import eu.emufii.app.retro.RetroSystem
import eu.emufii.app.retro.hasCoreSettings
import eu.emufii.app.ui.GlassPane
import eu.emufii.app.ui.OnGlass
import eu.emufii.app.ui.glass
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.library.overWholeScreen
import eu.emufii.app.ui.sky.CanvasDialog
import eu.emufii.app.ui.sky.HomePictureFace
import eu.emufii.app.ui.sky.MenuRoom
import eu.emufii.app.ui.sky.homePicture
import eu.emufii.app.ui.theme.CardShape
import eu.emufii.app.ui.theme.SurfaceNames
import eu.emufii.app.ui.theme.hairline
import java.io.File

@Composable
internal fun ConsolePlayerFace(host: SettingsHost, back: () -> Unit) {
    val context = host.context
    val console = host.consoles.selected
    val system = remember(context, console) {
        RetroSystem.of(console)?.takeIf { File(context.applicationInfo.nativeLibraryDir, it.coreLibrary).isFile }
    }
    val dsPlayer = console == Console.DS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val hasControls = console.touchPad != null && (dsPlayer || system != null)
    val core = system?.takeIf { it.hasCoreSettings }

    FaceHeader(stringResource(R.string.console_player_settings), console.displayName, back)
    if (system != null || dsPlayer) {
        SettingLine(
            id = "console-video",
            label = stringResource(R.string.game_video_title),
            glyph = SettingGlyph.Screen,
            opens = SettingsFace.ConsoleVideo,
        )
    }
    if (core != null) {
        val settings = remember(context, core) { RetroCoreSettings(context, core) }
        CoreOptionRows(settings)
    }
    if (hasControls) ConsoleControlRows(host, console)
    if (console == Console.PSP || console == Console.PS2) {
        Caption(stringResource(R.string.emufii_online))
        RoomEmulatorSetupRows(host, pspShown = console == Console.PSP, ps2Shown = console == Console.PS2)
    }
    val choices = host.consoles.choices[console]
    val players = choices?.variants.orEmpty().filter { it.packageName != context.packageName }.distinctBy { it.packageName }
    if (players.isNotEmpty()) {
        Caption(stringResource(R.string.console_player_external))
        players.forEach { player ->
            key(player.packageName) {
                SettingLine(
                    id = "open-${player.packageName}",
                    label = stringResource(R.string.console_player_open, player.label),
                    glyph = SettingGlyph.Console,
                    leading = host.consoles.leading(player),
                    body = stringResource(R.string.console_player_external_body),
                    chevron = true,
                    onClick = { openPlayer(host, player) },
                )
            }
        }
    } else if (core == null && !hasControls) {
        val url = console.recommendation.takeIf { choices != null }
        if (url != null) {
            SettingLine(
                id = "get-player",
                label = stringResource(R.string.console_get, console.recommendedEmulator),
                glyph = SettingGlyph.Download,
                onClick = {
                    if (!host.openUrl(url)) Notices.error(context.getString(R.string.credit_link_unavailable, url))
                },
            )
        } else {
            FactLine(
                stringResource(R.string.console_player_external),
                stringResource(if (choices == null) R.string.console_checking else R.string.console_absent),
                SettingGlyph.Info,
            )
        }
    }
}

private fun openPlayer(host: SettingsHost, player: EmulatorVariant) {
    val context = host.context
    val intent = context.packageManager.getLaunchIntentForPackage(player.packageName)
    val opened = intent != null && runCatching {
        EmulatorLaunchGuard.start(player.packageName) {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }.isSuccess
    if (!opened) Notices.error(context.getString(R.string.console_player_open_failed, player.label))
}

@Composable
private fun CoreOptionRows(settings: RetroCoreSettings) {
    val options = remember(settings) { settings.options() }
    Caption(stringResource(R.string.console_core_solo))
    val note = when {
        options.isNotEmpty() -> R.string.console_core_solo_body
        settings.hasCatalog() -> R.string.console_core_none
        else -> R.string.console_core_first_game
    }
    PlateNote(stringResource(note))
    if (options.isEmpty()) return
    var values by remember(settings, options) { mutableStateOf(options.associate { it.key to settings.selected(it) }) }
    options.forEach { option ->
        key(option.key) {
            val current = values[option.key]?.let { option.values.indexOf(it) + 1 } ?: 0
            val labels = listOf(stringResource(R.string.console_core_default)) + option.values.map {
                when (it.lowercase()) {
                    "enabled", "true" -> stringResource(R.string.settings_state_on)
                    "disabled", "false" -> stringResource(R.string.settings_state_off)
                    else -> it
                }
            }
            SettingLine(
                id = "core-${option.key}",
                label = option.labelRes?.let { stringResource(it) } ?: option.label,
                glyph = SettingGlyph.Sliders,
                cycle = CardCycle(labels[current], current, labels.size.takeIf { it <= 6 } ?: 0, labels) { step ->
                    val next = option.values.getOrNull((current + step).mod(labels.size) - 1)
                    settings.select(option, next)
                    values = values + (option.key to next)
                },
            )
        }
    }
    SettingLine(
        id = "reset-core",
        label = stringResource(R.string.console_core_reset),
        glyph = SettingGlyph.Refresh,
        blocked = values.values.none { it != null },
        onClick = {
            settings.restoreDefaults()
            values = emptyMap()
        },
    )
}

private enum class ControlProfile(val label: Int, val portrait: Boolean = false, val gold: GoldTouchProfile? = null) {
    Portrait(R.string.console_touch_portrait, portrait = true),
    Landscape(R.string.console_touch_landscape),
    SilverPortrait(R.string.console_touch_silver_portrait, portrait = true),
    SilverLandscape(R.string.console_touch_silver_landscape),
    GoldPortrait(R.string.console_touch_gold_portrait, portrait = true, gold = GoldTouchProfile.Portrait),
    GoldLandscape(R.string.console_touch_gold_landscape, gold = GoldTouchProfile.Landscape),
    GoldDualCompact(R.string.console_touch_gold_dual_compact, gold = GoldTouchProfile.DualCompact),
    GoldDualWide(R.string.console_touch_gold_dual_wide, gold = GoldTouchProfile.DualWide),
}

@Composable
private fun ConsoleControlRows(host: SettingsHost, console: Console) {
    val profiles = remember(console) {
        val handheld = listOf(ControlProfile.Portrait, ControlProfile.Landscape)
        if (console == Console.DS) ControlProfile.entries - handheld.toSet() else handheld
    }
    var profile by rememberSaveable(console) { mutableStateOf(profiles.first()) }
    val store = remember(host.context, console, profile) {
        profile.gold?.layout(host.context) ?: handheldTouchLayout(host.context, console, profile.portrait)
    }
    val layout = store.value
    var placing by rememberSaveable(store.console, profile) { mutableStateOf(false) }
    Caption(stringResource(R.string.console_touch_title))
    SettingLine(
        id = "touch-profile",
        label = stringResource(R.string.console_touch_profile),
        glyph = SettingGlyph.Screen,
        cycle = enumCycle(profiles, profile, { stringResource(it.label) }) { profile = it },
    )
    SettingLine(
        id = "touch-visible",
        label = stringResource(R.string.ds_player_touch_controls),
        glyph = SettingGlyph.Gamepad,
        toggle = layout.visible,
        onClick = { store.update(store.value.copy(visible = !store.value.visible)) },
    )
    TouchPercent("touch-opacity", stringResource(R.string.card_visibility), layout.opacity, 30..90, 1) {
        store.update(store.value.copy(opacity = it))
    }
    TouchPercent("touch-scale", stringResource(R.string.studio_size), layout.scale, 75..125, 5) {
        store.update(store.value.copy(scale = it))
    }
    SettingLine(
        id = "touch-raised",
        label = stringResource(R.string.console_touch_raised),
        glyph = SettingGlyph.Gamepad,
        toggle = layout.raised,
        onClick = { store.update(store.value.copy(raised = !store.value.raised)) },
    )
    SettingLine(
        id = "touch-mirrored",
        label = stringResource(R.string.console_touch_mirrored),
        glyph = SettingGlyph.Gamepad,
        toggle = layout.mirrored,
        onClick = { store.update(store.value.copy(mirrored = !store.value.mirrored)) },
    )
    SettingLine(
        id = "move-touch",
        label = stringResource(R.string.ds_player_move_controls),
        glyph = SettingGlyph.Gamepad,
        chevron = true,
        onClick = { placing = true },
    )
    SettingLine(
        id = "reset-touch",
        label = stringResource(R.string.console_touch_reset),
        glyph = SettingGlyph.Refresh,
        blocked = layout == store.defaults,
        onClick = { store.update(store.defaults) },
    )
    if (placing) ConsoleControlPlacement(store, profile) { placing = false }
}

@Composable
private fun ConsoleControlPlacement(store: DsTouchLayoutStore, profile: ControlProfile, close: () -> Unit) {
    val host = LocalView.current
    CanvasDialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        remember(window) { window?.apply { overWholeScreen(host) } }
        val room = rememberLayerBackdrop()
        MenuRoom(SurfaceNames.PAGE_SETTINGS, room) { Box(it.fillMaxSize().background(MaterialTheme.colorScheme.surface)) }
        GlassPane(room) { NavLayer(onBack = close) { PlacementStage(store, profile, close) } }
    }
}

private val FrameShape = RoundedCornerShape(14.dp)

@Composable
private fun PlacementStage(store: DsTouchLayoutStore, profile: ControlProfile, close: () -> Unit) {
    val editor = remember(store) { DsPlacementEditor() }
    val screenAspect = when (profile.gold) {
        GoldTouchProfile.Portrait -> 2f / 3
        GoldTouchProfile.Landscape -> 8f / 3
        GoldTouchProfile.DualCompact, GoldTouchProfile.DualWide -> 4f / 3
        null -> RetroSystem.of(store.console)?.aspect ?: 2f / 3
    }
    val picture = homePicture(SurfaceNames.PAGE_SETTINGS)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), Arrangement.spacedBy(10.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val ratio = if (profile.portrait) 9f / 16 else 16f / 9
            val width = minOf(maxWidth, maxHeight * ratio)
            val height = width / ratio
            val isDs = store.console == Console.DS
            val viewport = if (isDs) null else store.value.viewport(store.pad, width, height, screenAspect, true, 0.dp)
            val padHeight = viewport?.padHeight ?: if (profile.portrait) height * .42f else height
            val pictureHeight = if (isDs && profile.portrait) height - padHeight else height
            val gameWidth = viewport?.gameWidth ?: minOf(width, pictureHeight * screenAspect)
            val side = (width - gameWidth) / 2
            val scale = viewport?.padScale?.takeIf { it > 0f } ?: 1f
            val density = LocalDensity.current
            val edge = hairline()
            Box(Modifier.size(width, height).clip(FrameShape).background(Color.Black).border(1.dp, edge, FrameShape)) {
                Box(
                    Modifier.align(if (isDs && profile.portrait) Alignment.TopCenter else Alignment.Center)
                        .size(gameWidth, gameWidth / screenAspect)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, edge),
                ) { if (picture != null) HomePictureFace(picture) }
                CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
                    DsTouchOverlay(
                        Modifier.matchParentSize(), store, DpSize(width / scale, padHeight / scale), 0.dp,
                        editor, tryingLayout = false, microphoneActive = false, button = { _, _ -> },
                        side = if (profile.portrait) null else side / scale,
                    ) {}
                }
            }
        }
        OnGlass { DsPlacementBar(Modifier.fillMaxWidth().height(56.dp).glass(CardShape), store, editor, close) }
    }
}

@Composable
private fun TouchPercent(id: String, label: String, value: Int, range: IntRange, increment: Int, set: (Int) -> Unit) {
    SettingLine(
        id = id,
        label = label,
        glyph = SettingGlyph.Sliders,
        cycle = CardCycle(stringResource(R.string.jingle_percent, value), (value - range.first) / increment, 0) { step ->
            set((value + step * increment).coerceIn(range))
        },
    )
}
