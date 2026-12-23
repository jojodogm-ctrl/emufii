package eu.emufii.app.retro

import android.view.KeyEvent
import eu.emufii.app.library.Console
import java.io.InputStream
import java.util.zip.CRC32

private val gameBoyButtons = mapOf(
    KeyEvent.KEYCODE_BUTTON_A to 8, KeyEvent.KEYCODE_BUTTON_B to 0,
    KeyEvent.KEYCODE_BUTTON_SELECT to 2, KeyEvent.KEYCODE_BUTTON_START to 3,
    KeyEvent.KEYCODE_DPAD_UP to 4, KeyEvent.KEYCODE_DPAD_DOWN to 5,
    KeyEvent.KEYCODE_DPAD_LEFT to 6, KeyEvent.KEYCODE_DPAD_RIGHT to 7,
)

/**
 * A console the app runs itself: its libretro core (built with the app, in the native library dir),
 * the engine's input map, and the options every peer of a session loads. The handshake hashes the
 * options: a peer with another value is refused before frame 0, so iOS keeps the same table.
 */
enum class RetroSystem(
    val console: Console,
    val coreLibrary: String,
    val inputMap: String,
    val aspect: Float,
    private val buttons: Map<Int, Int>,
) {
    // Bits in the NES shift register's order: A B Select Start Up Down Left Right.
    NES(
        Console.NES, "libfceumm_libretro.so", "nes", 4f / 3f,
        mapOf(
            KeyEvent.KEYCODE_BUTTON_A to 0, KeyEvent.KEYCODE_BUTTON_B to 1,
            KeyEvent.KEYCODE_BUTTON_SELECT to 2, KeyEvent.KEYCODE_BUTTON_START to 3,
            KeyEvent.KEYCODE_DPAD_UP to 4, KeyEvent.KEYCODE_DPAD_DOWN to 5,
            KeyEvent.KEYCODE_DPAD_LEFT to 6, KeyEvent.KEYCODE_DPAD_RIGHT to 7,
        )
    ),

    // RETRO_DEVICE_ID_JOYPAD order: B Y Select Start Up Down Left Right A X L R.
    SNES(
        Console.SNES, "libmednafen_supafaust_libretro.so", "snes", 4f / 3f,
        mapOf(
            KeyEvent.KEYCODE_BUTTON_B to 0, KeyEvent.KEYCODE_BUTTON_Y to 1,
            KeyEvent.KEYCODE_BUTTON_SELECT to 2, KeyEvent.KEYCODE_BUTTON_START to 3,
            KeyEvent.KEYCODE_DPAD_UP to 4, KeyEvent.KEYCODE_DPAD_DOWN to 5,
            KeyEvent.KEYCODE_DPAD_LEFT to 6, KeyEvent.KEYCODE_DPAD_RIGHT to 7,
            KeyEvent.KEYCODE_BUTTON_A to 8, KeyEvent.KEYCODE_BUTTON_X to 9,
            KeyEvent.KEYCODE_BUTTON_L1 to 10, KeyEvent.KEYCODE_BUTTON_R1 to 11,
        )
    ),

    // native/cores/n64/n64_core.h: A B Z Start, D-pad, L R, C up/down/left/right; the stick in bytes 2-3.
    N64(
        Console.N64, "libmupen64plus_next_libretro.so", "n64", 4f / 3f,
        mapOf(
            KeyEvent.KEYCODE_BUTTON_A to 0, KeyEvent.KEYCODE_BUTTON_B to 1,
            KeyEvent.KEYCODE_BUTTON_L2 to 2, KeyEvent.KEYCODE_BUTTON_START to 3,
            KeyEvent.KEYCODE_DPAD_UP to 4, KeyEvent.KEYCODE_DPAD_DOWN to 5,
            KeyEvent.KEYCODE_DPAD_LEFT to 6, KeyEvent.KEYCODE_DPAD_RIGHT to 7,
            KeyEvent.KEYCODE_BUTTON_L1 to 8, KeyEvent.KEYCODE_BUTTON_R1 to 9,
            KeyEvent.KEYCODE_BUTTON_Y to 10, KeyEvent.KEYCODE_BUTTON_X to 12,
        )
    ),
    // BlastEm maps libretro A and R to the two Master System buttons (Mega Drive B and C).
    MASTER_SYSTEM(
        Console.MASTER_SYSTEM, "libblastem_libretro.so", "sms", 4f / 3f,
        mapOf(
            KeyEvent.KEYCODE_BUTTON_A to 8, KeyEvent.KEYCODE_BUTTON_B to 11,
            KeyEvent.KEYCODE_DPAD_UP to 4, KeyEvent.KEYCODE_DPAD_DOWN to 5,
            KeyEvent.KEYCODE_DPAD_LEFT to 6, KeyEvent.KEYCODE_DPAD_RIGHT to 7,
        )
    ),
    MEGA_DRIVE(
        Console.MEGA_DRIVE, "libblastem_libretro.so", "md", 4f / 3f,
        mapOf(
            KeyEvent.KEYCODE_BUTTON_A to 0, KeyEvent.KEYCODE_BUTTON_B to 8,
            KeyEvent.KEYCODE_BUTTON_R1 to 11, KeyEvent.KEYCODE_BUTTON_L1 to 10,
            KeyEvent.KEYCODE_BUTTON_X to 1, KeyEvent.KEYCODE_BUTTON_Y to 9,
            KeyEvent.KEYCODE_BUTTON_SELECT to 2, KeyEvent.KEYCODE_BUTTON_START to 3,
            KeyEvent.KEYCODE_DPAD_UP to 4, KeyEvent.KEYCODE_DPAD_DOWN to 5,
            KeyEvent.KEYCODE_DPAD_LEFT to 6, KeyEvent.KEYCODE_DPAD_RIGHT to 7,
        )
    ),
    GB(Console.GB, "libemufii_gb_link.so", "gb", 160f / 144f, gameBoyButtons),
    GBC(Console.GBC, "libemufii_gb_link.so", "gbc", 160f / 144f, gameBoyButtons),
    GBA(
        Console.GBA, "libemufii_gba_link.so", "gba", 240f / 160f,
        gameBoyButtons + mapOf(KeyEvent.KEYCODE_BUTTON_L1 to 10, KeyEvent.KEYCODE_BUTTON_R1 to 11)
    ),
    GAMECUBE(
        Console.GAMECUBE, "libemufii_dolphin.so", "gc", 4f / 3f,
        mapOf(
            KeyEvent.KEYCODE_BUTTON_A to 8, KeyEvent.KEYCODE_BUTTON_B to 9,
            KeyEvent.KEYCODE_BUTTON_X to 10, KeyEvent.KEYCODE_BUTTON_Y to 11,
            KeyEvent.KEYCODE_BUTTON_START to 12, KeyEvent.KEYCODE_BUTTON_R1 to 4,
            KeyEvent.KEYCODE_BUTTON_L1 to 6, KeyEvent.KEYCODE_BUTTON_L2 to 6,
            KeyEvent.KEYCODE_BUTTON_R2 to 5,
            KeyEvent.KEYCODE_DPAD_LEFT to 0, KeyEvent.KEYCODE_DPAD_RIGHT to 1,
            KeyEvent.KEYCODE_DPAD_DOWN to 2, KeyEvent.KEYCODE_DPAD_UP to 3,
        )
    ),
    WII(
        Console.WII, "libemufii_dolphin.so", "wii", 4f / 3f,
        mapOf(
            KeyEvent.KEYCODE_BUTTON_A to 0, KeyEvent.KEYCODE_BUTTON_B to 1,
            KeyEvent.KEYCODE_BUTTON_START to 2, KeyEvent.KEYCODE_BUTTON_SELECT to 3,
            KeyEvent.KEYCODE_BUTTON_X to 4, KeyEvent.KEYCODE_BUTTON_Y to 5,
            KeyEvent.KEYCODE_BUTTON_THUMBL to 7,
            KeyEvent.KEYCODE_DPAD_UP to 8, KeyEvent.KEYCODE_DPAD_DOWN to 9,
            KeyEvent.KEYCODE_DPAD_LEFT to 10, KeyEvent.KEYCODE_DPAD_RIGHT to 11,
        )
    );

    val dolphin: Boolean get() = this == GAMECUBE || this == WII

    /** N64: the left stick is analog, the right stick is the four C buttons, the left trigger is Z. */
    val analogStick: Boolean get() = this == N64

    /** Stick in bytes 2-3 as N64 units: full deflection is 80, as on a real pad; up is positive. */
    fun stickBytes(x: Float, y: Float): Int {
        fun unit(v: Float) = (v.coerceIn(-1f, 1f) * N64_STICK_FULL).toInt() and 0xFF
        return unit(x) shl 16 or (unit(-y) shl 24)
    }

    fun cButtons(x: Float, y: Float): Int {
        var bits = 0
        if (y < -STICK_ON) bits = bits or (1 shl 10)
        if (y > STICK_ON) bits = bits or (1 shl 11)
        if (x < -STICK_ON) bits = bits or (1 shl 12)
        if (x > STICK_ON) bits = bits or (1 shl 13)
        return bits
    }

    fun triggerBits(left: Float, right: Float): Int =
        (if (left > STICK_ON) 1 shl 2 else 0) or (if (right > STICK_ON) 1 shl 9 else 0)

    /** Bit of [keyCode] in this console's pad word, or -1. */
    fun bitOf(keyCode: Int): Int = buttons[keyCode] ?: -1

    val upBit: Int get() = buttons.getValue(KeyEvent.KEYCODE_DPAD_UP)
    val downBit: Int get() = buttons.getValue(KeyEvent.KEYCODE_DPAD_DOWN)
    val leftBit: Int get() = buttons.getValue(KeyEvent.KEYCODE_DPAD_LEFT)
    val rightBit: Int get() = buttons.getValue(KeyEvent.KEYCODE_DPAD_RIGHT)

    /** `key=value` pairs for the core; [seats] is the session's, a multitap is not neutral on every game. */
    fun options(seats: Int): List<String> = when (this) {
        // native/cores/n64/core-options.cfg is built into the bridge whole.
        NES, N64, GB, GBC, GBA, GAMECUBE, WII -> emptyList()
        MASTER_SYSTEM, MEGA_DRIVE -> listOf(
            "blastem_ram_init=zero",
            "blastem_io_1=gamepad6.1",
            "blastem_io_2=gamepad6.2",
            "blastem_megawifi=off",
        )
        // SnesCore::supafaustOptions (native/cores/snes/snes_core.cpp), value for value.
        SNES -> listOf(
            "supafaust_region=auto",
            "supafaust_frame_begin_vblank=enabled",
            "supafaust_run_ahead=disabled",
            "supafaust_multitap=" + if (seats > 2) "port2" else "disabled",
            "supafaust_cx4_clock_rate=100",
            "supafaust_superfx_clock_rate=100",
            "supafaust_superfx_icache=disabled",
            "supafaust_audio_rate=disabled",
            "supafaust_pixel_format=rgb565",
            "supafaust_h_filter=phr256blend_auto512",
            "supafaust_deinterlacer=bob_offset",
            "supafaust_correct_aspect=enabled",
            "supafaust_slstart=0",
            "supafaust_slend=223",
            "supafaust_slstartp=0",
            "supafaust_slendp=238",
            "supafaust_thread_affinity_emu=0x0",
            "supafaust_thread_affinity_ppu=0x0",
            "supafaust_renderer=st",
        )
    }

    companion object {
        /** UDP port of the host's hub; guests reach it at the sentinel. */
        const val LOCKSTEP_PORT = 7311
        private const val N64_STICK_FULL = 80f
        private const val STICK_ON = 0.5f

        fun of(console: Console): RetroSystem? = entries.firstOrNull { it.console == console }

        /** The engine's ROM CRC (native/lockstep/src/util.cpp romIdentityCrc): no iNES header, no trainer. */
        fun romCrc(console: Console, rom: ByteArray): Long {
            var skip = 0
            if (console == Console.NES && rom.size >= 16 &&
                rom[0] == 'N'.code.toByte() && rom[1] == 'E'.code.toByte() &&
                rom[2] == 'S'.code.toByte() && rom[3] == 0x1A.toByte()
            ) {
                skip = 16
                if (rom[6].toInt() and 0x04 != 0) skip += 512
            }
            skip = skip.coerceAtMost(rom.size)
            return CRC32().apply { update(rom, skip, rom.size - skip) }.value
        }

        fun productCode(console: Console, rom: ByteArray): String =
            productCode(console, romCrc(console, rom))

        internal fun productCode(console: Console, crc: Long): String = console.shortLabel + "-" + "%08X".format(crc)

        internal fun n64ProductCode(input: InputStream, maxBytes: Long): String? {
            val crc = CRC32()
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) return productCode(Console.N64, crc.value)
                total += count
                if (count == 0 || total > maxBytes) return null
                crc.update(buffer, 0, count)
            }
        }

        /** Same id on every peer for one session code: it heads every datagram. */
        fun sessionId(code: String): Int {
            var h = 0x811C9DC5.toInt()
            for (b in code.uppercase().toByteArray()) {
                h = h xor (b.toInt() and 0xFF)
                h *= 0x01000193
            }
            return h
        }
    }
}
