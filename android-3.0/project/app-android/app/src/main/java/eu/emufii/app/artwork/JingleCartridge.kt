package eu.emufii.app.artwork

import android.content.Context
import android.net.Uri
import eu.emufii.app.library.Console
import eu.emufii.app.library.RomsRepository
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

internal object JingleCartridge {
    private const val MIB = 1024L * 1024
    private const val MAX_ENTRIES = 4096

    fun stage(context: Context, console: Console, uri: Uri, filename: String, work: File): File? =
        context.contentResolver.openInputStream(uri)?.use { stage(it, console, filename, work) }

    internal fun stage(input: InputStream, console: Console, filename: String, work: File): File? {
        val limit = when (console) {
            Console.N64 -> RomsRepository.MAX_N64_ROM_BYTES
            Console.GBA -> 64 * MIB
            Console.NES, Console.SNES, Console.MASTER_SYSTEM, Console.MEGA_DRIVE, Console.GB, Console.GBC ->
                RomsRepository.MAX_RETRO_ROM_BYTES
            else -> return null
        }
        val extensions = if (console == Console.MEGA_DRIVE) console.extensions + "bin" else console.extensions
        val suffix = filename.substringAfterLast('.', "").lowercase()
        if (suffix != "zip" && suffix != "7z") {
            val ext = suffix.takeIf { it in extensions } ?: console.extensions.first()
            return copy(input, File(work, "boot.$ext"), limit)
        }
        // Stage archives to access their directory even when the SAF provider only offers a pipe.
        val archive = File(work, "cartridge.$suffix")
        try {
            if (copy(input, archive, limit + 4 * MIB) == null) return null
            return if (suffix == "zip") {
                ZipFile(archive).use { zip ->
                    if (zip.size() > MAX_ENTRIES) return null
                    val entry = zip.entries().asSequence()
                        .filter { !it.isDirectory && it.size in 1..limit }
                        .firstOrNull { extension(it.name, extensions) != null } ?: return null
                    val output = File(work, "boot.${extension(entry.name, extensions)}")
                    zip.getInputStream(entry).use { copy(it, output, limit) }
                }
            } else {
                SevenZFile.builder().setFile(archive).setMaxMemoryLimitKb(64 * 1024).get().use { seven ->
                    var preceding = 0L
                    for ((index, entry) in seven.entries.withIndex()) {
                        // Solid archives must also decompress the files before the cartridge.
                        if (index >= MAX_ENTRIES || preceding > limit) return null
                        if (entry.isDirectory) continue
                        if (entry.size !in 0..limit) return null
                        val ext = extension(entry.name, extensions)
                        if (entry.size > 0 && ext != null) {
                            return seven.getInputStream(entry).use { copy(it, File(work, "boot.$ext"), limit) }
                        }
                        preceding += entry.size
                    }
                    null
                }
            }
        } catch (_: IOException) {
            return null
        } finally {
            archive.delete()
        }
    }

    private fun extension(name: String?, allowed: Set<String>): String? {
        val path = name?.replace('\\', '/') ?: return null
        if (path.split('/').any { it.isEmpty() || it.startsWith('.') || it == "__MACOSX" }) return null
        val file = path.substringAfterLast('/').lowercase()
        // A README.md can sit next to a Mega Drive cartridge with the same extension.
        if (file == "readme.md" || file == "changelog.md" || file == "license.md") return null
        return file.substringAfterLast('.', "").takeIf { it in allowed }
    }

    private fun copy(input: InputStream, destination: File, limit: Long): File? {
        var complete = false
        try {
            var total = 0L
            destination.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > limit) return null
                    output.write(buffer, 0, count)
                }
            }
            complete = total > 0
            return destination.takeIf { complete }
        } finally {
            if (!complete) destination.delete()
        }
    }
}
