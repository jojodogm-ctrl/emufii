package eu.emufii.app.ui.screens.music

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.audio.BedTrack
import eu.emufii.app.audio.JukeboxController.Mode
import eu.emufii.app.audio.JukeboxController.QueueState
import eu.emufii.app.library.Rom
import eu.emufii.app.music.JukeboxCatalog
import eu.emufii.app.music.JukeboxLibrary
import eu.emufii.app.ui.Soundtrack
import eu.emufii.app.ui.nav.NavGroup
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyphIcon
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.InsetShape
import eu.emufii.app.ui.theme.accentUi

internal class PlayerControls(
    val state: QueueState,
    val queueOpen: Boolean,
    val canShuffle: Boolean,
    val mix: () -> Unit,
    val openQueue: () -> Unit,
)

@Composable
internal fun Mode.label(): String = stringResource(when (this) {
    Mode.Personal -> R.string.music_personal
    Mode.Favorites -> R.string.music_favorites
    Mode.All -> R.string.music_all
    Mode.Manual -> R.string.music_queue_manual
})

@Composable
private fun RowScope.QueueTitle(track: BedTrack, game: Rom?) {
    if (game != null) MusicCover(game, Modifier.size(29.dp, 40.dp))
    else SettingGlyphIcon(SettingGlyph.Music, accentUi(), size = 22.dp)
    Column(Modifier.weight(1f)) {
        Text(track.title, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        val origin = game?.displayName ?: track.gameTitle
        if (origin.isNotBlank()) Text(origin, fontSize = 12.sp, lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun UpcomingPanel(controls: PlayerControls, faces: Map<String, Rom>, active: Boolean) {
    val preview = controls.state.upcoming.take(2)
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface.copy(alpha = .94f), InsetShape)
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = .12f), InsetShape).padding(12.dp)) {
            Row(Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.music_up_next), Modifier.weight(1f), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                Text(controls.state.mode.label(), fontSize = 12.sp, color = accentUi(), maxLines = 1)
                MusicButton(MusicGlyph.Queue, stringResource(R.string.music_up_next), active, controls.openQueue,
                    selected = controls.queueOpen, count = controls.state.manual.size)
            }
            MusicSwap(preview, preview, Modifier.fillMaxWidth()) { tracks, current ->
                Column {
                    if (tracks.isEmpty()) Text(stringResource(R.string.music_queue_empty), fontSize = 13.sp, lineHeight = 16.sp)
                    tracks.forEachIndexed { index, track ->
                        Row(Modifier.fillMaxWidth().skyTap(InsetShape, enabled = active && current) {
                            val entry = controls.state.manual.getOrNull(index)?.takeIf { controls.state.mode == Mode.Manual }
                            if (entry == null) Soundtrack.jump(track) else Soundtrack.take(entry.id)
                        }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QueueTitle(track, faces[track.game])
                            Text(duration(track.seconds), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun QueueShelf(
    state: QueueState, faces: Map<String, Rom>, playback: State<Soundtrack.NowPlaying?>,
    active: Boolean, openingFrame: Int, controls: PlayerControls,
) {
    val manual = state.mode == Mode.Manual
    val entries = if (manual) state.manual else emptyList()
    val tracks = state.upcoming
    val playing by remember(playback) { derivedStateOf { playback.value?.track } }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var index by remember { mutableIntStateOf(0) }
    val selected = entries.indexOfFirst { it.id == selectedId }.takeIf { it >= 0 } ?: index.coerceAtMost(tracks.lastIndex)
    val focused = entries.getOrNull(selected)
    fun select(i: Int) {
        index = i
        selectedId = entries.getOrNull(i)?.id
    }
    fun play(i: Int) {
        val entry = entries.getOrNull(i)
        if (entry == null) Soundtrack.jump(tracks[i]) else Soundtrack.take(entry.id)
    }
    NavGroup(entry = true) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (manual) state.mode.label() else stringResource(R.string.music_mix_active, state.mode.label()),
                        fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!manual && state.manual.isNotEmpty()) Text(stringResource(R.string.music_queue_paused),
                        fontSize = 12.sp, lineHeight = 14.sp)
                }
                if (entries.isNotEmpty()) MusicAction(R.string.settings_entry_clear, SettingGlyph.Trash, active, onClick = Soundtrack::clear)
                MusicButton(MusicGlyph.Shuffle, stringResource(if (manual) R.string.music_shuffle else R.string.music_shuffle_off),
                    controls.canShuffle, controls.mix, active = active, selected = !manual)
            }
            playing?.let { track ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayingMark(accentUi(), playback, active)
                    Text(track.title, Modifier.weight(1f), color = accentUi(), maxLines = 1, fontSize = 14.sp,
                        fontWeight = FontWeight.Bold, overflow = TextOverflow.Ellipsis)
                }
            }
            if (tracks.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(14.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.music_queue_empty), fontSize = 14.sp)
                }
                return@Column
            }
            NavShortcut(NavKey.L1, NavKey.R1, NavKey.R3, enabled = active && focused != null) {
                if (focused != null) when (it) {
                    NavKey.L1 -> Soundtrack.moveUp(focused.id)
                    NavKey.R1 -> Soundtrack.moveDown(focused.id)
                    else -> Soundtrack.remove(focused.id)
                }
            }
            MusicList(tracks, { it.key }, selected, ::select, ::play, false, openingFrame, true, null,
                active, Modifier.fillMaxWidth(), backToAlbums = false,
                rowKey = { i -> entries.getOrNull(i)?.id?.let { "entry:$it" } ?: "next:" + tracks[i].key },
                animatePlacement = true) { i, track ->
                val entry = entries.getOrNull(i)
                QueueTitle(track, faces[track.game])
                if (entry == null) {
                    Text(duration(track.seconds), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                } else {
                    QueueAction(R.string.music_queue_up, "↑", active && i > 0) { select(i); Soundtrack.moveUp(entry.id) }
                    QueueAction(R.string.music_queue_down, "↓", active && i < entries.lastIndex) { select(i); Soundtrack.moveDown(entry.id) }
                    QueueAction(R.string.music_queue_remove, "×", active) { select(i); Soundtrack.remove(entry.id) }
                }
            }
        }
    }
}

