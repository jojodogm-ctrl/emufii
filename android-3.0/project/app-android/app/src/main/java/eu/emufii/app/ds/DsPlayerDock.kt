package eu.emufii.app.ds

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import eu.emufii.app.R
import eu.emufii.app.artwork.rememberHeroArt
import eu.emufii.app.library.Console
import eu.emufii.app.ui.FROST_FACE_WINDOW
import eu.emufii.app.ui.LocalOnGlass
import eu.emufii.app.ui.FROST_FACE_BARE
import eu.emufii.app.ui.components.SlideTrack
import eu.emufii.app.ui.components.drawChevronGlyph
import eu.emufii.app.ui.glass
import eu.emufii.app.ui.screens.library.CoverArt
import eu.emufii.app.ui.screens.library.PopupTokens
import eu.emufii.app.ui.screens.library.plateInk
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.screens.settings.LineToggle
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyphIcon
import eu.emufii.app.ui.sky.friends.Glyphs
import eu.emufii.app.ui.sky.friends.touchOnly
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.Teal
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import eu.emufii.app.ui.theme.socialUi
import eu.emufii.dshle.DsMicState
import eu.emufii.dshle.DsRuntimeAction
import eu.emufii.dshle.DsRuntimeControls
import eu.emufii.dshle.DsRuntimeUiState
import eu.emufii.dsnemul.DsNemulRuntime
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

internal enum class DockPage { Home, Controls, Placement, Saves, Room }

