package eu.emufii.app.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.VolumeShaper
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import eu.emufii.app.artwork.GameJingles
import eu.emufii.app.audio.JingleLoudness
import eu.emufii.app.audio.Mixer
import eu.emufii.app.audio.MixerChannel
import eu.emufii.app.audio.VolumeCurve
import eu.emufii.app.settings.Atmosphere
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal object GameMusic {
    private val playerLock = Mutex()
    // MediaPlayer and its callbacks stay on the same looper, including when a new selection cancels playback.
    private val handler by lazy { Handler(HandlerThread("GameMusic").apply { start() }.looper) }
    private val dispatcher by lazy { handler.asCoroutineDispatcher("GameMusic") }
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    suspend fun play(context: Context, uri: Uri, loop: Boolean = false) = playTracks(context, uri, loop = loop)

    suspend fun play(context: Context, tracks: GameJingles.Tracks, overSoundtrack: Boolean = false) {
        val first = tracks.native ?: tracks.community ?: return
        // Over the library's soundtrack a game only gets its jingle, then hands the room back.
        val bed = overSoundtrack && Soundtrack.engaged
        playTracks(
            context,
            first,
            tracks.community?.takeIf { it != first && !bed },
            firstDurationLimit = if (tracks.native == null || bed) MAX_EXCERPT_MS else Long.MAX_VALUE,
            normalize = true,
        )
    }

    private suspend fun playTracks(
        context: Context,
        first: Uri,
        second: Uri? = null,
        loop: Boolean = false,
        firstDurationLimit: Long = MAX_EXCERPT_MS,
        normalize: Boolean = false,
    ) = withContext(dispatcher) {
        playerLock.withLock { playClips(context.applicationContext, first, second, loop, firstDurationLimit, normalize) }
    }

    private suspend fun CoroutineScope.playClips(
        context: Context, first: Uri, second: Uri?, loop: Boolean, firstDurationLimit: Long, normalize: Boolean,
    ) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val mixer = Mixer.get(context)
        val volume = Atmosphere.get(context).musicVolume
        fun gain(percent: Int, mix: Float) = MAX_GAIN * VolumeCurve.gain(percent) * mix
        fun currentGain() = gain(volume.value, mixer.gain(MixerChannel.MUSIC))
        if (currentGain() <= 0f) return

        val initialClip = prepare(context, first, firstDurationLimit)
        val nextClip = second?.let { prepare(context, it) }
        val clips = listOfNotNull(initialClip, nextClip)
        val measurements = if (normalize) clips.associateWith { clip ->
            launch {
                val correction = try {
                    JingleLoudness.gain(context, clip.uri, clip.durationLimit)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    1f
                }
                clip.matchLevel(correction, ::currentGain)
            }
        } else emptyMap()
        var focus: AudioFocusRequest? = null
        try {
            withTimeoutOrNull(PREPARE_TIMEOUT) { clips.forEach { it.ready.await() } }
            val primary = initialClip?.takeIf(Clip::available)
            val following = nextClip?.takeIf(Clip::available)
            if (primary == null && following == null) return
            // A cold decode may outlast preparation. Start promptly and ease in the correction if it arrives later.
            measurements[primary ?: following]?.let { withTimeoutOrNull(LEVEL_START_GRACE) { it.join() } }

            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener({ change ->
                    if (change < 0) clips.forEach { it.done.complete(Unit) }
                }, handler)
                .build()
            if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
            focus = request

            coroutineScope {
                val binding = launch {
                    combine(volume, mixer.state) { percent, state -> gain(percent, state.gain(MixerChannel.MUSIC)) }
                        .collect { level -> clips.forEach { it.updateGain(level) } }
                }
                try {
                    Soundtrack.yielding {
                        currentCoroutineContext().ensureActive()
                        primary?.start(currentGain(), loop)
                        val finished = primary?.awaitEnd(loop) == true
                        primary?.close()
                        if (finished && following != null) {
                            withTimeoutOrNull(JINGLE_PAUSE) { following.done.await() }
                        }
                        currentCoroutineContext().ensureActive()
                        following?.start(currentGain(), fadeIn = if (finished) COMMUNITY_FADE_IN else FADE_IN)
                        following?.awaitEnd()
                    }
                } finally {
                    binding.cancel()
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
        } finally {
            measurements.values.forEach { it.cancel() }
            clips.forEach(Clip::close)
            focus?.let { runCatching { audio.abandonAudioFocusRequest(it) } }
        }
    }

    private fun prepare(context: Context, uri: Uri, durationLimit: Long = MAX_EXCERPT_MS): Clip? {
        val player = runCatching { MediaPlayer() }.getOrNull() ?: return null
        val clip = Clip(player, uri, durationLimit)
        return try {
            player.setAudioAttributes(attributes)
            player.setOnPreparedListener {
                clip.prepared = true
                clip.ready.complete(Unit)
            }
            player.setOnCompletionListener { clip.complete() }
            player.setOnErrorListener { _, _, _ ->
                clip.done.complete(Unit)
                clip.ready.complete(Unit)
                true
            }
            player.setDataSource(context, uri)
            player.prepareAsync()
            clip
        } catch (_: Exception) {
            clip.close()
            null
        }
    }

    private class Clip(private val player: MediaPlayer, val uri: Uri, val durationLimit: Long) {
        val ready = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Unit>()
        var prepared = false
        val available get() = prepared && !done.isCompleted
        private val mediaDuration by lazy(LazyThreadSafetyMode.NONE) { player.duration.toLong() }
        private val duration get() = mediaDuration.coerceIn(1, durationLimit)
        private var fade: VolumeShaper? = null
        private var startedAt: Long? = null
        private var released = false
        private var completed = false
        private var correction = 1f

        suspend fun matchLevel(target: Float, currentGain: () -> Float) {
            if (startedAt == null || target == 1f) {
                correction = target
                return
            }
            for (step in 1..8) {
                if (!available) return
                correction = 1f + (target - 1f) * step / 8f
                updateGain(currentGain())
                if (step < 8) delay(20)
            }
        }

        // Made on the first level, while the player is alive: its session is gone once released.
        private var boost: eu.emufii.app.audio.Boost? = null

        private fun setGain(gain: Float) {
            val raise = boost ?: eu.emufii.app.audio.Boost(player.audioSessionId).also { boost = it }
            val level = raise.volume(gain * correction)
            player.setVolume(level, level)
        }

        fun start(gain: Float, loop: Boolean = false, fadeIn: Long = FADE_IN) {
            if (!available) return
            try {
                val length = if (loop) FADE_IN else duration
                val config = VolumeShaper.Configuration.Builder().setDuration(length)
                    .setInterpolatorType(VolumeShaper.Configuration.INTERPOLATOR_TYPE_LINEAR)
                    .setCurve(
                        if (loop) floatArrayOf(0f, 1f) else floatArrayOf(
                            0f, (fadeIn.toFloat() / length).coerceAtMost(0.25f),
                            (1f - FADE_OUT.toFloat() / length).coerceAtLeast(0.55f), 1f,
                        ),
                        if (loop) floatArrayOf(0f, 1f) else floatArrayOf(0f, 1f, 1f, 0f),
                    )
                    .build()
                fade = player.createVolumeShaper(config).apply { apply(VolumeShaper.Operation.PLAY) }
                player.isLooping = loop
                setGain(gain)
                player.start()
                startedAt = SystemClock.elapsedRealtime()
            } catch (_: Exception) {
                close()
            }
        }

        fun updateGain(gain: Float) {
            if (startedAt != null && available) runCatching { setGain(gain) }.onFailure { close() }
        }

        fun complete() {
            completed = true
            done.complete(Unit)
        }

        private suspend fun awaitExcerptEnd(): Boolean = withTimeoutOrNull(watchdogLeft()) {
            while (!done.isCompleted) {
                val position = runCatching { player.currentPosition }.getOrNull()
                if (position == null) {
                    done.await()
                    break
                }
                val remaining = duration - position
                if (remaining <= 0L) return@withTimeoutOrNull true
                if (withTimeoutOrNull(remaining.coerceAtLeast(MIN_POSITION_WAIT)) { done.await() } != null) break
            }
            false
        } == true

        suspend fun awaitEnd(loop: Boolean = false): Boolean {
            if (startedAt == null) return false
            when {
                loop -> done.await()
                mediaDuration > duration -> if (awaitExcerptEnd()) return true
                else -> withTimeoutOrNull(watchdogLeft()) { done.await() }
            }
            return completed
        }

        private fun watchdogLeft(): Long = startedAt?.let {
            duration + COMPLETION_GRACE - (SystemClock.elapsedRealtime() - it)
        } ?: 0L

        fun close() {
            if (released) return
            released = true
            done.complete(Unit)
            runCatching { player.release() }
            boost?.release()
            runCatching { fade?.close() }
        }
    }

    private const val MAX_GAIN = 1f
    private const val LEVEL_START_GRACE = 120L
    private const val PREPARE_TIMEOUT = 3000L
    private const val FADE_IN = 180L
    private const val FADE_OUT = 650L
    private const val JINGLE_PAUSE = 500L
    private const val COMMUNITY_FADE_IN = 650L
    private const val MAX_EXCERPT_MS = 10_000L
    private const val COMPLETION_GRACE = 350L
    private const val MIN_POSITION_WAIT = 12L
}
