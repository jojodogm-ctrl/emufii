package eu.emufii.app.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import eu.emufii.app.audio.BedLevel
import eu.emufii.app.audio.BedTrack
import eu.emufii.app.audio.JingleLoudness
import eu.emufii.app.audio.JukeboxController
import eu.emufii.app.audio.JukeboxController.Mode
import eu.emufii.app.audio.JukeboxController.QueueState
import eu.emufii.app.audio.JukeboxController.Reservation
import eu.emufii.app.audio.Mixer
import eu.emufii.app.audio.MixerChannel
import eu.emufii.app.audio.SoundtrackQueue
import eu.emufii.app.audio.TrackFade
import eu.emufii.app.audio.VolumeCurve
import eu.emufii.app.music.JukeboxCatalog
import eu.emufii.app.music.MusicNative
import eu.emufii.app.settings.Atmosphere
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/** The library's music: games' tracks one after another, or an album the player chose, dipping under each jingle. */
internal object Soundtrack {
    enum class Source { Shuffle, Album, Favorites, FavoriteShuffle, Jukebox }
    data class NowPlaying(val track: BedTrack, val positionMs: Long, val lengthMs: Long, val paused: Boolean, val isPlaying: Boolean,
        val source: Source, val seekableSession: Long?, val seekRevision: Long)
    class Seek(val session: Long, val positionMs: Long, val revision: Long)

    private val handler by lazy { Handler(HandlerThread("Soundtrack").apply { start() }.looper) }
    private val dispatcher by lazy { handler.asCoroutineDispatcher("Soundtrack") }
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    private val holds = MutableStateFlow(0)
    private val silent = MutableStateFlow(true)
    private val seeks = Channel<Seek>(Channel.CONFLATED)
    private val ids = AtomicLong()
    private val rejected = mutableSetOf<String>()
    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    @Volatile
    var engaged = false
        private set

    suspend fun <T> yielding(block: suspend () -> T): T {
        holds.update { it + 1 }
        try {
            if (engaged) {
                withTimeoutOrNull(BedLevel.JINGLE_FADE_MS + 400) { silent.first { it } }
                delay(BEFORE_JINGLE_GAP_MS)
            }
            return block()
        } finally {
            holds.update { it - 1 }
        }
    }

    private val jukebox = JukeboxController()
    private val shuffle = SoundtrackQueue()
    private val playback = Mutex()
    private val _queue = MutableStateFlow(jukebox.state())
    val queue: StateFlow<QueueState> = _queue.asStateFlow()
    private var tracks = emptyList<BedTrack>()
    private var favoriteKeys = emptySet<String>()
    private var personalKeys = emptySet<String>()
    private val unavailable = mutableSetOf<String>()
    private var startedTrack: BedTrack? = null
    private var requested = false
    private var previousAmbient = false
    private var paused = false

    private fun publish() {
        _queue.value = jukebox.state()
    }

    private fun refresh() {
        jukebox.update(tracks.filterNot { it.key in unavailable }, favoriteKeys, personalKeys)
        publish()
    }

    fun update(tracks: List<BedTrack>, favorites: Set<String>, personal: Set<String>) {
        handler.post {
            this.tracks = tracks
            favoriteKeys = favorites
            personalKeys = personal
            if (unavailable.isNotEmpty()) unavailable.retainAll(tracks.mapTo(mutableSetOf()) { it.key })
            refresh()
        }
    }

    private fun edit(change: JukeboxController.() -> Unit) {
        handler.post {
            jukebox.change()
            publish()
        }
    }

    private fun requestPlayback() {
        paused = false
        requested = true
    }

    fun add(track: BedTrack) = edit { this.add(track, startedTrack) }

    fun moveUp(id: Long) = edit { move(id, -1) }

    fun moveDown(id: Long) = edit { move(id, 1) }

    fun remove(id: Long) = edit { this.remove(id) }

    fun clear() = edit { this.clear() }

    fun take(id: Long) = edit { if (this.take(id)) requestPlayback() }

