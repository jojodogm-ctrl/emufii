package eu.emufii.app.ui.components

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import eu.emufii.app.library.Console
import eu.emufii.app.ui.Sfx

internal fun insertionBootSound(console: Console): String? = when (console) {
    Console.WII_U -> "boot-wiiu.wav"
    Console.GB -> "boot-gb.wav"
    Console.GBA -> "boot-gba.wav"
    else -> null
}

internal class PhysicalBootSound(private val context: Context, console: Console) {
    private val insertionSound = insertionBootSound(console)
    private val asset = insertionSound ?: when (console) {
        Console.GAMECUBE -> "boot-gamecube.wav"
        Console.WII -> "boot-wii.wav"
        Console.PSP -> "boot-psp.wav"
        Console.SWITCH -> "boot-switch.wav"
        Console.PS1 -> "boot-ps1.wav"
        Console.PS2 -> "boot-ps2.wav"
        Console.DS -> "boot-ds.wav"
        Console.THREE_DS -> "boot-3ds.wav"
        else -> null
    }
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var ready = false
    private var requested = false
    private var released = false
    private val expiry = Runnable { release() }

    fun prepare() {
        if (asset == null || player != null || released) return
        runCatching {
            val media = MediaPlayer()
            player = media
            media.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            context.assets.openFd("physical-media/audio/$asset").use {
                media.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            media.setOnPreparedListener {
                ready = true
                if (requested && !released) start()
            }
            media.setOnCompletionListener { release() }
            media.setOnErrorListener { _, _, _ -> release(); true }
            media.prepareAsync()
        }.onFailure { release() }
    }

    fun cue(name: String) {
        when (name) {
            "lift" -> Sfx.pop()
            "boot" -> if (insertionSound == null) play()
            "card-touch" -> Sfx.cardTouch()
            "card-seat" -> Sfx.cardSeat()
        }
    }

    fun play() {
        if (asset == null || requested || released) return
        prepare()
        if (released) return
        requested = true
        main.postDelayed(expiry, 12_000)
        if (ready) start()
    }

    fun finishAnimation() {
        if (!requested) release()
    }

    private fun start() {
        val enabled = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) != 0
        }.getOrDefault(true)
        if (!enabled || Sfx.muted) { release(); return }
        runCatching { player?.start() }.onFailure { release() }
    }

    fun release() {
        released = true
        main.removeCallbacks(expiry)
        player?.let { runCatching { it.release() } }
        player = null
    }
}
