package eu.emufii.app.ui.screens.settings

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.library.Console
import eu.emufii.app.library.GameOverrides
import eu.emufii.app.library.Rom
import eu.emufii.app.retro.RetroSystem
import eu.emufii.app.ui.nav.NavAxis
import eu.emufii.app.ui.nav.NavGroup
import eu.emufii.app.ui.screens.library.CardBody
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.MiniToggle
import eu.emufii.app.ui.screens.library.PopupFooter
import eu.emufii.video.FrameGeneration
import eu.emufii.video.VideoBorder
import eu.emufii.video.VideoFilter
import eu.emufii.video.VideoPreferences
import eu.emufii.video.VideoScaling
import eu.emufii.video.VideoSettings
import java.io.File

@Composable
internal fun VideoQualityFace(console: Console?, back: () -> Unit) {
    FaceHeader(stringResource(R.string.game_video_title), console?.displayName, back)
    VideoQualityOptions(console)
}

@Composable
internal fun ColumnScope.GameVideoQualityFace(rom: Rom, enabled: Boolean, back: () -> Unit) {
    NavGroup(contain = NavAxis.Both) {
        FaceHeader(stringResource(R.string.game_video_title), rom.displayName, { if (enabled) back() })
        CardBody(enabled, contain = null) { VideoQualityOptions(rom.console, GameOverrides.keyOf(rom), enabled) }
    }
    Spacer(Modifier.height(2.dp))
    PopupFooter("A" to stringResource(R.string.panel_hint_choose), "B" to stringResource(R.string.panel_hint_back))
}

internal fun hasIntegratedVideo(context: Context, console: Console): Boolean =
    if (console == Console.DS) Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    else RetroSystem.of(console)?.let { File(context.applicationInfo.nativeLibraryDir, it.coreLibrary).isFile } == true