    fun jump(track: BedTrack) = edit { if (this.jump(track)) requestPlayback() }

    fun playQueue(tracks: List<BedTrack>, index: Int) = edit {
        if (play(tracks, index)) requestPlayback()
    }

    fun skip(step: Int) = edit {
        previousAmbient = step < 0 && ambient
        if (step >= 0 || previousAmbient || previous(startedTrack)) requestPlayback()
    }

    fun toggle() {
        handler.post { paused = !paused }
    }

    fun seek(session: Long, positionMs: Long): Seek =
        Seek(session, positionMs, ids.incrementAndGet()).also { seeks.trySend(it) }

    fun shuffle(mode: Mode = Mode.All) = edit {
        if (toggleShuffle(mode, startedTrack)) requestPlayback()
    }

    fun playFavorites(start: String? = null) {
        if (start == null) shuffle(Mode.Favorites) else edit { if (playFavorite(start)) requestPlayback() }
    }

    suspend fun play(context: Context, playerOpen: () -> Boolean, pool: suspend () -> List<BedTrack>) {
        val enabled = Atmosphere.get(context).jukebox
        enabled.collectLatest { on ->
            if (on) withContext(dispatcher) {
                playback.withLock { playEnabled(context, playerOpen, pool, enabled) }
            }
        }
    }

