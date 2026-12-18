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
import eu.emufii.app.audio.FavoriteTrackQueue
import eu.emufii.app.audio.JingleLoudness
import eu.emufii.app.audio.Mixer
import eu.emufii.app.audio.MixerChannel
import eu.emufii.app.audio.SoundtrackQueue
import eu.emufii.app.audio.TrackFade
import eu.emufii.app.audio.VolumeCurve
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/** The library's music: games' tracks one after another, or an album the player chose, dipping under each jingle. */
internal object Soundtrack {
    enum class Source { Shuffle, Album, Favorites, FavoriteShuffle }
    data class NowPlaying(val track: BedTrack, val positionMs: Long, val lengthMs: Long, val paused: Boolean, val isPlaying: Boolean,
        val source: Source, val seekableSession: Long?, val seekRevision: Long)
    class Seek(val session: Long, val positionMs: Long, val revision: Long)

    private sealed interface Command {
        data class Queue(val tracks: List<BedTrack>, val index: Int) : Command
        data class Favorites(val start: String?) : Command
        data class Skip(val step: Int) : Command
        data object Toggle : Command
        data object Shuffle : Command
    }

    private val handler by lazy { Handler(HandlerThread("Soundtrack").apply { start() }.looper) }
    private val dispatcher by lazy { handler.asCoroutineDispatcher("Soundtrack") }
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    private val holds = MutableStateFlow(0)
    private val silent = MutableStateFlow(true)
    private val commands = Channel<Command>(Channel.CONFLATED)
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

    fun playQueue(tracks: List<BedTrack>, index: Int) {
        if (tracks.isNotEmpty()) commands.trySend(Command.Queue(tracks, index.coerceIn(tracks.indices)))
    }

    fun skip(step: Int) {
        commands.trySend(Command.Skip(step))
    }

    fun toggle() {
        commands.trySend(Command.Toggle)
    }

    fun seek(session: Long, positionMs: Long): Seek =
        Seek(session, positionMs, ids.incrementAndGet()).also { seeks.trySend(it) }

    fun shuffle() {
        commands.trySend(Command.Shuffle)
    }

    fun playFavorites(start: String? = null) {
        commands.trySend(Command.Favorites(start))
    }