@Composable
internal fun DsDockTab(modifier: Modifier, tryingLayout: Boolean, microphoneActive: Boolean, open: () -> Unit) {
    Box(modifier.heightIn(min = 48.dp).testTag("ds-player-menu").then(touchOnly(open)), contentAlignment = Alignment.Center) {
        Row(Modifier.shadow(3.dp, CircleShape).background(Night.label.copy(alpha = FROST_FACE_WINDOW), CircleShape)
            .border(1.dp, Color.White.copy(alpha = .17f), CircleShape).padding(start = 7.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.emufii_logo_v3), null, Modifier.size(19.dp))
            Text(stringResource(when {
                tryingLayout -> R.string.themes_part_layout
                microphoneActive -> R.string.ds_player_menu_mic
                else -> R.string.ds_player_menu
            }),
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun DsPlayerDock(state: DsRuntimeUiState, controls: DsRuntimeControls, page: DockPage, wide: Boolean,
    layout: DsTouchLayoutStore, onPage: (DockPage) -> Unit, onTryLayout: () -> Unit) {
    val resume = { controls.action(DsRuntimeAction.Menu) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.matchParentSize().background(PopupTokens.veilInk.copy(alpha = .47f))
            .pointerInput(controls) { detectTapGestures { resume() } })
        val shape = RoundedCornerShape(PopupTokens.plateCorner)
        Column(Modifier.padding(8.dp).widthIn(max = if (wide && page == DockPage.Home) 720.dp else 490.dp)
            .fillMaxWidth().glass(shape, lift = 10.dp)
            .pointerInput(Unit) { detectTapGestures { } }.padding(6.dp)) {
            if (page == DockPage.Home) {
                val next: (DockPage) -> Unit = {
                    if (it == DockPage.Saves) controls.action(DsRuntimeAction.SavedGames)
                    onPage(it)
                }
                if (wide) {
                    Row(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DockGameHeader(Modifier.weight(1f), state, resume)
                        DockShortcuts(Modifier.weight(1.08f), state, controls, next)
                    }
                } else {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        DockGameHeader(Modifier.fillMaxWidth(), state, resume)
                        DockShortcuts(Modifier.fillMaxWidth(), state, controls, next)
                    }
                }
            } else {
                val backLabel = stringResource(R.string.panel_hint_back)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).semantics { contentDescription = backLabel }
                        .testTag("ds-dock-back").then(touchOnly { onPage(DockPage.Home) }), contentAlignment = Alignment.Center) {
                        val ink = MaterialTheme.colorScheme.onSurface
                        Canvas(Modifier.size(19.dp)) { drawChevronGlyph(ink) }
                    }
                    Text(stringResource(when (page) {
                        DockPage.Controls -> R.string.ds_player_touch_controls
                        DockPage.Saves -> R.string.ds_player_saves
                        else -> R.string.fp_party
                    }), Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Black)
                    if (page == DockPage.Controls) DockButton(stringResource(R.string.onb_ra_test), onTryLayout, "ds-dock-try")
                }
                Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 4.dp)) {
                    when (page) {
                        DockPage.Controls -> DockControlSettings(layout, wide) { onPage(DockPage.Placement) }
                        DockPage.Saves -> DockSaves(state, controls)
                        DockPage.Room -> DockRoom(state, controls)
                        DockPage.Home, DockPage.Placement -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun DockGameHeader(modifier: Modifier, state: DsRuntimeUiState, resume: () -> Unit) {
    val context = LocalContext.current
    val session by remember(context) { DsSessionManager.get(context).session }.collectAsStateWithLifecycle()
    val ref = session?.takeIf { it.code == state.roomCode }?.rom
    val rom = remember(ref) { ref?.toRom() }
    val banner by if (rom == null) rememberHeroArt(state.title, Console.DS) else rememberHeroArt(rom)
    val corner = RoundedCornerShape(PopupTokens.itemCorner)
    val ink = if (banner == null) MaterialTheme.colorScheme.onSurface else Color.White
    Box(modifier.clip(corner).background(if (banner == null) wellInk() else Night.label)) {
        if (banner != null) {
            AsyncImage(model = banner, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(
                Night.floor, Night.floor.copy(alpha = .83f), Night.label.copy(alpha = .14f)))))
        }
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                if (rom != null) CoverArt(rom, Modifier.size(35.dp, 44.dp), RoundedCornerShape(4.dp), initialsSize = 13.sp)
                else Box(Modifier.size(35.dp, 44.dp).background(ink.copy(alpha = .12f), RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center) {
                    SettingGlyphIcon(SettingGlyph.Handheld, ink, size = 23.dp)
                }
                Column {
                    Text(state.title, color = ink, fontSize = 17.sp, lineHeight = 19.sp, fontWeight = FontWeight.Black,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        val room = if (state.roomCode.isBlank()) "Nintendo DS" else stringResource(R.string.ds_player_room, state.roomCode)
                        Text(room, color = ink.copy(alpha = .85f), fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.size(4.dp).background(socialUi(), CircleShape))
                        Text(stringResource(if (state.host) R.string.fp_seat_host else R.string.onb_account_state_guest),
                            color = ink, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
            DockButton(stringResource(R.string.ds_player_resume), resume, "ds-player-resume", play = true)
        }
    }
}

@Composable
private fun DockButton(label: String, onClick: () -> Unit, tag: String, play: Boolean = false) {
    Box(Modifier.heightIn(min = 48.dp).testTag(tag).then(touchOnly(onClick)), contentAlignment = Alignment.Center) {
        val ink = if (play) Teal.ink else onAccentUi()
        Row(Modifier.background(if (play) Teal.darkBright else accentUi(), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (play) Canvas(Modifier.size(12.dp)) { Glyphs.play(this, ink) }
            Text(label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun DockShortcuts(modifier: Modifier, state: DsRuntimeUiState, controls: DsRuntimeControls, onPage: (DockPage) -> Unit) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            DockShortcut(Modifier.weight(1f), SettingGlyph.Gamepad, R.string.ds_player_touch_controls, "ds-dock-controls") { onPage(DockPage.Controls) }
            DockShortcut(Modifier.weight(1f), SettingGlyph.Folder, R.string.ds_player_saves, "ds-player-saves") { onPage(DockPage.Saves) }
            DockShortcut(Modifier.weight(1f), SettingGlyph.Chat, R.string.fp_party, "ds-dock-room") { onPage(DockPage.Room) }
        }
        val label = when (state.microphone) {
            DsMicState.Off -> R.string.ds_player_microphone
            DsMicState.Starting -> R.string.ds_player_mic_starting
            DsMicState.Active -> R.string.ds_player_mic_active
            DsMicState.Denied -> R.string.ds_player_mic_denied
            DsMicState.Unavailable -> R.string.ds_player_mic_unavailable
        }
        DockSwitch(stringResource(label), state.microphone == DsMicState.Active, "ds-dock-microphone",
            enabled = state.microphone != DsMicState.Starting) { controls.action(DsRuntimeAction.Microphone) }
    }
}

@Composable
private fun DockShortcut(modifier: Modifier, glyph: SettingGlyph, label: Int, tag: String, onClick: () -> Unit) {
    Column(modifier.heightIn(min = 64.dp).testTag(tag).then(touchOnly(onClick)).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
        SettingGlyphIcon(glyph, if (glyph == SettingGlyph.Chat) socialUi() else MaterialTheme.colorScheme.onSurface, size = 22.dp)
        Text(stringResource(label), fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 14.sp, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun SilverDock(state: DsNemulRuntime.PlayerState, controls: DsNemulRuntime.PlayerControls,
    layout: DsTouchLayoutStore, wide: Boolean, move: () -> Unit) {
    HandheldDock(layout, wide, resume = { controls.menu(false) }, leave = controls.leave, move = move) {
        val mic = when (state.microphone) {
            DsNemulRuntime.Microphone.Off -> R.string.ds_player_microphone
            DsNemulRuntime.Microphone.Active -> R.string.ds_player_mic_active
            DsNemulRuntime.Microphone.Denied -> R.string.ds_player_mic_denied
            DsNemulRuntime.Microphone.Unavailable -> R.string.ds_player_mic_unavailable
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.weight(1f)) {
                DockSwitch(stringResource(R.string.settings_group_sound), !state.muted, "ds-dock-sound",
                    change = controls.toggleSound)
            }
            Box(Modifier.weight(1f)) {
                DockSwitch(stringResource(mic), state.microphone == DsNemulRuntime.Microphone.Active,
                    "ds-dock-microphone", change = controls.toggleMicrophone)
            }
        }
    }
}

@Composable
internal fun HandheldDock(
    layout: DsTouchLayoutStore,
    wide: Boolean,
    resume: () -> Unit,
    leave: () -> Unit,
    move: () -> Unit,
    leaveLabel: Int = R.string.fp_leave_game,
    extras: @Composable () -> Unit = {},
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().background(PopupTokens.veilInk.copy(alpha = .5f))
            .pointerInput(resume) { detectTapGestures { resume() } })
        Surface(Modifier.padding(10.dp).widthIn(max = 590.dp).fillMaxWidth().glass(RoundedCornerShape(22.dp), lift = 10.dp),
            color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = leave) {
                        Text(stringResource(leaveLabel), color = MaterialTheme.colorScheme.error)
                    }
                    DockButton(stringResource(R.string.ds_player_resume), resume, "ds-resume", play = true)
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    extras()
                    DockControlSettings(layout, wide, move)
                }
            }
        }
    }
}

@Composable
private fun DockControlSettings(store: DsTouchLayoutStore, wide: Boolean, move: () -> Unit) {
    val layout = store.value
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(PopupTokens.itemCorner))
        .background(wellInk()).testTag("ds-dock-move").then(touchOnly(move)).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        SettingGlyphIcon(SettingGlyph.Gamepad, accentUi(), size = 20.dp)
        Text(stringResource(R.string.ds_player_move_controls), Modifier.weight(1f), fontWeight = FontWeight.Bold)
        val ink = accentUi()
        Canvas(Modifier.size(16.dp)) { rotate(180f) { drawChevronGlyph(ink) } }
    }
    DockSwitch(stringResource(R.string.ds_player_touch_controls), layout.visible, "ds-dock-visible") {
        store.update(layout.copy(visible = !layout.visible))
    }
    val opacity: @Composable (Modifier) -> Unit = { modifier ->
        DockSlider(modifier, stringResource(R.string.card_visibility), layout.opacity, 30..90, 1) { store.update(store.value.copy(opacity = it)) }
    }
    val scale: @Composable (Modifier) -> Unit = { modifier ->
        DockSlider(modifier, stringResource(R.string.studio_size), layout.scale, 75..125, 5) { store.update(store.value.copy(scale = it)) }
    }
    if (wide) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) { opacity(Modifier.weight(1f)); scale(Modifier.weight(1f)) }
    else { opacity(Modifier.fillMaxWidth()); scale(Modifier.fillMaxWidth()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.studio_tab_place), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
        PlacementButton(false, layout.raised) { store.update(layout.copy(raised = false)) }
        PlacementButton(true, layout.raised) { store.update(layout.copy(raised = true)) }
    }
    val directions = if (store.pad == TouchPad.N64) "Stick + D-pad" else "D-pad"
    DockSwitch("$directions  ⇄  ${store.pad.faces}", layout.mirrored, "ds-dock-mirror") {
        store.update(layout.copy(mirrored = !layout.mirrored))
    }
    TextButton(onClick = { store.update(store.defaults) }, modifier = Modifier.focusProperties { canFocus = false }.testTag("ds-dock-reset")) {
        SettingGlyphIcon(SettingGlyph.Refresh, accentUi(), size = 16.dp)
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.console_order_hint_reset), color = accentUi())
    }
}

