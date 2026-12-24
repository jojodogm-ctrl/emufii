package eu.emufii.app.gameart

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** A game file read at any position. A read that runs past the end returns the bytes that exist, down to none. */
internal interface RomBytes {
    val size: Long
    fun read(offset: Long, length: Int): ByteArray
}

internal class ArrayRomBytes(private val data: ByteArray) : RomBytes {
    override val size get() = data.size.toLong()

    override fun read(offset: Long, length: Int): ByteArray {
        if (offset < 0 || offset >= data.size || length <= 0) return ByteArray(0)
        val start = offset.toInt()
        return data.copyOfRange(start, start + minOf(length, data.size - start))
    }
}

/** A read the file refuses ends the bytes there, like the end of the file. */
internal class ChannelRomBytes(private val channel: FileChannel) : RomBytes {
    override val size: Long = try {
        channel.size()
    } catch (_: IOException) {
        0L
    }

    override fun read(offset: Long, length: Int): ByteArray {
        if (offset < 0 || offset >= size || length <= 0) return ByteArray(0)
        val buffer = ByteBuffer.allocate(minOf(length.toLong(), size - offset).toInt())
        try {
            while (buffer.hasRemaining()) {
                if (channel.read(buffer, offset + buffer.position()) <= 0) break
            }
        } catch (_: IOException) {
        }
        return if (buffer.hasRemaining()) buffer.array().copyOf(buffer.position()) else buffer.array()
    }
}

internal fun ByteArray.u8(at: Int): Int = this[at].toInt() and 0xFF

internal fun ByteArray.u16(at: Int): Int = u8(at) or (u8(at + 1) shl 8)

internal fun ByteArray.u32(at: Int): Long = u16(at).toLong() or (u16(at + 2).toLong() shl 16)

internal fun ByteArray.hasTag(at: Int, tag: String): Boolean =
    at >= 0 && at <= size - tag.length && tag.indices.all { this[at + it] == tag[it].code.toByte() }
