package eu.emufii.app.artwork

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import eu.emufii.app.BuildConfig
import eu.emufii.app.library.Console
import eu.emufii.app.library.EXEFS_HEADER_SIZE
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomHeaderReader
import eu.emufii.app.library.findExeFsEntry
import eu.emufii.app.music.WiiKeys
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

internal object RomJingle {
    private const val LIMIT = 8 * 1024 * 1024

    fun supports(rom: Rom) = when (rom.console) {
        Console.THREE_DS, Console.WII, Console.PSP -> true
        Console.WII_U -> rom.filename.endsWith(".wua", true) || rom.filename.endsWith(".rpx", true)
        else -> EmulatedJingle.supports(rom.console)
    }

    suspend fun extract(context: Context, rom: Rom, target: File): Boolean = when (rom.console) {
        Console.PSP -> target.outputStream().use { PspJingle.extract(context, rom, it) }
        Console.WII_U -> target.outputStream().use { WiiUJingle.extract(context, rom, it) }
        Console.THREE_DS, Console.WII -> target.outputStream().use { extractBanner(context, rom, it) }
        else -> EmulatedJingle.extract(context, rom, target)
    }

    private fun extractBanner(context: Context, rom: Rom, output: OutputStream): Boolean {
        val resolver = context.contentResolver
        val audio = when (rom.console) {
            Console.THREE_DS -> {
                val header = RomHeaderReader(context).read(rom.uri, rom.filename.endsWith(".cia", true)) ?: return false
                if (!header.isDecrypted || header.exefsSize < 0x200) return false
                val file = resolver.openFileDescriptor(rom.uri, "r") ?: return false
                ParcelFileDescriptor.AutoCloseInputStream(file).use {
                    readCwav(it.channel, header.exefsOffset, header.exefsSize)
                }
            }
            Console.WII -> {
                if (!dolphinAvailable) return false
                resolver.openFileDescriptor(rom.uri, "r")?.use { disc ->
                    val banner = if (BuildConfig.PLAYER_DOLPHIN) {
                        WiiKeys.withRetailKey(context) { readWiiBanner(disc.fd, it) }
                    } else {
                        readWiiBanner(disc.fd, null)
                    }
                    soundFromBanner(banner ?: return false)
                }
            }
            else -> null
        } ?: return false
        val wav = decode(audio) ?: return false
        output.write(wav)
        return true
    }