@Composable
private fun VideoQualityOptions(console: Console?, game: String? = null, enabled: Boolean = true) {
    val context = LocalContext.current
    val store = remember(context) { VideoPreferences(context) }
    val id = console?.name
    var video by remember(store, id, game) { mutableStateOf(store.read(id, game)) }
    var override by remember(store, id, game) { mutableStateOf(id != null && store.hasOverride(id, game)) }
    var frames by remember(store, id, game) { mutableStateOf(store.frameGenerationOverride(id, game)) }
    val editsEnabled = id == null || override
    val effectsEnabled = editsEnabled && VideoSettings.supportsEffects
    val canGenerate = remember(context, console) {
        (console == null || console == Console.N64) && hasIntegratedVideo(context, Console.N64)
    }

    fun update(next: VideoSettings) {
        store.save(next, id, game)
        video = next
    }

    PlateNote(stringResource(if (VideoSettings.supportsEffects) R.string.game_video_intro else R.string.game_video_legacy))
    if (id != null) {
        VideoQualityLine(
            card = game != null,
            enabled = enabled,
            id = "video-override",
            label = stringResource(if (game == null) R.string.game_video_override else R.string.game_video_override_game),
            glyph = SettingGlyph.Sliders,
            first = true,
            toggle = override,
            onClick = {
                if (override) store.inherit(id, game)
                else store.save(store.read(id.takeIf { game != null }), id, game)
                override = !override
                video = store.read(id, game)
            },
        )
    }
    val scalingLabel: @Composable (VideoScaling) -> String = {
        stringResource(when (it) {
            VideoScaling.Original -> R.string.game_video_original
            VideoScaling.Pixel -> R.string.game_video_pixel
            VideoScaling.Adaptive -> R.string.game_video_adaptive
        })
    }
    VideoQualityLine(
        card = game != null,
        enabled = enabled,
        id = "video-scaling",
        label = stringResource(R.string.game_video_scaling),
        glyph = SettingGlyph.Screen,
        first = id == null,
        blocked = !effectsEnabled,
        body = stringResource(R.string.game_video_scaling_body),
        cycle = enumCycle(VideoScaling.entries, video.scaling, scalingLabel) { update(video.copy(scaling = it)) },
    )
    val filterLabel: @Composable (VideoFilter) -> String = {
        stringResource(when (it) {
            VideoFilter.None -> R.string.game_video_no_filter
            VideoFilter.Scanlines -> R.string.game_video_scanlines
            VideoFilter.Lcd -> R.string.game_video_lcd
            VideoFilter.Crt -> R.string.game_video_crt
        })
    }
    VideoQualityLine(
        card = game != null,
        enabled = enabled,
        id = "video-filter",
        label = stringResource(R.string.game_video_filter),
        glyph = SettingGlyph.Sliders,
        blocked = !effectsEnabled,
        cycle = enumCycle(VideoFilter.entries, video.filter, filterLabel) { update(video.copy(filter = it)) },
    )
    VideoQualityLine(
        card = game != null,
        enabled = enabled,
        id = "video-filter-strength",
        label = stringResource(R.string.game_video_filter_strength),
        glyph = SettingGlyph.Sliders,
        blocked = !effectsEnabled || video.filter == VideoFilter.None,
        cycle = CardCycle(stringResource(R.string.jingle_percent, video.filterStrength), video.filterStrength / 5, 0) { step ->
            update(video.copy(filterStrength = (video.filterStrength + 5 * step).coerceIn(0, 100)))
        },
    )
    val borderLabel: @Composable (VideoBorder) -> String = {
        stringResource(when (it) {
            VideoBorder.Original -> R.string.game_video_original
            VideoBorder.Black -> R.string.game_video_border_black
            VideoBorder.Graphite -> R.string.game_video_border_graphite
            VideoBorder.Cabinet -> R.string.game_video_border_cabinet
        })
    }
    VideoQualityLine(
        card = game != null,
        enabled = enabled,
        id = "video-border",
        label = stringResource(R.string.game_video_border),
        glyph = SettingGlyph.Screen,
        first = id == null && !effectsEnabled,
        blocked = !editsEnabled,
        cycle = enumCycle(VideoBorder.entries, video.border, borderLabel) { update(video.copy(border = it)) },
    )
    if (canGenerate) {
        val options = if (id == null) listOf(FrameGeneration.Off, FrameGeneration.X2)
            else listOf(null, FrameGeneration.Off, FrameGeneration.X2)
        val current = if (id == null) frames ?: FrameGeneration.Off else frames
        val inherited = store.frameGeneration(id.takeIf { game != null })
        VideoQualityLine(
            card = game != null,
            enabled = enabled,
            id = "video-frames",
            label = stringResource(R.string.game_video_frames),
            glyph = SettingGlyph.Motion,
            body = stringResource(R.string.game_video_frames_body),
            bodyOnCard = true,
            cycle = enumCycle(options, current, {
                when (it) {
                    null -> stringResource(R.string.game_video_frames_inherit, frameGenerationLabel(inherited))
                    else -> frameGenerationLabel(it)
                }
            }) {
                store.saveFrameGeneration(it, id, game)
                frames = it
            },
        )
    }
    if (id == null) {
        SettingLine(
            id = "video-reset",
            label = stringResource(R.string.game_video_reset),
            glyph = SettingGlyph.Refresh,
            blocked = video == VideoSettings() && frames != FrameGeneration.X2,
            onClick = {
                update(VideoSettings())
                store.saveFrameGeneration(null)
                frames = null
            },
        )
    }
}

@Composable
private fun frameGenerationLabel(value: FrameGeneration): String =
    stringResource(if (value == FrameGeneration.X2) R.string.game_video_frames_double else R.string.game_video_frames_off)

@Composable
private fun VideoQualityLine(
    card: Boolean,
    enabled: Boolean,
    id: String,
    label: String,
    glyph: SettingGlyph,
    first: Boolean = false,
    blocked: Boolean = false,
    toggle: Boolean? = null,
    body: String? = null,
    bodyOnCard: Boolean = false,
    cycle: CardCycle? = null,
    onClick: (() -> Unit)? = null,
) {
    if (card) {
        CardLine(
            label = label,
            glyph = { drawSettingGlyph(glyph, it) },
            onClick = onClick ?: { if (cycle != null) cycle.turn(1) },
            enabled = enabled,
            preferred = first,
            blocked = blocked,
            plain = true,
            sub = body.takeIf { bodyOnCard },
            maxSubLines = 4,
            cycle = cycle,
            trailing = toggle?.let { { MiniToggle(it) } },
        )
    } else {
        SettingLine(id, label, glyph, onClick, first = first, blocked = blocked, toggle = toggle, body = body, cycle = cycle)
    }
}
