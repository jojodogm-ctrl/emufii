package eu.emufii.app.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The three sources the player balances against each other. The system volume
 * rocker stays the master: the mixer only scales what Emufii itself plays.
 */
enum class MixerChannel { GAME, VOICE, MUSIC }

data class ChannelLevel(val percent: Int = DEFAULT_PERCENT, val muted: Boolean = false) {
    init {
        require(percent in 0..100) { "percent out of range: $percent" }
    }

    companion object {
        const val DEFAULT_PERCENT = 100
    }
}

data class MixerState(
    val levels: Map<MixerChannel, ChannelLevel> = MixerChannel.entries.associateWith { ChannelLevel() },
    /** Temporary cuts, e.g. music lowered while a friend speaks. Not persisted. */
    val ducks: Map<MixerChannel, Map<String, Float>> = emptyMap(),
) {
    fun level(channel: MixerChannel): ChannelLevel = levels[channel] ?: ChannelLevel()

    /** Linear amplitude for AudioTrack/MediaPlayer `setVolume`, 0..1. */
    fun gain(channel: MixerChannel): Float {
        val level = level(channel)
        if (level.muted) return 0f
        val duck = ducks[channel]?.values?.minOrNull() ?: 1f
        return VolumeCurve.gain(level.percent) * duck
    }
}

/** Sliders read in perceived loudness; a square law keeps 50 % at about -12 dB, not -6 dB. */
object VolumeCurve {
    fun gain(percent: Int): Float {
        val x = percent.coerceIn(0, 100) / 100f
        return x * x
    }
}

interface MixerStore {
    fun load(): Map<MixerChannel, ChannelLevel>
    fun save(levels: Map<MixerChannel, ChannelLevel>)
}

/**
 * One mixer per process. Whoever plays audio binds its channel once and gets the
 * gain now and on every change, on the thread that made the change:
 *
 * ```
 * val binding = mixer.bind(MixerChannel.MUSIC) { gain -> player.setVolume(gain) }
 * // ... binding.close() when the player is released
 * ```
 */
class VolumeMixer(private val store: MixerStore) {

    private val lock = Any()
    private val sinks = MixerChannel.entries.associateWith { mutableListOf<(Float) -> Unit>() }

    private val _state = MutableStateFlow(MixerState(levels = complete(store.load())))
    val state: StateFlow<MixerState> = _state.asStateFlow()

    fun gain(channel: MixerChannel): Float = _state.value.gain(channel)

    fun setPercent(channel: MixerChannel, percent: Int) =
        updateLevel(channel) { it.copy(percent = percent.coerceIn(0, 100)) }

    /** D-pad and shoulder buttons move a slider by [STEP]. Raising a muted channel unmutes it. */
    fun step(channel: MixerChannel, steps: Int) = updateLevel(channel) {
        val next = (it.percent + steps * STEP).coerceIn(0, 100)
        it.copy(percent = next, muted = it.muted && steps <= 0)
    }

    fun setMuted(channel: MixerChannel, muted: Boolean) = updateLevel(channel) { it.copy(muted = muted) }

    fun reset() = update(persist = true) { it.copy(levels = complete(emptyMap())) }

    /**
     * Lowers [channel] to [factor] until the returned handle is closed. Several
     * owners may duck the same channel; the deepest cut wins.
     */
    fun duck(channel: MixerChannel, owner: String, factor: Float): AutoCloseable {
        val clamped = factor.coerceIn(0f, 1f)
        update(persist = false) { state ->
            val owners = state.ducks[channel].orEmpty() + (owner to clamped)
            state.copy(ducks = state.ducks + (channel to owners))
        }
        return AutoCloseable {
            update(persist = false) { state ->
                val owners = state.ducks[channel].orEmpty() - owner
                state.copy(ducks = if (owners.isEmpty()) state.ducks - channel else state.ducks + (channel to owners))
            }
        }
    }

    fun bind(channel: MixerChannel, sink: (Float) -> Unit): AutoCloseable {
        synchronized(lock) { sinks.getValue(channel) += sink }
        sink(gain(channel))
        return AutoCloseable { synchronized(lock) { sinks.getValue(channel) -= sink } }
    }

    private fun updateLevel(channel: MixerChannel, change: (ChannelLevel) -> ChannelLevel) =
        update(persist = true) { state ->
            state.copy(levels = state.levels + (channel to change(state.level(channel))))
        }

    private fun update(persist: Boolean, change: (MixerState) -> MixerState) {
        val before: MixerState
        val after: MixerState
        val notify: List<Pair<(Float) -> Unit, Float>>
        synchronized(lock) {
            before = _state.value
            after = change(before)
            if (after == before) return
            _state.value = after
            notify = MixerChannel.entries
                .filter { before.gain(it) != after.gain(it) }
                .flatMap { channel -> sinks.getValue(channel).map { it to after.gain(channel) } }
        }
        if (persist && before.levels != after.levels) store.save(after.levels)
        notify.forEach { (sink, gain) -> sink(gain) }
    }

    companion object {
        const val STEP = 5

        private fun complete(saved: Map<MixerChannel, ChannelLevel>) =
            MixerChannel.entries.associateWith { saved[it] ?: ChannelLevel() }
    }
}