    private val dolphinAvailable by lazy {
        try {
            System.loadLibrary("emufii_dolphin")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    @Keep
    private external fun readWiiBanner(fd: Int, retail: ByteArray?): ByteArray?

    internal fun readCwav(file: FileChannel, base: Long, size: Long): ByteArray? {
        val entries = file.readAt(base, EXEFS_HEADER_SIZE) ?: return null
        val entry = findExeFsEntry(entries, size, "banner") ?: return null
        if (entry.size < 0x88) return null
        val start = base + entry.offset
        val banner = file.readAt(start, 0x88) ?: return null
        if (banner.tag(0) != "CBMD") return null
        val audioOffset = banner.getInt(0x84)
        if (audioOffset.toLong() !in 0x88L..entry.size - 0x2c) return null
        val wave = file.readAt(start + audioOffset, 0x2c) ?: return null
        if (wave.tag(0) != "CWAV") return null
        val audioSize = wave.order(wave.cwavByteOrder() ?: return null).getInt(0x0c)
        if (audioSize !in 0x2c..LIMIT || audioSize > entry.size - audioOffset) return null
        return file.readAt(start + audioOffset, audioSize)?.array()
    }

    private fun FileChannel.readAt(offset: Long, size: Int): ByteBuffer? {
        val buffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        while (buffer.hasRemaining()) {
            if (read(buffer, offset + buffer.position()) <= 0) return null
        }
        return buffer
    }

    internal fun soundFromBanner(banner: ByteArray): ByteArray? {
        val bytes = ByteBuffer.wrap(banner)
        val archive = (0..minOf(0x800, banner.size - 16) step 4)
            .firstOrNull { bytes.getInt(it) == 0x55aa382d } ?: return null
        val root = archive + bytes.getInt(archive + 4)
        if (root !in archive + 0x10..banner.size - 12) return null
        val count = bytes.getInt(root + 8)
        if (count !in 2..minOf(4096, (banner.size - root) / 12)) return null
        val names = root + count * 12
        val namesEnd = archive.toLong() + bytes.getInt(archive + 8) + (root - archive)
        if (namesEnd !in names.toLong()..banner.size.toLong()) return null
        for (index in 1 until count) {
            val node = root + index * 12
            val type = bytes.getInt(node)
            if (type ushr 24 != 0) continue
            val name = names + (type and 0xffffff)
            if (name > namesEnd - 10 || bytes.tag(name, 10) != "sound.bin\u0000") continue
            val start = archive + bytes.getInt(node + 4)
            val length = bytes.getInt(node + 8)
            if (start !in namesEnd.toInt()..banner.size || length !in 4..banner.size - start) return null
            if (bytes.tag(start) != "IMD5") return banner.copyOfRange(start, start + length)
            if (length < 0x20) return null
            val payload = bytes.getInt(start + 4)
            if (payload !in 4..length - 0x20) return null
            return banner.copyOfRange(start + 0x20, start + 0x20 + payload)
        }
        return null
    }

    internal fun decode(audio: ByteArray): ByteArray? = try {
        val packed = ByteBuffer.wrap(audio)
        val start = if (packed.tag(0) == "LZ77") 4 else 0
        val payload = if (packed.get(start).toInt() == 0x10) lz10(packed, start) else audio
        val bytes = ByteBuffer.wrap(payload)
        when (bytes.tag(0)) {
            "RIFF" -> payload.takeIf { bytes.tag(8) == "WAVE" }
            "CWAV" -> cwav(bytes)
            "BNS " -> bns(bytes)
            else -> null
        }
    } catch (_: IndexOutOfBoundsException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun ByteBuffer.cwavByteOrder(): ByteOrder? = when (order(ByteOrder.BIG_ENDIAN).getShort(4).toInt() and 0xffff) {
        0xfeff -> ByteOrder.BIG_ENDIAN
        0xfffe -> ByteOrder.LITTLE_ENDIAN
        else -> null
    }

    private fun cwav(bytes: ByteBuffer): ByteArray {
        bytes.order(requireNotNull(bytes.cwavByteOrder()))
        val info = bytes.getInt(0x18)
        val data = bytes.getInt(0x24)
        val table = info + 0x1c
        require(bytes.tag(info) == "INFO" && bytes.tag(data) == "DATA")
        val codec = bytes.get(info + 8).toInt()
        return wav(bytes.getInt(info + 0x0c), bytes.getInt(info + 0x14), bytes.getInt(table)) { channel, samples ->
            val entry = table + bytes.getInt(table + 8 + 8 * channel)
            val start = data + 8 + bytes.getInt(entry + 4)
            when (codec) {
                0 -> ShortArray(samples) { (bytes.get(start + it).toInt() shl 8).toShort() }
                1 -> ShortArray(samples) { bytes.getShort(start + 2 * it) }
                2 -> {
                    val coefficients = entry + bytes.getInt(entry + 0x0c)
                    dsp(bytes, start, coefficients, coefficients + 0x22, samples)
                }
                3 -> ima(bytes, start, entry + bytes.getInt(entry + 0x0c), samples)
                else -> throw IllegalArgumentException("Unsupported CWAV codec")
            }
        }
    }

    private fun bns(bytes: ByteBuffer): ByteArray {
        require(bytes.getInt(4) == 0xfeff0100.toInt())
        val count = bytes.getShort(0x0e).toInt()
        require(count in 2..16)
        val chunks = (0 until count).associate {
            val offset = bytes.getInt(0x10 + 8 * it)
            bytes.tag(offset) to offset + 8
        }
        val info = requireNotNull(chunks["INFO"])
        val data = requireNotNull(chunks["DATA"])
        require(bytes.get(info).toInt() == 0)
        val table = info + bytes.getInt(info + 0x10)
        return wav(bytes.getShort(info + 4).toInt() and 0xffff, bytes.getInt(info + 0x0c), bytes.get(info + 2).toInt()) { channel, samples ->
            val entry = info + bytes.getInt(table + channel * 4)
            val coefficients = info + bytes.getInt(entry + 4)
            dsp(bytes, data + bytes.getInt(entry), coefficients, coefficients + 0x24, samples)
        }
    }

    private fun lz10(bytes: ByteBuffer, start: Int): ByteArray {
        val size = bytes.getInt(start).let { Integer.reverseBytes(it) ushr 8 }
        require(size in 4..LIMIT)
        val output = ByteArray(size)
        var source = start + 4
        var target = 0
        while (target < size) {
            val flags = bytes.get(source++).toInt()
            for (bit in 7 downTo 0) {
                if (target == size) break
                if (flags and (1 shl bit) == 0) {
                    output[target++] = bytes.get(source++)
                } else {
                    val pair = bytes.getShort(source).toInt() and 0xffff
                    source += 2
                    val distance = (pair and 0xfff) + 1
                    require(distance <= target)
                    repeat(minOf(3 + (pair ushr 12), size - target)) {
                        output[target] = output[target - distance]
                        target++
                    }
                }
            }
        }
        return output
    }

    private val imaSteps = intArrayOf(
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31,
        34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143,
        157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544,
        598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878,
        2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894,
        6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818,
        18500, 20350, 22385, 24623, 27086, 29794, 32767,
    )
    private val imaIndexes = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8)

    private fun ima(bytes: ByteBuffer, start: Int, state: Int, samples: Int): ShortArray {
        var value = bytes.getShort(state).toInt()
        var index = bytes.getShort(state + 2).toInt()
        require(index in imaSteps.indices)
        return ShortArray(samples) { sample ->
            val packed = bytes.get(start + sample / 2).toInt()
            val nibble = (packed shr (4 * (sample % 2))) and 15
            val step = imaSteps[index]
            var delta = step shr 3
            if (nibble and 4 != 0) delta += step
            if (nibble and 2 != 0) delta += step shr 1
            if (nibble and 1 != 0) delta += step shr 2
            value = (value + if (nibble and 8 == 0) delta else -delta).coerceIn(-32768, 32767)
            index = (index + imaIndexes[nibble and 7]).coerceIn(imaSteps.indices)
            value.toShort()
        }
    }

    private fun dsp(bytes: ByteBuffer, start: Int, coefficients: Int, history: Int, samples: Int): ShortArray {
        val result = ShortArray(samples)
        var previous = bytes.getShort(history).toInt()
        var older = bytes.getShort(history + 2).toInt()
        for (frame in 0 until (samples + 13) / 14) {
            val offset = start + frame * 8
            val header = bytes.get(offset).toInt() and 0xff
            require(header ushr 4 < 8)
            val a = bytes.getShort(coefficients + (header ushr 4) * 4).toInt()
            val b = bytes.getShort(coefficients + (header ushr 4) * 4 + 2).toInt()
            for (index in 0 until minOf(14, samples - frame * 14)) {
                val packed = bytes.get(offset + 1 + index / 2).toInt()
                val nibble = (packed shr (if (index % 2 == 0) 4 else 0) and 15).let { if (it >= 8) it - 16 else it }
                val signal = nibble shl (header and 15)
                val value = (((signal.toLong() shl 11) + a * previous.toLong() + b * older.toLong() + 1024) shr 11)
                    .coerceIn(-32768, 32767).toInt()
                older = previous
                previous = value
                result[frame * 14 + index] = value.toShort()
            }
        }
        return result
    }

    private fun wav(rate: Int, samples: Int, count: Int, decode: (Int, Int) -> ShortArray): ByteArray {
        require(rate in 8000..96000 && samples > 0 && count in 1..2)
        val frames = minOf(samples, rate * 10)
        val channels = List(count) { decode(it, frames) }
        val size = frames * count * 2
        val output = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
        output.put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray()).putInt(16)
        output.putShort(1).putShort(count.toShort()).putInt(rate).putInt(rate * count * 2)
        output.putShort((count * 2).toShort()).putShort(16).put("data".toByteArray()).putInt(size)
        for (frame in 0 until frames) for (channel in channels) output.putShort(channel[frame])
        return output.array()
    }

    private fun ByteBuffer.tag(offset: Int, length: Int = 4) = String(array(), offset, length, Charsets.US_ASCII)
}
