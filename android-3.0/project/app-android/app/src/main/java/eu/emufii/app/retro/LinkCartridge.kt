package eu.emufii.app.retro

import eu.emufii.app.artwork.JingleCartridge
import eu.emufii.app.library.Console
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.zip.CRC32

internal object LinkCartridge {
    fun read(
        input: InputStream,
        console: Console,
        filename: String,
        cache: File,
        output: OutputStream? = null,
        crc: CRC32 = CRC32(),
    ): String? {
        val limit = when (console) {
            Console.GB, Console.GBC -> 8 * 1024 * 1024
            Console.GBA -> 32 * 1024 * 1024
            else -> return null
        }
        fun consume(image: InputStream): String? {
            val buffer = ByteArray(64 * 1024)
            var size = 0
            while (true) {
                val count = image.read(buffer)
                if (count < 0) break
                if (count == 0 || count > limit - size) return null
                size += count
                crc.update(buffer, 0, count)
                output?.write(buffer, 0, count)
            }
            if (size < (if (console == Console.GBA) 0xc0 else 0x150)) return null
            return RetroSystem.productCode(console, crc.value)
        }
        val suffix = filename.substringAfterLast('.').lowercase()
        if (suffix != "zip" && suffix != "7z") return consume(input)
        val work = Files.createTempDirectory(cache.toPath(), "link-").toFile()
        return try {
            JingleCartridge.stage(input, console, filename, work)?.inputStream()?.use(::consume)
        } finally {
            work.deleteRecursively()
        }
    }
}