    suspend fun play(context: Context, favorites: () -> List<BedTrack>, pool: suspend () -> List<BedTrack>) = withContext(dispatcher) {
        val app = context.applicationContext
        val audio = app.getSystemService(AudioManager::class.java) ?: return@withContext
        var focusLost = false
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change ->
                // The jingles' transient request arrives as a duckable loss: they already wait for the bed's silence.
                if (change != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) focusLost = change < 0
            }, handler)
            .build()
        if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return@withContext
        val voices = mutableListOf<Voice>()
        try {
            coroutineScope { conduct(app, pool, favorites, voices) { focusLost } }
        } finally {
            engaged = false
            _nowPlaying.value = null
            withContext(NonCancellable) {
                var level = 1f
                while (level > 0f && voices.any { it.playing }) {
                    level = (level - TICK_MS.toFloat() / STOP_FADE_MS).coerceAtLeast(0f)
                    voices.forEach { it.scale(level) }
                    delay(TICK_MS)
                }
                voices.forEach(Voice::release)
                runCatching { audio.abandonAudioFocusRequest(request) }
            }
        }
    }

    private suspend fun CoroutineScope.conduct(
        context: Context, pool: suspend () -> List<BedTrack>, favorites: () -> List<BedTrack>, voices: MutableList<Voice>, focusLost: () -> Boolean,
    ) {
        val mixer = Mixer.get(context)
        val volume = Atmosphere.get(context).musicVolume
        val shuffle = SoundtrackQueue()
        val bed = BedLevel()
        var gapUntil = 0L
        var current: Voice? = null
        var next: Voice? = null
        var previous: BedTrack? = null
        var retryAt = 0L
        var queue: List<BedTrack>? = null
        var queueIndex = 0
        var favoriteQueue: FavoriteTrackQueue? = null
        var favoritePool: List<BedTrack> = emptyList()
        var paused = false

        suspend fun prepareNext(fadeInMs: Long, replay: BedTrack? = null): Voice? {
            val chosen = queue
            val saved = favoriteQueue
            val track = replay ?: when {
                saved != null -> saved.next(favoritePool.filterNot { it.key in rejected }, current?.track?.key) ?: return null
                chosen != null -> {
                    if (queueIndex + 1 >= chosen.size) return null
                    chosen[++queueIndex]
                }
                else -> {
                    if (SystemClock.elapsedRealtime() < retryAt) return null
                    retryAt = SystemClock.elapsedRealtime() + RETRY_MS
                    shuffle.next(pool().filter { it.key !in rejected }, previous) ?: return null
                }
            }
            previous = track
            return prepare(context, track, fadeInMs)?.also { voice ->
                voice.source = when {
                    saved?.shuffled == true -> Source.FavoriteShuffle
                    saved != null -> Source.Favorites
                    chosen != null -> Source.Album
                    else -> Source.Shuffle
                }
                voices.add(voice)
            }
        }

        fun cut(voice: Voice?, fadeMs: Long) {
            voice?.fade?.fadeOut(fadeMs)
            voice?.switching = true
        }

        fun dropNext() {
            next?.let {
                release(it, voices)
                if (queue != null) queueIndex--
            }
            next = null
        }

        var last = SystemClock.elapsedRealtime()
        while (true) {
            if (favoriteQueue != null) {
                val latest = favorites()
                if (latest !== favoritePool) {
                    favoritePool = latest
                    if (next != null && latest.none { it.key == next?.track?.key }) dropNext()
                    val voice = current
                    if (voice != null && latest.none { it.key == voice.track.key }) {
                        if (paused) {
                            release(voice, voices)
                            current = null
                        } else cut(voice, QUICK_FADE_MS)
                    }
                }
            }
            commands.tryReceive().getOrNull()?.let { command ->
                when (command) {
                    is Command.Queue -> {
                        dropNext()
                        favoriteQueue = null
                        queue = command.tracks
                        queueIndex = command.index - 1
                        paused = false
                        cut(current, QUICK_FADE_MS)
                        next = prepareNext(QUICK_FADE_MS)
                    }
                    is Command.Favorites -> {
                        favoritePool = favorites()
                        if (favoritePool.isEmpty()) return@let
                        val start = favoritePool.firstOrNull { it.key == command.start }
                        if (command.start != null && start == null) return@let
                        dropNext()
                        queue = null
                        favoriteQueue = FavoriteTrackQueue(shuffled = start == null)
                        paused = false
                        cut(current, QUICK_FADE_MS)
                        next = prepareNext(QUICK_FADE_MS, start)
                    }
                    is Command.Skip -> {
                        dropNext()
                        val chosen = queue
                        val saved = favoriteQueue
                        val replay = when {
                            command.step >= 0 || chosen != null -> null
                            saved != null -> saved.previous(favoritePool.filterNot { it.key in rejected }) ?: return@let
                            else -> shuffle.previous(current?.track) ?: return@let
                        }
                        if (chosen != null && command.step < 0) queueIndex = (queueIndex - 2).coerceAtLeast(-1)
                        if (chosen == null || queueIndex + 1 < chosen.size) {
                            paused = false
                            cut(current, QUICK_FADE_MS)
                            retryAt = 0L
                            next = prepareNext(QUICK_FADE_MS, replay)
                        }
                    }
                    Command.Toggle -> paused = !paused
                    Command.Shuffle -> {
                        dropNext()
                        queue = null
                        favoriteQueue = null
                        paused = false
                        cut(current, QUICK_FADE_MS)
                        retryAt = 0L
                        next = prepareNext(QUICK_FADE_MS)
                    }
                }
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
            if (current != null && current.fade.finished) {
                release(current, voices)
                current = null
                gapUntil = now + TRACK_GAP_MS
            }
            if (current == null && now >= gapUntil) {
                // Resume shuffle without publishing an idle player for one tick between queues.
                if (next == null && queue?.lastIndex == queueIndex) queue = null
                current = next ?: prepareNext(BED_FADE_IN_MS)
                next = null
                current?.track?.let { favoriteQueue?.heard(it) }
            }
            val playing = current
            if (playing == null) {
                silent.value = true
                if (now >= gapUntil) {
                    engaged = false
                    if (queue != null && next == null) queue = null
                    _nowPlaying.value = null
                }
                for (voice in voices.toList()) if (voice !== next) release(voice, voices)
                delay(TICK_MS)
                continue
            }
            if (playing.failed) {
                rejected += playing.track.key
                shuffle.forget(playing.track.game)
                release(playing, voices)
                current = null
                continue
            }
            if (playing.ready) engaged = true

            if (running && playing.ready && !playing.seeking) {
                if (next == null && playing.remaining() <= TRACK_FADE_MS + PREPARE_AHEAD_MS) next = prepareNext(BED_FADE_IN_MS)
                next?.takeIf { it.failed }?.let {
                    rejected += it.track.key
                    release(it, voices)
                    next = null
                }
                if (playing.remaining() <= TRACK_FADE_MS) playing.fade.fadeOut(TRACK_FADE_MS)
            }
            silent.value = !running

            val base = MAX_GAIN * VolumeCurve.gain(volume.value) * mixer.gain(MixerChannel.MUSIC)
            for (voice in voices.toList()) {
                val audible = running && voice.ready && voice === current
                voice.run(audible)
                if (audible) {
                    if (voice.played == 0L) shuffle.heard(voice.track)
                    voice.advance(elapsed)
                }
                voice.setGain(base * level)
                if (voice !== current && voice !== next) release(voice, voices)
            }
            current?.let { shown ->
                if (shown.ended && !shown.seeking) shown.fade.fadeOut(1)
                val isPlaying = shown.playing && !paused && !shown.seeking && !shown.ended && !shown.failed && shown.fade.level > 0f
                _nowPlaying.value = NowPlaying(shown.track, shown.played, shown.length, paused, isPlaying, shown.source,
                    shown.seekableSession, shown.seekRevision)
            }
            delay(TICK_MS)
        }
    }

    private fun release(voice: Voice, voices: MutableList<Voice>) {
        voice.release()
        voices.remove(voice)
    }

    private suspend fun CoroutineScope.prepare(context: Context, track: BedTrack, fadeInMs: Long): Voice? {
        val voice = if (track.file != null) NativeVoice.open(context, track, TrackFade(fadeInMs)) else MediaVoice.open(context, track, TrackFade(fadeInMs))
        if (voice == null) {
            rejected += track.key
            return null
        }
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
        var source = Source.Shuffle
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
            playing = on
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
    private class MediaVoice(track: BedTrack, fade: TrackFade, private val player: MediaPlayer) : Voice(track, fade) {
        override var prepared = false

        fun prepared(duration: Long) {
            if (duration < MIN_TRACK_MS) {
                failed = true
                return
            }
            // A short theme loops so that it holds the room as long as a longer one would.
            player.isLooping = duration < MIN_PLAY_MS
            length = if (player.isLooping) MIN_PLAY_MS else minOf(duration, MAX_PLAY_MS)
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
            fun open(context: Context, track: BedTrack, fade: TrackFade): Voice? {
                val player = runCatching { MediaPlayer() }.getOrNull() ?: return null
                val voice = MediaVoice(track, fade, player)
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
    private class NativeVoice(track: BedTrack, fade: TrackFade) : Voice(track, fade) {
        @Volatile override var prepared = false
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

            fun open(context: Context, track: BedTrack, fade: TrackFade): Voice {
                val voice = NativeVoice(track, fade)
                Thread({
                    val rom = eu.emufii.app.music.GameAlbums.open(context, Uri.parse(track.uri))
                    if (rom == null) {
                        voice.failed = true
                        return@Thread
                    }
                    voice.album = rom
                    voice.stream = MusicNative.play(rom, track.file.orEmpty(), track.subsong, false)
                    val rate = if (voice.stream != 0L) MusicNative.rate(voice.stream) else 0
                    if (rate <= 0) {
                        voice.failed = true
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
                    voice.length = (track.seconds * 1000).toLong().coerceIn(MIN_TRACK_MS, MAX_ALBUM_PLAY_MS)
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
