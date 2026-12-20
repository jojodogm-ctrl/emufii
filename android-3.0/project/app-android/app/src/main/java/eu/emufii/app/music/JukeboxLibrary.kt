package eu.emufii.app.music

import android.content.Context
import eu.emufii.app.audio.BedTrack
import eu.emufii.app.audio.trackKey
import eu.emufii.app.library.Rom

internal fun albumTrack(rom: Rom, track: MusicTrack, title: String = track.title) = BedTrack(
    game = rom.libraryKey,
    console = rom.console.name,
    uri = rom.uri.toString(),
    file = track.file,
    subsong = track.subsong,
    title = title,
    gameTitle = rom.displayName,
    seconds = track.seconds,
    gain = track.gain,
)

internal fun GameAlbum.queue(context: Context) = tracks.map { albumTrack(rom, it, TrackTitles.title(rom, it, context)) }

internal class JukeboxLibrary(
    index: AlbumIndex = AlbumIndex(),
    queues: Map<String, List<BedTrack>> = emptyMap(),
    settings: JukeboxSettings = JukeboxSettings(),
) {
    val pending = index.pending
    val hiddenAlbums = index.albums.filter { it.rom.libraryKey in settings.hiddenAlbums }
    val hiddenTracks: List<BedTrack>
    val tracksByAlbum: Map<String, List<BedTrack>>
    val albums: List<GameAlbum>
    val personal = settings.personal - settings.unavailable.toSet()
    val all: List<BedTrack>

    init {
        val hidden = mutableListOf<BedTrack>()
        val visible = mutableMapOf<String, List<BedTrack>>()
        for ((key, tracks) in queues) {
            if (key in settings.hiddenAlbums) continue
            val list = if (settings.hiddenTracks.isEmpty()) tracks else tracks.filterNot { it.key in settings.hiddenTracks }
            if (list.size != tracks.size) tracks.filterTo(hidden) { it.key in settings.hiddenTracks }
            if (list.isNotEmpty()) visible[key] = list
        }
        hiddenTracks = hidden.distinctBy { it.key }
        tracksByAlbum = visible
        albums = index.albums.mapNotNull { album ->
            val list = visible[album.rom.libraryKey] ?: return@mapNotNull null
            if (list.size == album.tracks.size) album else {
                val uri = album.rom.uri.toString()
                album.copy(tracks = album.tracks.filterNot { trackKey(uri, it.file, it.subsong) in settings.hiddenTracks })
            }
        }
        all = (visible.values.flatten() + personal).distinctBy { it.key }
    }

    fun favorites(keys: Set<String>): List<BedTrack> = if (keys.isEmpty()) emptyList() else all.filter { it.key in keys }
}