@Composable
internal fun DsPlacementBar(modifier: Modifier, store: DsTouchLayoutStore, editor: DsPlacementEditor, done: () -> Unit) {
    val ground = if (LocalOnGlass.current) Modifier else Modifier.background(plateInk().copy(alpha = FROST_FACE_BARE))
    Row(modifier.then(ground).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val hint = (editor.moving ?: editor.selection)?.let { stringResource(R.string.ds_player_drag_selected, it.label()) }
            ?: stringResource(R.string.ds_player_drag_hint)
        Text(hint, Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        val reset = stringResource(R.string.ds_player_reset_positions)
        val hasPositions = store.value.positions.isNotEmpty()
        Box(Modifier.size(48.dp).testTag("ds-move-reset").semantics { contentDescription = reset; if (!hasPositions) disabled() }
            .then(if (hasPositions) touchOnly {
                editor.reset()
                store.update(store.value.copy(positions = emptyMap()))
            } else Modifier),
            contentAlignment = Alignment.Center) {
            SettingGlyphIcon(SettingGlyph.Refresh, accentUi().copy(alpha = if (hasPositions) 1f else .38f), size = 20.dp)
        }
        DockButton(stringResource(R.string.common_done), done, "ds-move-done")
    }
}

@Composable
private fun DockSlider(modifier: Modifier, label: String, value: Int, range: IntRange, step: Int, change: (Int) -> Unit) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontWeight = FontWeight.SemiBold)
            Text("$value%", color = accentUi(), fontWeight = FontWeight.Bold)
        }
        val first = range.first.toFloat()
        val room = range.last - first
        val set: (Float) -> Unit = { change((it / step).roundToInt() * step) }
        SlideTrack((value - first) / room, Modifier.height(44.dp).semantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), first..range.last.toFloat())
            setProgress { set(it); true }
        }) { set(first + it * room) }
    }
}

