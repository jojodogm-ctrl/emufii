package eu.emufii.app.retro.companion

import eu.emufii.app.retro.companion.mkdd.MkddArt
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest

internal object DoubleDashResources {
    fun matches(game: File): Boolean = RandomAccessFile(game, "r").use { disc ->
        if (disc.length() < 0x440) return@use false
        val header = ByteArray(8).also(disc::readFully)
        String(header, 0, 6, Charsets.US_ASCII) in setOf("GM4E01", "GM4P01") && header[7] == 0.toByte()
    }

    @Synchronized fun prepare(game: File, output: File, cancelled: () -> Boolean) {
        RandomAccessFile(game, "r").use { disc ->
            val gameId = ByteArray(6).also(disc::readFully).toString(Charsets.US_ASCII)
            disc.seek(0x420)
            val offset = disc.readInt().toLong() and 0xffffffffL
            val header = ByteArray(0x100)
            require(offset <= disc.length() - header.size) { "Invalid Double Dash executable location" }
            disc.seek(offset)
            disc.readFully(header)
            fun word(at: Int) = (0..3).fold(0L) { value, i -> (value shl 8) or (header[at + i].toLong() and 255) }
            val size = (0 until 18).maxOf { if (word(0x90 + it * 4) == 0L) 0 else word(it * 4) + word(0x90 + it * 4) }
            require(size in 0x100..(16L * 1024 * 1024) && offset <= disc.length() - size) { "Invalid Double Dash executable size" }
            val executable = ByteArray(size.toInt())
            disc.seek(offset)
            disc.readFully(executable)
            val identity = hex(MessageDigest.getInstance("SHA-1").digest(executable))
            val expected = when (gameId) {
                "GM4E01" -> "e389e50357d4a5076ab3d38672204658f411123d"
                "GM4P01" -> "f3bf225dd81cd9eb094fa9f8415f95f6bbcb9d10"
                else -> error("Unsupported Double Dash region")
            }
            require(identity == expected) { "This Double Dash companion requires the original USA or PAL revision 0 disc" }
        }
        if (MkddArt.ready(output) && cacheValid(output)) return
        MkddArt.build(game, output, false) { _, _, _ ->
            if (cancelled()) throw IOException("Companion preparation cancelled")
        }?.let { throw IOException(it) }
        val hashes = JSONObject()
        val files = output.walkTopDown().filter { it.isFile && it.name != "emufii-companion-checksums.json" }.toList()
        require(files.size in 1..2048) { "Invalid Double Dash resource count" }
        for (file in files) hashes.put(file.relativeTo(output).invariantSeparatorsPath, sha256(file))
        val temporary = File(output, "emufii-companion-checksums.tmp")
        temporary.writeText(hashes.toString())
        check(temporary.renameTo(File(output, "emufii-companion-checksums.json"))) { "Could not save companion checksums" }
    }

    private fun cacheValid(output: File): Boolean = runCatching {
        val receipt = File(output, "emufii-companion-checksums.json")
        if (!receipt.isFile || receipt.length() > 512 * 1024) return@runCatching false
        val hashes = JSONObject(receipt.readText())
        if (hashes.length() !in 1..2048) return@runCatching false
        val root = output.canonicalFile.toPath()
        var total = 0L
        hashes.keys().asSequence().all { name ->
            val file = File(output, name)
            total += file.length()
            !File(name).isAbsolute && file.canonicalFile.toPath().startsWith(root) && total <= 128 * 1024 * 1024 &&
                sha256(file) == hashes.getString(name)
        }
    }.getOrDefault(false)

    private fun sha256(file: File): String {
        require(file.isFile && file.length() <= 16 * 1024 * 1024) { "Invalid companion resource" }
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                hash.update(buffer, 0, read)
            }
        }
        return hex(hash.digest())
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
}
