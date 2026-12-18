package eu.emufii.app.audio

import kotlin.random.Random

/** A track of the library's music: a file the player picked, or [file] inside the game image at [uri]. */
internal data class BedTrack(
    val game: String,
    val console: String,
    val uri: String,
    val file: String? = null,
    val subsong: Int = 0,
    val title: String = "",
    val gameTitle: String = "",
    val seconds: Double = 0.0,
    val gain: Float = 1f,
) {
    val key: String = trackKey(uri, file, subsong)
}

internal fun trackKey(uri: String, file: String?, subsong: Int): String =
    if (file == null) uri else "$uri#$file#$subsong"

internal class FavoriteTrackQueue(val shuffled: Boolean, private val random: Random = Random.Default) {
    private val played = mutableSetOf<String>()
    private val history = ArrayDeque<String>()

    fun heard(track: BedTrack) {
        played += track.key
        if (history.lastOrNull() == track.key) return
        if (history.size == 64) history.removeFirst()
        history.addLast(track.key)
    }

    fun next(tracks: List<BedTrack>, avoid: String? = null): BedTrack? {
        if (tracks.isEmpty()) return null
        val current = history.lastOrNull()
        if (!shuffled) {
            val index = tracks.indexOfFirst { it.key == current }
            return tracks[(index + 1) % tracks.size]
        }
        val fresh = tracks.filter { it.key !in played }.ifEmpty {
            played.clear()
            tracks
        }
        return fresh.filter { it.key != (avoid ?: current) }.ifEmpty { fresh }.random(random)
    }

    fun previous(tracks: List<BedTrack>): BedTrack? {
        if (history.size > 1) history.removeLast()
        while (history.isNotEmpty()) {
            val key = history.last()
            tracks.firstOrNull { it.key == key }?.let { return it }
            history.removeLast()
        }
        return next(tracks)
    }
}

/** Every game once before any repeats, and never the same console twice in a row while another is left. */
internal class SoundtrackQueue(private val random: Random = Random.Default) {
    private val history = ArrayDeque<BedTrack>()

    fun heard(track: BedTrack) {
        if (history.lastOrNull()?.key == track.key) return
        if (history.size >= 64) history.removeFirst()
        history.addLast(track)
    }

    fun previous(current: BedTrack?): BedTrack? {
        if (history.size > 1 && history.last().key == current?.key) history.removeLast()
        return history.lastOrNull() ?: current
    }

    private val played = mutableSetOf<String>()

    fun next(pool: List<BedTrack>, previous: BedTrack?): BedTrack? {
        val tracks = pool.distinctBy { it.game }
        if (tracks.isEmpty()) return null
        var fresh = tracks.filter { it.game !in played }
        if (fresh.isEmpty()) {
            played.clear()
            fresh = tracks.filter { it.game != previous?.game }.ifEmpty { tracks }
        }
        val candidates = fresh.filter { it.console != previous?.console }.ifEmpty { fresh }
        return candidates[random.nextInt(candidates.size)].also { played += it.game }
    }

    fun forget(game: String) {
        played -= game
    }
}

internal class BedLevel(
    private val fadeOutMs: Long = 700,
    private val resumeGapMs: Long = 700,
    private val fadeInMs: Long = 1_200,
) {
    var level = 1f
        private set
    private var holdFadeMs: Long? = null
    private var currentResumeGapMs = resumeGapMs
    private var releasedAt = Long.MIN_VALUE / 2

    val silent get() = level == 0f

    fun hold(paused: Boolean, now: Long, forJingle: Boolean = false) {
        val duration = when {
            forJingle -> JINGLE_FADE_MS
            paused -> fadeOutMs
            else -> null
        }
        if (duration != null) {
            currentResumeGapMs = if (paused) resumeGapMs else AFTER_JINGLE_GAP_MS
        } else if (holdFadeMs != null) {
            releasedAt = now
        }
        holdFadeMs = duration
    }

    fun step(now: Long, elapsedMs: Long): Float {
        val fadeMs = holdFadeMs
        level = when {
            fadeMs != null -> (level - elapsedMs.toFloat() / fadeMs).coerceAtLeast(0f)
            now - releasedAt >= currentResumeGapMs -> (level + elapsedMs.toFloat() / fadeInMs).coerceAtMost(1f)
            else -> level
        }.snapped()
        return level
    }

    companion object {
        const val JINGLE_FADE_MS = 250L
        private const val AFTER_JINGLE_GAP_MS = 350L
    }
}

/** One track's own envelope: a fade in when it starts, a fade out when the next one takes over. */
internal class TrackFade(private val inMs: Long) {
    var level = 0f
        private set
    private var outMs = 0L

    val finished get() = outMs > 0 && level == 0f

    fun fadeOut(durationMs: Long) {
        if (outMs == 0L) outMs = durationMs.coerceAtLeast(1)
    }

    fun cancelFadeOut() {
        outMs = 0L
    }

    fun step(elapsedMs: Long): Float {
        level = (if (outMs > 0) (level - elapsedMs.toFloat() / outMs).coerceAtLeast(0f)
        else (level + elapsedMs.toFloat() / inMs.coerceAtLeast(1)).coerceAtMost(1f)).snapped()
        return level
    }
}

// Steps of a few milliseconds leave float residue that would keep a finished fade from reading as silent.
private fun Float.snapped() = when {
    this < 1e-4f -> 0f
    this > 1f - 1e-4f -> 1f
    else -> this
}
