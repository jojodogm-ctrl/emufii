package eu.emufii.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.theme.replaceMotion
import eu.emufii.app.theme.ArtMotion
import eu.emufii.app.theme.ArtScreen
import eu.emufii.app.theme.ArtSurface
import eu.emufii.app.theme.ArtTrigger
import eu.emufii.app.theme.ThemeArtStore
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.wallpaper.ArtScenePreview
import eu.emufii.app.ui.wallpaper.LocalArtScene
import eu.emufii.app.ui.wallpaper.sceneInput
import kotlinx.coroutines.launch

internal val ArtTrigger.title get() = when (this) {
    ArtTrigger.Auto -> R.string.rack_auto
    ArtTrigger.Enter -> R.string.rack_enter
    ArtTrigger.Change -> R.string.rack_change
    ArtTrigger.Touch -> R.string.rack_touch
    ArtTrigger.Idle -> R.string.rack_idle
    ArtTrigger.Hour -> R.string.rack_hour
    ArtTrigger.Month -> R.string.rack_month
    ArtTrigger.Contact -> R.string.rack_contact
}

@Composable
internal fun RuleEditor(host: SettingsHost, back: () -> Unit, events: Boolean) {
    val store = remember(host) { ThemeArtStore.get(host.context) }
    val project by store.project.collectAsStateWithLifecycle()
    val theme = assetTheme()
    val layers = project.layers.filter { it.theme == theme }.sortedBy { it.order }
    FaceHeader(stringResource(if (events) R.string.rack_events else R.string.rack_behaviors), null, back)
    if (layers.isEmpty()) {
        PlateNote(stringResource(R.string.rack_empty))
        SettingLine("add", stringResource(R.string.rack_add), SettingGlyph.Grid, first = true, opens = SettingsFace.AssetBank)
        return
    }
    val selected = layers.find { it.id == host.assets.ruleId } ?: layers.first()
    val drafts = remember { androidx.compose.runtime.mutableStateMapOf<String, eu.emufii.app.theme.ThemeArtLayer>() }
    var layer by remember(selected) { mutableStateOf(drafts[selected.id] ?: selected) }
    val asset = project.asset(layer.asset) ?: return
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var replay by remember(selected) { mutableIntStateOf(0) }
    val failure = stringResource(R.string.asset_save_failed)
    ShareDraft(host, layer, replay)
    val ratio = if (layer.screen == ArtScreen.Main) 16f / 9f else 1240f / 1080f
    val neighbors = layers.filter {
        it.id != layer.id && it.surface == layer.surface && it.screen == layer.screen &&
            (it.game == null || it.game == layer.game)
    }
    SettingLine("actor", stringResource(R.string.rack_layer), SettingGlyph.Layout, first = true,
        cycle = artCycle(layers, selected, { "${layers.indexOf(it) + 1} · ${it.label}" }) {
            drafts[selected.id] = layer
            host.assets.ruleId = it.id
        })
    val scene = (neighbors.map { drafts[it.id] ?: it } + layer).sortedBy { it.order }.mapNotNull { item ->
        project.asset(item.asset)?.let { item to store.picture(it) }
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        ArtScenePreview(scene, Modifier.widthIn(max = 112.dp * ratio).fillMaxWidth().aspectRatio(ratio)
            .background(MaterialTheme.colorScheme.surfaceVariant).sceneInput(LocalArtScene.current.input),
            preview = replay, editing = true)
    }
    if (events) {
        val triggers = ArtTrigger.entries.filter {
            when (it) {
                ArtTrigger.Contact -> neighbors.isNotEmpty()
                ArtTrigger.Change -> layer.surface == ArtSurface.Background || layer.surface == ArtSurface.Foreground
                else -> true
            }
        }
        SettingLine("trigger", stringResource(R.string.rack_trigger), SettingGlyph.Clock,
            cycle = artCycle(triggers, layer.trigger, { stringResource(it.title) }) {
                layer = layer.copy(trigger = it, condition = when (it) {
                    ArtTrigger.Idle -> 5
                    ArtTrigger.Month -> 1
                    else -> 0
                }, target = if (it == ArtTrigger.Contact) neighbors.first().id else null)
            })
        when (layer.trigger) {
            ArtTrigger.Contact -> if (neighbors.isNotEmpty()) {
                val target = neighbors.find { it.id == layer.target } ?: neighbors.first()
                SettingLine("target", stringResource(R.string.rack_target), SettingGlyph.Layout,
                    cycle = artCycle(neighbors, target, { "${layers.indexOf(it) + 1} · ${it.label}" }) {
                        layer = layer.copy(target = it.id)
                    })
            }
            ArtTrigger.Month, ArtTrigger.Hour, ArtTrigger.Idle -> {
                val range = when (layer.trigger) {
                    ArtTrigger.Hour -> 0..23
                    ArtTrigger.Month -> 1..12
                    else -> 1..60
                }
                val label = if (layer.trigger == ArtTrigger.Idle) R.string.rack_seconds else layer.trigger.title
                SettingLine("condition", stringResource(label), SettingGlyph.Clock,
                    cycle = artCycle(range.toList(), layer.condition, { it.toString() }) { layer = layer.copy(condition = it) })
            }
            else -> Unit
        }
        SettingLine("delay", stringResource(R.string.rack_delay), SettingGlyph.Clock,
            cycle = CardCycle("${layer.delayMs} ms", layer.delayMs / 100, 0) {
                layer = layer.copy(delayMs = (layer.delayMs + it * 100).coerceIn(0, 10000))
            })
        PlateNote(stringResource(R.string.rack_trigger_body))
    } else if (asset.ext == "wav") {
        PlateNote(stringResource(R.string.paint_event))
    } else {
        val motions = ArtMotion.entries.filter {
            when (it) {
                ArtMotion.Snow, ArtMotion.Burst -> asset.ext != "obj" && asset.ticks.isEmpty() && !layer.fill
                else -> true
            }
        }
        SettingLine("motion", stringResource(R.string.asset_motion), SettingGlyph.Motion,
            cycle = artCycle(motions, layer.motion, { stringResource(it.label) }) { layer = layer.replaceMotion(it) })
        if (layer.motion !in listOf(ArtMotion.Still, ArtMotion.Follow)) {
            SettingLine("duration", stringResource(R.string.asset_duration), SettingGlyph.Clock,
                cycle = CardCycle("${layer.duration} ms", layer.duration / 100, 0) {
                    layer = layer.copy(duration = (layer.duration + it * 100).coerceIn(200, 3000))
                })
            if (layer.motion != ArtMotion.Snow) {
                SettingLine("repeat", stringResource(R.string.rack_repeat), SettingGlyph.Refresh, toggle = layer.loops,
                    onClick = {
                        layer = layer.copy(repeat = !layer.loops,
                            trigger = if (layer.trigger == ArtTrigger.Auto && layer.loops) ArtTrigger.Enter else layer.trigger)
                    })
            }
        }
        if (layer.motion in listOf(ArtMotion.Walk, ArtMotion.Fly, ArtMotion.Jump, ArtMotion.Bounce)) {
            ArtAmount("travel", R.string.rack_distance, layer.travel, 0.05f) { layer = layer.copy(travel = it) }
        }
        val sounds = listOf(null) + project.assets.filter { it.ext == "wav" }
        SettingLine("clip", stringResource(R.string.rack_sound), SettingGlyph.Sound,
            cycle = artCycle(sounds, project.asset(layer.sound.orEmpty()), { it?.label ?: stringResource(R.string.rack_none) }) {
                layer = layer.copy(sound = it?.id)
            })
    }
    SettingLine("play", stringResource(R.string.rack_preview), SettingGlyph.Eye, onClick = { replay++ })
    SettingLine("apply", stringResource(R.string.rack_rule_save), SettingGlyph.Check, blocked = saving, onClick = {
        val changes = (drafts + (selected.id to layer)).values.toList()
        saving = true
        scope.launch {
            try {
                if (store.putLayers(changes)) back() else Notices.error(failure)
            } finally {
                saving = false
            }
        }
    })
}
