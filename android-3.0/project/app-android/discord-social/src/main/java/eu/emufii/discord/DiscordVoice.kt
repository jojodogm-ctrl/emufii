package eu.emufii.discord

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One volume channel, as the launcher's mixer drives it:
 * `Mixer.get(ctx).bind(MixerChannel.VOICE) { DiscordSocial.voice.setVolume(it) }`.
 */
interface VoiceVolumeControl {
    /** Linear gain, 1f = Discord's own level. */
    val volume: StateFlow<Float>
    val muted: StateFlow<Boolean>
    /** True while a voice call is running. */
    val available: StateFlow<Boolean>
    fun setVolume(value: Float)
    fun setMuted(muted: Boolean)
}

/**
 * Room voice chat. The level is deliberately not persisted here: the mixer
 * owns it and binds it on every start, so the two can never disagree.
 */
class DiscordVoice internal constructor(private val backend: () -> DiscordBackend) : VoiceVolumeControl {
    private val _volume = MutableStateFlow(1f)
    private val _muted = MutableStateFlow(false)
    private val _available = MutableStateFlow(false)
    private val _micMuted = MutableStateFlow(false)
    private val _micVolume = MutableStateFlow(1f)
    private val _speakers = MutableStateFlow<Set<Long>>(emptySet())
    private val _talking = MutableStateFlow<Set<Long>>(emptySet())
    private var selfId = 0L

    override val volume: StateFlow<Float> = _volume.asStateFlow()
    override val muted: StateFlow<Boolean> = _muted.asStateFlow()
    override val available: StateFlow<Boolean> = _available.asStateFlow()
    val micMuted: StateFlow<Boolean> = _micMuted.asStateFlow()
    val micVolume: StateFlow<Float> = _micVolume.asStateFlow()

    /**
     * Other participants currently talking. A mixer can duck the music while
     * this is not empty.
     */
    val speakers: StateFlow<Set<Long>> = _speakers.asStateFlow()

    /** Everyone talking, this user included: what the in-game bubbles show. */
    val talking: StateFlow<Set<Long>> = _talking.asStateFlow()

    /** Up to 2f amplifies (Discord allows 200 %). */
    override fun setVolume(value: Float) {
        val gain = if (value.isNaN()) 1f else value.coerceIn(0f, 2f)
        _volume.value = gain
        backend().setOutputVolume(gain * 100f)
    }

    /** Stops hearing the call (Discord "deafen"); the microphone has its own switch. */
    override fun setMuted(muted: Boolean) {
        _muted.value = muted
        backend().setSelfDeaf(muted)
    }

    fun setMicMuted(muted: Boolean) {
        _micMuted.value = muted
        backend().setSelfMute(muted)
    }

    fun setMicVolume(value: Float) {
        val gain = if (value.isNaN()) 1f else value.coerceIn(0f, 1f)
        _micVolume.value = gain
        backend().setInputVolume(gain * 100f)
    }

    /** Linear gain for one participant, 0f..2f. */
    fun setParticipantVolume(userId: Long, value: Float) {
        backend().setParticipantVolume(userId, (if (value.isNaN()) 1f else value.coerceIn(0f, 2f)) * 100f)
    }

    internal fun onSelf(userId: Long) {
        selfId = userId
    }

    /** The SDK keeps its own levels across calls; push ours again whenever one starts. */
    internal fun onCall(active: Boolean) {
        _available.value = active
        if (!active) {
            _speakers.value = emptySet()
            _talking.value = emptySet()
            return
        }
        val b = backend()
        b.setOutputVolume(_volume.value * 100f)
        b.setSelfDeaf(_muted.value)
        b.setInputVolume(_micVolume.value * 100f)
        b.setSelfMute(_micMuted.value)
    }

    internal fun onSpeaking(userId: Long, speaking: Boolean) {
        _talking.value = if (speaking) _talking.value + userId else _talking.value - userId
        if (userId == selfId) return
        _speakers.value = if (speaking) _speakers.value + userId else _speakers.value - userId
    }
}