@Composable
private fun QueueAction(label: Int, glyph: String, enabled: Boolean, action: () -> Unit) {
    val description = stringResource(label)
    Box(Modifier.size(48.dp).focusProperties { canFocus = false }.semantics { contentDescription = description }
        .tap(enabled = enabled, role = Role.Button, onClick = action), contentAlignment = Alignment.Center) {
        Text(glyph, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .3f),
            fontSize = 19.sp, fontWeight = FontWeight.Bold)
    }
}

private data class HiddenItem(val id: String, val title: String, val album: Boolean)

@Composable
internal fun HiddenShelf(library: JukeboxLibrary, catalog: JukeboxCatalog, active: Boolean, openingFrame: Int) {
    val items = remember(library) {
        library.hiddenAlbums.map { HiddenItem(it.rom.libraryKey, it.rom.displayName, true) } +
            library.hiddenTracks.map { HiddenItem(it.key, it.title + " · " + it.gameTitle, false) }
    }
    var index by remember { mutableIntStateOf(0) }
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.music_hidden_empty)) }
        return
    }
    NavGroup(entry = true) {
        MusicList(items, { it.id }, index.coerceAtMost(items.lastIndex), { index = it }, { i ->
            val item = items[i]
            if (item.album) catalog.setAlbumHidden(item.id, false) else catalog.setTrackHidden(item.id, false)
        }, false, openingFrame, true, null, active, Modifier.fillMaxWidth(), backToAlbums = false, animatePlacement = true) { _, item ->
            SettingGlyphIcon(if (item.album) SettingGlyph.Shelf else SettingGlyph.Music, accentUi(), size = 18.dp)
            Text(item.title, Modifier.weight(1f), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.music_restore), fontSize = 13.sp, color = accentUi())
        }
    }
}
