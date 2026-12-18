package eu.emufii.app.ui.screens.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.audio.BedTrack
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.Soundtrack
import eu.emufii.app.ui.nav.NavGroup
import eu.emufii.app.ui.screens.library.KeyFace
import eu.emufii.app.ui.screens.library.drawStarGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyphIcon
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.InsetShape
import eu.emufii.app.ui.theme.accentUi

@Composable
internal fun FavoriteStar(filled: Boolean, ink: Color, size: Dp) {
    Canvas(Modifier.size(size)) { drawStarGlyph(ink, filled) }
}

@Composable
internal fun FavoriteShelf(
    tracks: List<BedTrack>, faces: Map<String, Rom>, playback: State<Soundtrack.NowPlaying?>, active: Boolean, openingFrame: Int,
    pending: Int, favoriteKeys: Set<String>, onToggle: (String) -> Unit, onBrowse: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val accent = accentUi()
    NavGroup(entry = true) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(pluralStringResource(R.plurals.music_track_count, tracks.size, tracks.size), color = colors.onSurface,
                        fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                    if (tracks.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SettingGlyphIcon(SettingGlyph.Clock, colors.onSurfaceVariant, size = 12.dp)
                        Text(duration(remember(tracks) { tracks.sumOf { it.seconds } }), color = colors.onSurfaceVariant, fontSize = 12.sp)
                    }
                }
                val ink = if (tracks.isNotEmpty()) accent else colors.onSurfaceVariant
                Row(Modifier.skyTap(InsetShape, enabled = active && tracks.isNotEmpty()) { Soundtrack.playFavorites() }
                    .background(ink.copy(alpha = 0.1f), InsetShape).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Canvas(Modifier.size(16.dp)) { drawShuffle(ink) }
                    Text(stringResource(R.string.music_shuffle_favorites), color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    KeyFace("X", 18.dp, ink.copy(alpha = 0.12f), ink, 10.sp)
                }
            }
            if (tracks.isNotEmpty()) {
                MusicTracks(tracks, playback, active, openingFrame, preferred = true, favoriteKeys = favoriteKeys,
                    onToggle = onToggle, faces = faces, onPlay = { Soundtrack.playFavorites(tracks[it].key) })
            } else {
                val message = when {
                    favoriteKeys.isEmpty() -> R.string.music_favorites_empty_hint
                    pending > 0 -> R.string.music_favorites_loading
                    else -> R.string.music_favorites_unavailable
                }
                Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                    FavoriteStar(false, accent, 28.dp)
                    Text(stringResource(if (favoriteKeys.isEmpty()) R.string.music_favorites_empty else R.string.music_favorites),
                        color = colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    Text(stringResource(message), color = colors.onSurfaceVariant, fontSize = 13.sp, textAlign = TextAlign.Center)
                    Box(Modifier.skyTap(InsetShape, enabled = active, preferred = true, onClick = onBrowse)
                        .background(accent.copy(alpha = 0.1f), InsetShape).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.music_browse_albums), color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun MusicTracks(
    queue: List<BedTrack>, playback: State<Soundtrack.NowPlaying?>, active: Boolean, openingFrame: Int, preferred: Boolean,
    favoriteKeys: Set<String>, onToggle: (String) -> Unit, faces: Map<String, Rom>? = null, entryKey: String? = null,
    finishEntry: () -> Unit = {}, onPlay: (Int) -> Unit,
) {
    val playing by remember(playback) { derivedStateOf { playback.value?.track?.key } }
    var trackKey by rememberSaveable { mutableStateOf<String?>(null) }
    var lastIndex by rememberSaveable { mutableIntStateOf(0) }
    val selectedKey = entryKey ?: trackKey
    val selected = remember(queue, selectedKey, lastIndex) {
        queue.indexOfFirst { it.key == selectedKey }.takeIf { it >= 0 } ?: lastIndex.coerceIn(queue.indices)
    }
    fun select(index: Int) {
        finishEntry()
        lastIndex = index
        trackKey = queue[index].key
    }
    val label = stringResource(if (queue[selected].key in favoriteKeys) R.string.menu_favorite_remove else R.string.menu_favorite_add)
    MusicList(
        items = queue, itemKey = { it.key }, selected = selected, onSelect = ::select,
        onActivate = { select(it); onPlay(it) }, albums = false, openingFrame = openingFrame, preferred = preferred,
        entryKey = entryKey, onEntryVisible = { select(selected) }, active = active, modifier = Modifier.fillMaxWidth(),
        onFavorite = { select(selected); onToggle(queue[selected].key) }, favoriteLabel = label, backToAlbums = faces == null,
    ) { i, track ->
        val colors = MaterialTheme.colorScheme
        val accent = accentUi()
        val on = track.key == playing
        val game = faces?.get(track.game)
        if (faces != null) Box(Modifier.size(32.dp, 44.dp)) {
            if (game != null) MusicCover(game, Modifier.fillMaxSize())
            if (on) Box(Modifier.align(Alignment.BottomEnd).background(colors.surface, InsetShape)) { PlayingMark(accent, playback, active) }
        } else Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
            if (on) PlayingMark(accent, playback, active)
            else Text("${i + 1}", color = colors.onSurfaceVariant, fontSize = 13.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(track.title, fontWeight = if (on || faces != null) FontWeight.Bold else FontWeight.Medium,
                color = if (on) accent else colors.onSurface, fontSize = 15.sp, lineHeight = 17.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (faces != null) {
                val origin = game?.let { "${it.displayName} · ${it.console.label}" } ?: track.gameTitle
                Text(origin, color = colors.onSurfaceVariant, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(duration(track.seconds), color = colors.onSurfaceVariant, fontSize = 13.sp)
        val saved = track.key in favoriteKeys
        val action = stringResource(if (saved) R.string.music_remove_favorite_track else R.string.music_add_favorite_track, track.title)
        Box(Modifier.size(48.dp).focusProperties { canFocus = false }
            .semantics { contentDescription = action; toggleableState = ToggleableState(saved) }
            .tap(enabled = active, role = Role.Checkbox) { onToggle(track.key) }, contentAlignment = Alignment.Center) {
            FavoriteStar(saved, if (saved) accent else colors.onSurfaceVariant, 17.dp)
        }
    }
}
