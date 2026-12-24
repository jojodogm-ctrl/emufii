package eu.emufii.app.ui.screens.settings

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.theme.ArtScreen
import eu.emufii.app.theme.ArtSurface
import eu.emufii.app.theme.ThemeArtLayer
import eu.emufii.app.theme.ThemeArtStore
import eu.emufii.app.ui.screens.library.PopupTokens
import eu.emufii.app.ui.wallpaper.ArtScenePreview

internal val SettingsFace.hasScenePreview get() = when (this) {
    SettingsFace.AssetGames, SettingsFace.Scene, SettingsFace.Events, SettingsFace.Behaviors,
    SettingsFace.AssetEditLayer, SettingsFace.AssetBankPlace, SettingsFace.AssetPlace, SettingsFace.AssetBankGamePlace -> true
    else -> false
}

@Composable
internal fun workshopInfo(face: SettingsFace): RowInfo? {
    val (title, body) = when (face) {
        SettingsFace.AssetGames -> R.string.asset_workshop to R.string.asset_workshop_body
        SettingsFace.Resources -> R.string.rack_resources to R.string.rack_resources_body
        SettingsFace.Scene -> R.string.rack_scene to R.string.rack_scene_body
        SettingsFace.Events -> R.string.rack_events to R.string.rack_events_body
        SettingsFace.Behaviors -> R.string.rack_behaviors to R.string.rack_behaviors_body
        SettingsFace.AssetSounds -> R.string.rack_sounds to R.string.rack_wav_tip
        SettingsFace.AssetTools -> R.string.rack_tools to R.string.rack_formats
        SettingsFace.AssetBank -> R.string.asset_bank to R.string.asset_bank_body
        SettingsFace.AssetImages -> R.string.rack_resources to R.string.asset_game_workshop_body
        else -> return null
    }
    return RowInfo(stringResource(title), null, stringResource(body), glyph = SettingGlyph.Layout)
}

@Composable
internal fun ShareDraft(host: SettingsHost, layer: ThemeArtLayer, replay: Int) {
    SideEffect {
        host.assets.draft = layer
        host.assets.demo = replay
    }
    DisposableEffect(host) {
        onDispose {
            host.assets.draft = null
            host.assets.demo = 0
        }
    }
}

@Composable
internal fun WorkshopStage(host: SettingsHost, modifier: Modifier = Modifier) {
    val store = ThemeArtStore.get(host.context)
    val project by store.project.collectAsStateWithLifecycle()
    val theme = assetTheme()
    val draft = host.assets.draft
    val saved = project.layers.filter { it.theme == theme && it.id != draft?.id }
    val focus = draft ?: saved.find { it.id == host.assets.ruleId }
    val screen = focus?.screen ?: ArtScreen.Main
    val game = focus?.game
    val visible = (saved + listOfNotNull(draft)).filter {
        it.screen == screen && (it.game == null || it.game == game) && when (it.surface) {
            ArtSurface.Background, ArtSurface.Foreground -> true
            else -> it.surface == focus?.surface
        }
    }.sortedWith(compareBy({ it.surface.ordinal }, { it.order })).mapNotNull { item ->
        project.asset(item.asset)?.let { item to store.picture(it) }
    }
    val ratio = if (screen == ArtScreen.Main) 16f / 9f else 1240f / 1080f
    BoxWithConstraints(modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(PopupTokens.itemCorner))) {
        HeroPreview(true, host.assets.targetGame ?: host.sample, fullBleed = false, logoWidth = maxWidth * 0.5f,
            logoHeight = maxHeight * 0.4f, modifier = Modifier.fillMaxSize())
        ArtScenePreview(visible, preview = host.assets.demo, editing = true, silent = true)
    }
}
