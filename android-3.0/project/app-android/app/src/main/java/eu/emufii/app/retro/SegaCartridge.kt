package eu.emufii.app.retro

import eu.emufii.app.artwork.JingleCartridge
import eu.emufii.app.library.Console
import eu.emufii.app.library.RomsRepository
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files

internal object SegaCartridge {
    private const val HEADER = 512
    private const val BLOCK = 16 * 1024

    fun read(input: InputStream, console: Console, filename: String, cache: File): ByteArray? {
        val bytes = when (filename.substringAfterLast('.').lowercase()) {
            "zip", "7z" -> {
                val work = Files.createTempDirectory(cache.toPath(), "sega-").toFile()
                try {
                    JingleCartridge.stage(input, console, filename, work)?.readBytes() ?: return null
                } finally {
                    work.deleteRecursively()
                }
            }
            else -> {
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (n == 0 || out.size() + n > RomsRepository.MAX_RETRO_ROM_BYTES) return null
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        }
        if (bytes.isEmpty()) return null
        if (console == Console.MASTER_SYSTEM && bytes.size % 8192 == HEADER &&
            listOf(0x1ff0, 0x3ff0, 0x7ff0).any { offset ->
                HEADER + offset + 8 <= bytes.size && String(bytes, HEADER + offset, 8, Charsets.US_ASCII) == "TMR SEGA"
            }
        ) return bytes.copyOfRange(HEADER, bytes.size)

        // SMD stores odd bytes before even bytes in each block. Hash and play the same flat cartridge.
        if (console != Console.MEGA_DRIVE || bytes.size < HEADER || bytes[1] != 3.toByte() ||
            bytes[8] != 0xaa.toByte() || bytes[9] != 0xbb.toByte() || (3..7).any { bytes[it] != 0.toByte() }
        ) return bytes
        if (bytes[2] != 0.toByte() || bytes.size <= HEADER || (bytes.size - HEADER) % BLOCK != 0) return null
        val rom = ByteArray(bytes.size - HEADER)
        for (start in rom.indices step BLOCK) {
            for (i in 0 until BLOCK / 2) {
                rom[start + 2 * i] = bytes[HEADER + start + BLOCK / 2 + i]
                rom[start + 2 * i + 1] = bytes[HEADER + start + i]
            }
        }
        return rom
    }
}