    private suspend fun playEnabled(
        context: Context, playerOpen: () -> Boolean, pool: suspend () -> List<BedTrack>, enabled: StateFlow<Boolean>,
    ) {
        if (!enabled.value) return
        val app = context.applicationContext
        val audio = app.getSystemService(AudioManager::class.java) ?: return
        var focusLost = false
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change ->
                // The jingles' transient request arrives as a duckable loss: they already wait for the bed's silence.
                if (change != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) focusLost = change < 0
            }, handler)
            .build()
        if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        val voices = mutableListOf<Voice>()
        try {
            coroutineScope { conduct(app, pool, voices, playerOpen, enabled) { focusLost } }
        } finally {
            engaged = false
            _nowPlaying.value = null
            startedTrack = null
            paused = false
            withContext(NonCancellable) {
                var level = 1f
                while (enabled.value && level > 0f && voices.any { it.playing }) {
                    level = (level - TICK_MS.toFloat() / STOP_FADE_MS).coerceAtLeast(0f)
                    voices.forEach { it.scale(level) }
                    delay(TICK_MS)
                }
                voices.forEach(Voice::release)
                silent.value = true
                runCatching { audio.abandonAudioFocusRequest(request) }
            }
        }
    }

    private suspend fun CoroutineScope.conduct(
        context: Context, pool: suspend () -> List<BedTrack>, voices: MutableList<Voice>,
        playerOpen: () -> Boolean, enabled: StateFlow<Boolean>, focusLost: () -> Boolean,
    ) {
        val mixer = Mixer.get(context)
        val volume = Atmosphere.get(context).musicVolume
        val settings = JukeboxCatalog.get(context).state
        val bed = BedLevel()
        var gapUntil = 0L
        var current: Voice? = null
        var next: Voice? = null
        var inPlayer = playerOpen()
        var retryAt = 0L
        var last = SystemClock.elapsedRealtime()

        suspend fun prepareNext(fadeInMs: Long, replay: BedTrack? = null): Voice? {
            val reservation = jukebox.next()
            val track = reservation?.track ?: replay?.takeIf {
                !settings.value.excludes(it) && (!inPlayer || jukebox.available(it))
            } ?: run {
                val now = SystemClock.elapsedRealtime()
                if (!jukebox.ambient || now < retryAt) return null
                val candidates = if (inPlayer) tracks.filterNot { it.key in unavailable } else {
                    retryAt = now + RETRY_MS
                    pool().filterNot { it.key in rejected }
                }
                if (!jukebox.ambient || requested || inPlayer != playerOpen() || !enabled.value) return null
                shuffle.next(candidates.filterNot(settings.value::excludes)) ?: return null
            }
            val fullLength = reservation != null || inPlayer
            val voice = prepare(context, track, fadeInMs, fullLength)
            if (voice == null) {
                if (fullLength) {
                    unavailable += track.key
                    refresh()
                } else rejected += track.key
                return null
            }
            voice.reservation = reservation
            voice.fromFavorites = jukebox.orderedFavorites && reservation?.entryId == null
            voices.add(voice)
            return voice
        }

        fun discard(voice: Voice) {
            voice.reservation?.let { jukebox.cancel(it) }
            release(voice, voices)
            if (voice === next) next = null
            if (voice === current) {
                current = null
                startedTrack = null
            }
        }

        fun reject(voice: Voice) {
            if (voice.fullLength) {
                unavailable += voice.track.key
                refresh()
            } else {
                rejected += voice.track.key
            }
            discard(voice)
        }

        fun ambientExcluded(voice: Voice) =
            settings.value.excludes(voice.track) || voice.fullLength && !jukebox.available(voice.track)

        fun stale(voice: Voice): Boolean {
            val reservation = voice.reservation ?: return !jukebox.ambient || voice.fullLength != inPlayer || ambientExcluded(voice)
            return !jukebox.valid(reservation)
        }

        while (enabled.value) {
            val open = playerOpen()
            if (inPlayer != open) {
                inPlayer = open
                retryAt = 0L
            }
            next?.let { voice ->
                if (stale(voice)) discard(voice)
                else if (voice.failed) reject(voice)
            }
            current?.let { voice ->
                val excluded = when {
                    jukebox.mode != Mode.Manual || voice.fromFavorites -> !jukebox.accepts(voice.track)
                    voice.reservation != null -> !jukebox.available(voice.track)
                    else -> ambientExcluded(voice)
                }
                when {
                    !voice.confirmed && stale(voice) -> discard(voice)
                    voice.failed || voice.ended && !voice.confirmed && !voice.producing -> reject(voice)
                    requested || excluded -> {
                        if (paused || !voice.confirmed || !voice.playing) discard(voice)
                        else {
                            voice.fade.fadeOut(QUICK_FADE_MS)
                            voice.switching = true
                        }
                    }
                }
            }
            if (requested) {
                requested = false
                val replay = if (previousAmbient && jukebox.ambient) shuffle.previous(current?.track) else null
                previousAmbient = false
                if (replay != null) next?.let(::discard)
                retryAt = 0L
                if (next == null) next = prepareNext(QUICK_FADE_MS, replay)
            }

            seeks.tryReceive().getOrNull()?.let { seek ->
                current?.takeIf { it.seekableSession == seek.session }?.seek(seek)
            }
            val now = SystemClock.elapsedRealtime()
            val elapsed = (now - last).coerceIn(0, MAX_STEP_MS)
            last = now
            bed.hold(paused || focusLost(), now, forJingle = holds.value > 0)
            val level = bed.step(now, elapsed)
            val running = level > 0f

            // Between two tracks the room goes quiet for a moment, on purpose.
            if (current?.fade?.finished == true) {
                current?.let(::discard)
                gapUntil = now + TRACK_GAP_MS
            }
            if (current == null && now >= gapUntil) {
                current = next ?: prepareNext(BED_FADE_IN_MS)
                next = null
            }
            val playing = current
            if (playing == null) {
                silent.value = true
                if (now >= gapUntil) {
                    engaged = false
                    _nowPlaying.value = null
                }
                if (now >= gapUntil && !jukebox.ambient && queue.value.upcoming.isEmpty()) {
                    queue.first { it.upcoming.isNotEmpty() }
                } else delay(TICK_MS)
                continue
            }
            if (playing.ready) engaged = true
            silent.value = !running

            val base = MAX_GAIN * VolumeCurve.gain(volume.value) * mixer.gain(MixerChannel.MUSIC)
            val audible = enabled.value && running && playing.ready
            playing.run(audible)
            if (audible && playing.playing && !playing.failed) {
                if (!playing.confirmed && playing.producing) {
                    val reservation = playing.reservation
                    if (reservation == null) shuffle.heard(playing.track) else {
                        jukebox.heard(reservation)
                        publish()
                    }
                    startedTrack = playing.track
                    playing.confirmed = true
                }
                playing.advance(elapsed)
            }
            playing.setGain(base * level)
            if (audible && playing.confirmed && !playing.seeking && !playing.switching) {
                if (next == null && playing.remaining() <= TRACK_FADE_MS + PREPARE_AHEAD_MS) next = prepareNext(BED_FADE_IN_MS)
                if (playing.remaining() <= TRACK_FADE_MS && !playing.fullLength) playing.fade.fadeOut(TRACK_FADE_MS)
            }
            if (playing.ended && !playing.seeking) playing.fade.fadeOut(1)
            val isPlaying = playing.playing && !paused && !playing.seeking && !playing.ended && !playing.failed && playing.fade.level > 0f
            val source = when {
                jukebox.mode == Mode.Favorites -> Source.FavoriteShuffle
                jukebox.mode != Mode.Manual || playing.reservation?.entryId != null -> Source.Jukebox
                playing.reservation == null && jukebox.ambient -> Source.Shuffle
                playing.fromFavorites && jukebox.orderedFavorites -> Source.Favorites
                else -> Source.Album
            }
            _nowPlaying.value = NowPlaying(playing.track, playing.played, playing.length, paused, isPlaying, source,
                playing.seekableSession, playing.seekRevision)
            delay(TICK_MS)
        }
    }

    private fun release(voice: Voice, voices: MutableList<Voice>) {
        voice.release()
        voices.remove(voice)
    }

    private fun CoroutineScope.prepare(context: Context, track: BedTrack, fadeInMs: Long, fullLength: Boolean): Voice? {
        val fade = TrackFade(fadeInMs)
        val voice = if (track.file != null) NativeVoice.open(context, track, fade, fullLength)
            else MediaVoice.open(context, track, fade, fullLength) ?: return null
        if (track.file == null) voice.loudness = launch {
            voice.correction = try {
                JingleLoudness.gain(context, Uri.parse(track.uri), LOUDNESS_WINDOW_MS)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                1f
            }
        }
        return voice
    }

    private abstract class Voice(val track: BedTrack, val fade: TrackFade) {
        private val session = ids.incrementAndGet()
        var fromFavorites = false
        var reservation: Reservation? = null
        var confirmed = false
        open val producing get() = playing
        open val fullLength = false
        @Volatile var failed = false
        @Volatile var ended = false
        @Volatile var seeking = false
            protected set
        var switching = false
        var seekRevision = 0L
            private set
        var playing = false
            protected set
        var correction = 1f
        var loudness: Job? = null
        var length = 0L
            protected set
        var played = 0L
            private set
        private var gain = 0f
        @Volatile protected var released = false

        abstract val prepared: Boolean
        val ready get() = prepared && !failed && loudness?.isActive != true
        val seekableSession get() = session.takeIf { ready && !switching && length > 0 }

        fun remaining() = length - played

        fun advance(elapsedMs: Long) {
            if (!seeking) played += elapsedMs
            fade.step(elapsedMs)
            if (played >= length + TRACK_FADE_MS) fade.fadeOut(STOP_FADE_MS)
        }

        fun seek(request: Seek) {
            seekRevision = request.revision
            val position = request.positionMs.coerceIn(0, length)
            try {
                ended = false
                reposition(position)
                played = position
                fade.cancelFadeOut()
            } catch (_: IllegalStateException) {
                seeking = false
            }
        }

        fun run(on: Boolean) {
            if (on == playing || released) return
            runCatching { if (on) start() else pause() }.onFailure { failed = true }
            playing = on && !failed
        }

        fun setGain(level: Float) {
            gain = level
            scale(1f)
        }

        fun scale(factor: Float) {
            if (released) return
            runCatching { volume(gain * factor * correction * fade.level) }
        }

        fun release() {
            if (released) return
            released = true
            playing = false
            loudness?.cancel()
            close()
        }

        protected abstract fun start()
        protected abstract fun pause()
        protected abstract fun reposition(positionMs: Long)
        protected abstract fun volume(value: Float)
        protected abstract fun close()
    }

    /** A catalog track or the player's own file, through MediaPlayer. */
    private class MediaVoice(track: BedTrack, fade: TrackFade, private val player: MediaPlayer, override val fullLength: Boolean) : Voice(track, fade) {
        override var prepared = false
        override val producing get() = playing && runCatching { player.isPlaying }.getOrDefault(false)

        fun prepared(duration: Long) {
            if (duration <= 0 || !fullLength && duration < MIN_TRACK_MS) {
                failed = true
                return
            }
            // A short theme loops so that it holds the room as long as a longer one would.
            player.isLooping = !fullLength && duration < MIN_PLAY_MS
            length = when {
                fullLength -> duration
                player.isLooping -> MIN_PLAY_MS
                else -> minOf(duration, MAX_PLAY_MS)
            }
            prepared = true
        }

        override fun start() = player.start()
        override fun pause() = player.pause()
        override fun reposition(positionMs: Long) {
            val duration = player.duration.toLong()
            val at = if (player.isLooping) positionMs % duration else positionMs.coerceAtMost(duration - 1)
            seeking = true
            player.seekTo(at, MediaPlayer.SEEK_CLOSEST)
        }
        private val boost = eu.emufii.app.audio.Boost(player.audioSessionId)

        override fun volume(value: Float) {
            val level = boost.volume(value)
            player.setVolume(level, level)
        }
        override fun close() {
            runCatching { player.release() }
            boost.release()
        }

        companion object {
            fun open(context: Context, track: BedTrack, fade: TrackFade, fullLength: Boolean): Voice? {
                val player = runCatching { MediaPlayer() }.getOrNull() ?: return null
                val voice = MediaVoice(track, fade, player, fullLength)
                return try {
                    player.setAudioAttributes(attributes)
                    player.setOnPreparedListener { voice.prepared(it.duration.toLong()) }
                    player.setOnSeekCompleteListener { voice.seeking = false }
                    player.setOnCompletionListener { voice.ended = true }
                    player.setOnErrorListener { _, _, _ ->
                        voice.failed = true
                        true
                    }
                    player.setDataSource(context, Uri.parse(track.uri))
                    player.prepareAsync()
                    voice
                } catch (_: Exception) {
                    voice.release()
                    null
                }
            }
        }
    }

    /** A track decoded straight out of the game's image, written to an AudioTrack by a thread of its own. */
    private class NativeVoice(track: BedTrack, fade: TrackFade, override val fullLength: Boolean) : Voice(track, fade) {
        @Volatile override var prepared = false
        @Volatile override var producing = false
            private set
        private val lock = Object()
        private var running = false
        private var seekMs = -1L
        private var output: AudioTrack? = null
        private var album = 0L
        private var stream = 0L

        override fun start() {
            synchronized(lock) {
                running = true
                lock.notifyAll()
            }
        }

        override fun pause() {
            synchronized(lock) {
                running = false
                lock.notifyAll()
            }
        }

        override fun reposition(positionMs: Long) {
            synchronized(lock) {
                seekMs = positionMs
                seeking = true
                lock.notifyAll()
            }
        }

        override fun volume(value: Float) {
            output?.setVolume(value.coerceIn(0f, 1f))
        }

        override fun close() {
            synchronized(lock) { lock.notifyAll() }
        }

        private fun pump(sink: AudioTrack) {
            val block = ShortArray(FRAMES * 2)
            val writeWaitMs = (FRAMES * 500L / sink.sampleRate).coerceAtLeast(1)
            var offset = 0
            var count = 0
            var playingOutput = false
            try {
                while (true) {
                    val target = synchronized(lock) {
                        while (!released && seekMs < 0 && (!running || ended)) {
                            if (!running && playingOutput) {
                                sink.pause()
                                playingOutput = false
                            }
                            lock.wait()
                        }
                        if (released) return
                        seekMs.also { seekMs = -1L }
                    }
                    if (target >= 0) {
                        if (playingOutput) sink.pause()
                        playingOutput = false
                        sink.flush()
                        offset = 0
                        count = 0
                        MusicNative.seek(stream, target * sink.sampleRate / 1000)
                        synchronized(lock) {
                            ended = false
                            seeking = seekMs >= 0
                        }
                        continue
                    }
                    if (!playingOutput) {
                        sink.play()
                        playingOutput = true
                    }
                    if (offset == count) {
                        val frames = MusicNative.render(stream, block, FRAMES)
                        if (frames <= 0) {
                            synchronized(lock) { if (seekMs < 0) ended = true }
                            continue
                        }
                        offset = 0
                        count = frames * 2
                        if (track.gain != 1f) {
                            for (i in 0 until count) block[i] = (block[i] * track.gain).toInt().coerceIn(-32768, 32767).toShort()
                        }
                    }
                    val written = sink.write(block, offset, count - offset, AudioTrack.WRITE_NON_BLOCKING)
                    if (written < 0) {
                        failed = true
                        return
                    }
                    if (written > 0 && !producing) producing = true
                    offset += written
                    if (offset < count) synchronized(lock) {
                        if (!released && running && seekMs < 0) lock.wait(writeWaitMs)
                    }
                }
            } catch (_: IllegalStateException) {
                failed = true
            } finally {
                runCatching { sink.release() }
                if (stream != 0L) MusicNative.stop(stream)
                if (album != 0L) MusicNative.close(album)
            }
        }

        companion object {
            private const val FRAMES = 2048

            fun open(context: Context, track: BedTrack, fade: TrackFade, fullLength: Boolean): Voice {
                val voice = NativeVoice(track, fade, fullLength)
                Thread({
                    val rom = eu.emufii.app.music.GameAlbums.open(context, Uri.parse(track.uri))
                    if (rom == null) {
                        voice.failed = true
                        return@Thread
                    }
                    if (voice.released) {
                        MusicNative.close(rom)
                        return@Thread
                    }
                    voice.album = rom
                    voice.stream = MusicNative.play(rom, track.file.orEmpty(), track.subsong, false)
                    val rate = if (voice.stream != 0L) MusicNative.rate(voice.stream) else 0
                    if (rate <= 0 || voice.released) {
                        if (rate <= 0) voice.failed = true
                        if (voice.stream != 0L) MusicNative.stop(voice.stream)
                        MusicNative.close(rom)
                        voice.album = 0L
                        return@Thread
                    }
                    val format = AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                    val minimum = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
                    val sink = AudioTrack.Builder()
                        .setAudioAttributes(attributes)
                        .setAudioFormat(format)
                        .setBufferSizeInBytes(maxOf(minimum, FRAMES * 4 * 2))
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()
                    sink.setVolume(0f)
                    voice.output = sink
                    val duration = (track.seconds * 1000).toLong()
                    voice.length = if (fullLength && duration > 0) duration else duration.coerceIn(MIN_TRACK_MS, MAX_ALBUM_PLAY_MS)
                    voice.prepared = true
                    voice.pump(sink)
                }, "SoundtrackVoice").apply { isDaemon = true }.start()
                return voice
            }
        }
    }

    private const val MAX_GAIN = 1f
    private const val TICK_MS = 30L
    private const val MAX_STEP_MS = 250L
    private const val BED_FADE_IN_MS = 2_000L
    private const val BEFORE_JINGLE_GAP_MS = 250L
    private const val TRACK_FADE_MS = 2_500L
    private const val TRACK_GAP_MS = 700L
    private const val QUICK_FADE_MS = 500L
    private const val PREPARE_AHEAD_MS = 6_000L
    private const val STOP_FADE_MS = 500L
    private const val MIN_TRACK_MS = 20_000L
    private const val MIN_PLAY_MS = 75_000L
    private const val MAX_PLAY_MS = 150_000L
    private const val MAX_ALBUM_PLAY_MS = 600_000L
    private const val LOUDNESS_WINDOW_MS = 60_000L
    private const val RETRY_MS = 5_000L
}
