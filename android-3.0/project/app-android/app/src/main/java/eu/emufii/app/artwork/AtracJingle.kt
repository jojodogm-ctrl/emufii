package eu.emufii.app.artwork

import androidx.annotation.Keep
import java.io.OutputStream

internal object AtracJingle {
    private val available by lazy {
        try {
            System.loadLibrary("emufii_atrac")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    fun decode(sound: ByteArray, output: OutputStream): Boolean {
        if (!available) return false
        val wav = decodeWave(sound) ?: return false
        output.write(wav)
        return true
    }

    @Keep
    private external fun decodeWave(sound: ByteArray): ByteArray?
}
