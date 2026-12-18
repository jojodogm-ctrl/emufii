package eu.emufii.app.party

import android.content.Context
import eu.emufii.app.audio.Mixer
import eu.emufii.app.audio.MixerChannel
import eu.emufii.discord.DiscordSocial
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The party's Discord call in the launcher and over a game. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal object VoiceSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val app = MutableStateFlow<Context?>(null)

    fun attach(context: Context) { app.value = context.applicationContext }

    private val pictures = app.flatMapLatest { context ->
        if (context == null) flowOf(BubblePictures()) else combine(
            eu.emufii.app.profile.ProfileStore(context).profile.map { it.avatarFile },
            eu.emufii.app.profile.AvatarSync.get(context).friendFiles,
            PartyController.state.map { it.party?.code },
            eu.emufii.app.social.DiscordAvatars.get(context).files,
        ) { mine, friends, code, discord -> BubblePictures(mine, tagPictures(code, friends), discord) }
    }

    private val level = app.flatMapLatest { context ->
        if (context == null) flowOf(100) else Mixer.get(context).state.map { it.level(MixerChannel.VOICE).percent }
    }

    private val inputs = combine(DiscordSocial.voice.available, DiscordSocial.voice.talking, DiscordSocial.voice.micMuted,
        DiscordSocial.voice.muted, DiscordSocial.user) { inCall, talking, mic, deaf, user -> Hearing(inCall, talking, mic, deaf, user?.id) }

    val state: StateFlow<VoiceContext?> = combine(PartyController.state, PartyController.voiceMode, inputs, level, pictures) { party, mode, hearing, volume, faces ->
        partyCall(party, hearing.inCall && mode == VoiceMode.EMUFII, hearing.talking, hearing.self, hearing.mic, hearing.deaf, volume, faces)
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private data class Hearing(val inCall: Boolean, val talking: Set<Long>, val mic: Boolean, val deaf: Boolean, val self: Long?)

    fun setMuted(value: Boolean) = DiscordSocial.voice.setMicMuted(value)
    fun setDeafened(value: Boolean) = DiscordSocial.voice.setMuted(value)
    fun stepVolume(steps: Int) { app.value?.let { Mixer.get(it).step(MixerChannel.VOICE, steps) } }
    fun setVolume(percent: Int) {
        val mixer = app.value?.let(Mixer::get) ?: return
        val channel = MixerChannel.VOICE
        val level = mixer.state.value.level(channel)
        mixer.setPercent(channel, percent)
        if (level.muted && percent > level.percent) mixer.setMuted(channel, false)
    }

    /** Out of the call, still in the party and its games. */
    fun leave() { PartyController.setVoice(VoiceMode.NONE) }
}
