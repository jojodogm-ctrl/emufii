package eu.emufii.app.nativeds.edition

import org.json.JSONObject

/**
 * Native runner for the Kart edition: melonDS in DSi mode, the emulated Atheros Wi-Fi behind a
 * private WPA2 access point, slirp NAT allowed to reach only the admitted lobby, and the Kart
 * profile (descriptor + trust) handed to the game as the DSi launcher writes it.
 * Contract in docs/KART_EDITION_ANDROID.md, sources in native/kart-runner.
 */
internal class KartEditionRunner private constructor(private var handle: Long) : AutoCloseable {
    val screens = IntArray(256 * 384)

    fun frame(keys: Int, touch: Boolean, x: Int, y: Int) {
        check(handle != 0L)
        nativeFrame(handle, keys, touch, x, y)
        nativeScreens(handle, screens)
    }

    fun audio(out: ShortArray): Int = if (handle != 0L) nativeAudio(handle, out) else 0
    fun error(): String = if (handle != 0L) nativeError(handle) else ""

    override fun close() {
        val h = handle
        handle = 0L
        if (h != 0L) nativeClose(h)
    }

    companion object {
        const val KEY_A = 1 shl 0; const val KEY_B = 1 shl 1; const val KEY_SELECT = 1 shl 2; const val KEY_START = 1 shl 3
        const val KEY_RIGHT = 1 shl 4; const val KEY_LEFT = 1 shl 5; const val KEY_UP = 1 shl 6; const val KEY_DOWN = 1 shl 7
        const val KEY_R = 1 shl 8; const val KEY_L = 1 shl 9; const val KEY_X = 1 shl 10; const val KEY_Y = 1 shl 11

        val available: Boolean by lazy { runCatching { System.loadLibrary("emufii_kart_runner") }.isSuccess }

        /** The profile as the runner reads it: protocol, descriptor and trust only, written without escapes
         *  (Android's JSONObject writes "/" as "\/" inside base64). Null when a field is missing or malformed. */
        internal fun runnerProfile(profile: JSONObject): String? {
            val protocol = profile.optString("protocol")
            val descriptor = profile.optString("descriptor")
            val trust = profile.optString("trust")
            if (!protocol.matches(PROTOCOL) || !descriptor.matches(BASE64) || !trust.matches(BASE64)) return null
            return "{\"protocol\":\"$protocol\",\"descriptor\":\"$descriptor\",\"trust\":\"$trust\"}"
        }
        private val PROTOCOL = Regex("[a-z0-9-]{1,64}")
        private val BASE64 = Regex("[A-Za-z0-9+/]+={0,2}")

        /** save: the game's own flash, kept between sessions; written back by the runner on close. */
        fun open(rom: ByteArray, profileJson: String, save: String, workDir: String): KartEditionRunner {
            check(available)
            return KartEditionRunner(nativeOpen(rom, profileJson, save, workDir))
        }

        @JvmStatic private external fun nativeOpen(rom: ByteArray, profileJson: String, save: String, workDir: String): Long
        @JvmStatic private external fun nativeFrame(handle: Long, keys: Int, touch: Boolean, x: Int, y: Int)
        @JvmStatic private external fun nativeScreens(handle: Long, out: IntArray)
        @JvmStatic private external fun nativeAudio(handle: Long, out: ShortArray): Int
        @JvmStatic private external fun nativeError(handle: Long): String
        @JvmStatic private external fun nativeClose(handle: Long)
    }
}