@Composable
private fun PlacementButton(upper: Boolean, raised: Boolean, set: () -> Unit) {
    val active = upper == raised
    val arrow = if (upper) "↑" else "↓"
    val label = stringResource(R.string.studio_tab_place) + " " + arrow
    Box(Modifier.size(48.dp).semantics { contentDescription = label; toggleableState = ToggleableState(active) }.then(touchOnly(set)),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(37.dp, 30.dp).background(if (active) accentUi() else wellInk(), CircleShape), contentAlignment = Alignment.Center) {
            Text(arrow, color = if (active) onAccentUi() else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
private fun DockSwitch(label: String, selected: Boolean, tag: String, enabled: Boolean = true, change: () -> Unit) {
    val input = if (enabled) touchOnly(change) else Modifier
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag).semantics { toggleableState = ToggleableState(selected) }.then(input),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .5f))
        Box(Modifier.alpha(if (enabled) 1f else .5f)) { LineToggle(selected) }
    }
}

@Composable
private fun DockRoom(state: DsRuntimeUiState, controls: DsRuntimeControls) {
    Text(stringResource(R.string.ds_player_room, state.roomCode), fontWeight = FontWeight.Bold)
    if (state.performance.isNotBlank()) Text(state.performance, style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    DockButton(stringResource(R.string.ds_player_back_room), { controls.action(DsRuntimeAction.ReturnToRoom) }, "ds-player-back-room")
}

@Composable
private fun DockSaves(state: DsRuntimeUiState, controls: DsRuntimeControls) {
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val name = pending
        pending = null
        if (uri != null && name != null) controls.action(DsRuntimeAction.ExportSave(name, uri))
    }
    if (state.saves.isEmpty()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingGlyphIcon(SettingGlyph.Folder, MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.fp_empty_for_now).replaceFirstChar { it.titlecase() })
        }
    }
    for (save in state.saves) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).then(touchOnly {
            pending = save.name
            export.launch(save.name)
        }), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(save.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(save.modified)) +
                    " · " + Formatter.formatShortFileSize(context, save.bytes), style = MaterialTheme.typography.bodySmall)
            }
            SettingGlyphIcon(SettingGlyph.Download, accentUi(), size = 20.dp)
        }
    }
}
