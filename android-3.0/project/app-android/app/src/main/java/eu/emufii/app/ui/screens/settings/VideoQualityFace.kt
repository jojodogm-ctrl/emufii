package eu.emufii.app.ui.screens.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.video.VideoBorder
import eu.emufii.video.VideoFilter
import eu.emufii.video.VideoPreferences
import eu.emufii.video.VideoScaling
import eu.emufii.video.VideoSettings

@Composable
internal fun VideoQualityFace(console: Console?, back: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { VideoPreferences(context) }
    val id = console?.name
    var video by remember(store, id) { mutableStateOf(store.read(id)) }
    var override by remember(store, id) { mutableStateOf(id != null && store.hasOverride(id)) }
    val editsEnabled = id == null || override
    val effectsEnabled = editsEnabled && VideoSettings.supportsEffects

    fun update(next: VideoSettings) {
        store.save(next, id)
        video = next
    }

    FaceHeader(stringResource(R.string.game_video_title), console?.displayName, back)
    Text(
        stringResource(if (VideoSettings.supportsEffects) R.string.game_video_intro else R.string.game_video_legacy),
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (id != null) {
        SettingLine(
            id = "video-override",
            label = stringResource(R.string.game_video_override),
            glyph = SettingGlyph.Sliders,
            first = true,
            toggle = override,
            onClick = {
                if (override) store.useGlobal(id) else store.save(store.read(), id)
                override = !override
                video = store.read(id)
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
    SettingLine(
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
    SettingLine(
        id = "video-filter",
        label = stringResource(R.string.game_video_filter),
        glyph = SettingGlyph.Sliders,
        blocked = !effectsEnabled,
        cycle = enumCycle(VideoFilter.entries, video.filter, filterLabel) { update(video.copy(filter = it)) },
    )
    SettingLine(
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
    SettingLine(
        id = "video-border",
        label = stringResource(R.string.game_video_border),
        glyph = SettingGlyph.Screen,
        first = id == null && !effectsEnabled,
        blocked = !editsEnabled,
        cycle = enumCycle(VideoBorder.entries, video.border, borderLabel) { update(video.copy(border = it)) },
    )
    if (id == null) {
        SettingLine(
            id = "video-reset",
            label = stringResource(R.string.game_video_reset),
            glyph = SettingGlyph.Refresh,
            blocked = video == VideoSettings(),
            onClick = { update(VideoSettings()) },
        )
    }
}
