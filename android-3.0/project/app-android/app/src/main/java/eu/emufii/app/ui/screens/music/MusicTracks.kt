package eu.emufii.app.ui.screens.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.platform.LocalContext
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
import eu.emufii.app.audio.JukeboxController.Mode
import eu.emufii.app.library.Rom
import eu.emufii.app.music.JukeboxCatalog
import eu.emufii.app.ui.Soundtrack
import eu.emufii.app.ui.nav.NavGroup
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.screens.library.KeyFace
import eu.emufii.app.ui.screens.library.drawStarGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyphIcon
import eu.emufii.app.ui.sky.SkyGlyph
import eu.emufii.app.ui.sky.SkyIcon
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.InsetShape
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi

@Composable
internal fun FavoriteStar(filled: Boolean, ink: Color, size: Dp) {
    Canvas(Modifier.size(size)) { drawStarGlyph(ink, filled) }
}

@Composable
internal fun MusicAction(
    label: Int, glyph: SettingGlyph?, active: Boolean, primary: Boolean = false, preferred: Boolean = false, onClick: () -> Unit,
) {
    val ink = if (primary) onAccentUi() else MaterialTheme.colorScheme.onSurface
    val fill = if (primary) accentUi() else ink.copy(alpha = .08f)
    val title = stringResource(label)
    Row(
        Modifier.minimumInteractiveComponentSize().heightIn(min = 34.dp)
            .skyTap(InsetShape, enabled = active, preferred = preferred, ringWidth = 3.dp, ringMax = 3.dp, onClick = onClick)
            .background(fill).padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) SettingGlyphIcon(glyph, ink, size = 15.dp) else SkyIcon(SkyGlyph.Add, ink, size = 15.dp)
        Text(title, color = ink, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 16.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun TrackShelf(
    tracks: List<BedTrack>, personal: Boolean, faces: Map<String, Rom>, playback: State<Soundtrack.NowPlaying?>,
    active: Boolean, openingFrame: Int, pending: Int, favoriteKeys: Set<String>, onToggle: (String) -> Unit,
    editing: Boolean, mode: Mode, unavailable: List<BedTrack>, choose: () -> Unit, onBrowse: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val accent = accentUi()
    val shown = if (personal && editing) tracks + unavailable else tracks
    val group = if (personal) Mode.Personal else Mode.Favorites
    val enabled = active && tracks.isNotEmpty()
    val selected = mode == group
    NavGroup(entry = true) {
        Column(Modifier.fillMaxSize()) {
            if (personal && unavailable.isNotEmpty()) {
                Text(stringResource(R.string.music_unavailable), Modifier.padding(horizontal = 10.dp),
                    fontSize = 12.sp, lineHeight = 15.sp, color = colors.onSurfaceVariant)
            }
            if (shown.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(pluralStringResource(R.plurals.music_track_count, shown.size, shown.size), Modifier.weight(1f),
                        color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                    if (!editing) {
                        val label = when {
                            selected -> R.string.music_shuffle_off
                            personal -> R.string.music_shuffle_personal
                            else -> R.string.music_shuffle_favorites
                        }
                        Row(Modifier.semantics { toggleableState = ToggleableState(selected) }
                            .skyTap(InsetShape, enabled = enabled) { Soundtrack.shuffle(group) }
                            .background(accent.copy(alpha = if (selected) .22f else .09f), InsetShape).padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Canvas(Modifier.size(16.dp)) { drawShuffle(accent) }
                            Text(stringResource(label), color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            KeyFace("X", 18.dp, accent.copy(alpha = .12f), accent, 10.sp)
                        }
                    }
                }
                MusicTracks(shown, playback, active, openingFrame, preferred = true, favoriteKeys = favoriteKeys,
                    onToggle = onToggle, faces = faces, editing = editing, onPlay = {
                        if (personal) Soundtrack.playQueue(tracks, it) else Soundtrack.playFavorites(tracks[it].key)
                    })
            } else {
                val message = when {
                    personal -> R.string.music_personal_hint
                    favoriteKeys.isEmpty() -> R.string.music_favorites_empty_hint
                    pending > 0 -> R.string.music_favorites_loading
                    else -> R.string.music_favorites_unavailable
                }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                    if (personal) SettingGlyphIcon(SettingGlyph.Music, accent, size = 28.dp) else FavoriteStar(false, accent, 28.dp)
                    Text(stringResource(if (personal) R.string.music_personal_title else R.string.music_favorites_empty),
                        color = colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    Text(stringResource(message), color = colors.onSurfaceVariant, fontSize = 13.sp, textAlign = TextAlign.Center)
                    MusicAction(if (personal) R.string.music_choose else R.string.music_browse_albums,
                        if (personal) null else SettingGlyph.Shelf, active, primary = true, preferred = true, onClick = if (personal) choose else onBrowse)
                }
            }
        }
    }
}

@Composable
internal fun MusicTracks(
    queue: List<BedTrack>, playback: State<Soundtrack.NowPlaying?>, active: Boolean, openingFrame: Int, preferred: Boolean,
    favoriteKeys: Set<String>, onToggle: (String) -> Unit, faces: Map<String, Rom>? = null, entryKey: String? = null,
    editing: Boolean = false, finishEntry: () -> Unit = {}, width: Dp = Dp.Infinity, onPlay: (Int) -> Unit,
) {
    if (queue.isEmpty()) return
    val context = LocalContext.current
    val catalog = remember(context) { JukeboxCatalog.get(context) }
    val playing by remember(playback) { derivedStateOf { playback.value?.track?.key } }
    var trackKey by rememberSaveable { mutableStateOf<String?>(null) }
    var lastIndex by rememberSaveable { mutableIntStateOf(0) }
    val compact = width < 255.dp
    val actionWidth = if (compact) 36.dp else 48.dp
    val selectedKey = entryKey ?: trackKey
    val selected = remember(queue, selectedKey, lastIndex) {
        queue.indexOfFirst { it.key == selectedKey }.takeIf { it >= 0 } ?: lastIndex.coerceIn(queue.indices)
    }
    fun select(index: Int) {
        finishEntry()
        lastIndex = index
        trackKey = queue[index].key
    }
    fun remove(track: BedTrack) {
        if (track.file == null) catalog.removePersonal(track.key) else catalog.setTrackHidden(track.key, true)
    }
    fun add(track: BedTrack) {
        val pausedMix = Soundtrack.queue.value.mode != Mode.Manual
        Soundtrack.add(track)
        Notices.success(context.getString(if (pausedMix) R.string.music_queue_resumed else R.string.music_queue_added), key = "music-queue")
    }
    val label = stringResource(if (queue[selected].key in favoriteKeys) R.string.menu_favorite_remove else R.string.menu_favorite_add)
    MusicList(
        items = queue, itemKey = { it.key }, selected = selected, onSelect = ::select,
        onActivate = { select(it); if (editing) remove(queue[it]) else onPlay(it) }, albums = false, openingFrame = openingFrame, preferred = preferred,
        entryKey = entryKey, onEntryVisible = { select(selected) }, active = active, modifier = Modifier.fillMaxWidth(),
        onFavorite = if (editing) null else ({ select(selected); onToggle(queue[selected].key) }),
        onAdd = if (editing) null else ({ add(queue[selected]) }),
        favoriteLabel = label.takeUnless { editing }, backToAlbums = faces == null,
    ) { i, track ->
        val colors = MaterialTheme.colorScheme
        val accent = accentUi()
        val on = track.key == playing
        val game = faces?.get(track.game)
        if (faces != null) Box(Modifier.size(32.dp, 44.dp)) {
            if (game != null) MusicCover(game, Modifier.fillMaxSize())
            else SettingGlyphIcon(SettingGlyph.Music, accent, Modifier.align(Alignment.Center), 20.dp)
            if (on) Box(Modifier.align(Alignment.BottomEnd).background(colors.surface, InsetShape)) { PlayingMark(accent, playback, active) }
        } else if (!compact || on) Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
            if (on) PlayingMark(accent, playback, active)
            else Text("${i + 1}", color = colors.onSurfaceVariant, fontSize = 13.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(track.title, fontWeight = if (on || faces != null) FontWeight.Bold else FontWeight.Medium,
                color = if (on) accent else colors.onSurface, fontSize = if (compact) 13.sp else 15.sp, lineHeight = 17.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (faces != null) {
                val origin = game?.let { "${it.displayName} · ${it.console.label}" } ?: track.gameTitle
                Text(origin, color = colors.onSurfaceVariant, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (width >= 286.dp || editing && !compact) Text(duration(track.seconds), color = colors.onSurfaceVariant, fontSize = 12.sp)
        if (editing) {
            val label = stringResource(if (track.file == null) R.string.music_remove else R.string.music_hide_track)
            Box(Modifier.size(actionWidth, 48.dp).focusProperties { canFocus = false }.semantics { contentDescription = label }
                .tap(enabled = active, role = Role.Button) { remove(track) }, contentAlignment = Alignment.Center) {
                SettingGlyphIcon(if (track.file == null) SettingGlyph.Trash else SettingGlyph.Hide, colors.onSurfaceVariant, size = 18.dp)
            }
            return@MusicList
        }
        val saved = track.key in favoriteKeys
        val action = stringResource(if (saved) R.string.music_remove_favorite_track else R.string.music_add_favorite_track, track.title)
        Box(Modifier.size(actionWidth, 48.dp).focusProperties { canFocus = false }
            .semantics { contentDescription = action; toggleableState = ToggleableState(saved) }
            .tap(enabled = active, role = Role.Checkbox) { onToggle(track.key) }, contentAlignment = Alignment.Center) {
            FavoriteStar(saved, if (saved) accent else colors.onSurfaceVariant, 17.dp)
        }
        val append = stringResource(R.string.music_queue_add, track.title)
        Box(Modifier.size(actionWidth, 48.dp).focusProperties { canFocus = false }.semantics { contentDescription = append }
            .tap(enabled = active, role = Role.Button) { add(track) }, contentAlignment = Alignment.Center) {
            SkyIcon(SkyGlyph.Add, colors.onSurfaceVariant, size = 17.dp)
        }
    }
}
