package eu.emufii.app.library

import androidx.annotation.Keep
import io.airlift.compress.zstd.ZstdDecompressor

internal object ZstdDecoder {
    // ART's sun.misc.Unsafe lacks the array offsets used by the JVM decoder.
    private val android = System.getProperty("java.vm.name") == "Dalvik"
    private val nativeAvailable by lazy {
        try {
            System.loadLibrary("emufii_retro")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    fun decompress(encoded: ByteArray, output: ByteArray): Boolean = try {
        if (android) {
            nativeAvailable && decompressNative(encoded, output)
        } else {
            ZstdDecompressor().decompress(encoded, 0, encoded.size, output, 0, output.size) == output.size
        }
    } catch (_: RuntimeException) {
        false
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    @Keep
    private external fun decompressNative(encoded: ByteArray, output: ByteArray): Boolean
}
