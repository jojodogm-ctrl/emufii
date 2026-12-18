package eu.emufii.app.retroachievements

import eu.emufii.app.library.ChdImage
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.zip.Inflater

/** The 2048-byte user data of a plain ISO, a CSO or a CHD. */
internal fun openRaDisc(file: RaFile): RaFile? {
    val magic = ByteArray(8)
    file.readAll(0, magic)
    val tag = String(magic, Charsets.ISO_8859_1)
    return when {
        tag.startsWith("CISO") -> CsoRaFile.open(file)
        tag == "MComprHD" -> {
            val reader = ChdImage.open(object : ChdImage.Source {
                override fun read(offset: Long, into: ByteArray, count: Int): Int = file.readAll(offset, into, count)
            }) ?: return null
            OffsetReaderRaFile { offset, into, count -> reader.read(offset, into, count) }
        }
        else -> file
    }
}

internal fun RaFile.readAll(offset: Long, into: ByteArray, count: Int = into.size): Int {
    var done = 0
    while (done < count) {
        val n = read(offset + done, into, done, count - done)
        if (n <= 0) break
        done += n
    }
    return done
}

class ChannelRaFile(private val channel: FileChannel) : RaFile {
    override val size: Long = channel.size()
    override fun read(offset: Long, into: ByteArray, at: Int, count: Int): Int {
        if (offset < 0 || offset >= size || count <= 0) return 0
        val n = channel.read(ByteBuffer.wrap(into, at, count), offset)
        return n.coerceAtLeast(0)
    }
}

/** The user data of a disc whose reader fills from index 0 (a CHD); [size] is unknown and unused for discs. */
class OffsetReaderRaFile(private val read: (Long, ByteArray, Int) -> Int) : RaFile {
    override val size: Long = Long.MAX_VALUE
    override fun read(offset: Long, into: ByteArray, at: Int, count: Int): Int {
        if (at == 0) return read(offset, into, count)
        val tmp = ByteArray(count)
        val n = read(offset, tmp, count)
        if (n > 0) System.arraycopy(tmp, 0, into, at, n)
        return n
    }
}

/**
 * A stream that cannot seek (a DS ROM inside a zip): reading forward skips, reading backward opens it again. The DS
 * hash reads header, ARM9, ARM7 and icon, almost always in that order, so one pass is the usual cost.
 */
class StreamRaFile(override val size: Long, private val open: () -> InputStream?) : RaFile, AutoCloseable {
    private var stream: InputStream? = null
    private var position = 0L

    override fun read(offset: Long, into: ByteArray, at: Int, count: Int): Int {
        if (offset < 0 || count <= 0) return 0
        if (stream == null || offset < position) {
            stream?.close()
            stream = open() ?: return 0
            position = 0
        }
        val input = stream ?: return 0
        while (position < offset) {
            val skipped = input.skip(offset - position)
            if (skipped <= 0) {
                if (input.read() < 0) return 0
                position++
            } else position += skipped
        }
        var done = 0
        while (done < count) {
            val n = input.read(into, at + done, count - done)
            if (n <= 0) break
            done += n
        }
        position += done
        return done
    }

    override fun close() {
        stream?.close()
        stream = null
    }
}

/** CISO v0/v1 (PSP `.cso`): deflated blocks behind an index; rcheevos hashes the disc it decompresses to. */
class CsoRaFile private constructor(
    private val file: RaFile,
    override val size: Long,
    private val blockSize: Int,
    private val align: Int,
    private val blocks: Int,
) : RaFile {
    // A launcher selection usually reads only a few sectors of a multi-gigabyte disc.
    private val index = ByteBuffer.allocate((INDEX_PAGE_BLOCKS + 1) * 4).order(ByteOrder.LITTLE_ENDIAN)
    private val dataStart = HEADER_SIZE + (blocks + 1L) * 4
    private var firstIndex = -1
    private var cachedBlock = -1
    private val block = ByteArray(blockSize)

    override fun read(offset: Long, into: ByteArray, at: Int, count: Int): Int {
        if (offset < 0 || offset >= size) return 0
        var done = 0
        val wanted = minOf(count.toLong(), size - offset).toInt()
        while (done < wanted) {
            val position = offset + done
            val n = (position / blockSize).toInt()
            if (!load(n)) break
            val within = (position % blockSize).toInt()
            val copied = minOf(wanted - done, blockSize - within)
            System.arraycopy(block, within, into, at + done, copied)
            done += copied
        }
        return done
    }

    private fun load(n: Int): Boolean {
        if (n == cachedBlock) return true
        val page = n - n % INDEX_PAGE_BLOCKS
        if (page != firstIndex) {
            val bytes = (minOf(INDEX_PAGE_BLOCKS, blocks - page) + 1) * 4
            firstIndex = -1
            if (file.readAll(HEADER_SIZE + page * 4L, index.array(), bytes) != bytes) return false
            firstIndex = page
        }
        val at = (n - page) * 4
        val entry = index.getInt(at)
        val plain = entry < 0
        val start = (entry.toLong() and 0x7FFFFFFFL) shl align
        val end = (index.getInt(at + 4).toLong() and 0x7FFFFFFFL) shl align
        val length = end - start
        val padding = (1L shl align) - 1
        val maxPacked = blockSize + (blockSize / 16) + 64
        val expected = minOf(blockSize.toLong(), size - n.toLong() * blockSize).toInt()
        if (start < dataStart || end > file.size || length <= 0 || length > maxPacked + padding) return false
        cachedBlock = -1
        if (plain) {
            if (length < expected || file.readAll(start, block, expected) != expected) return false
        } else {
            val raw = ByteArray(minOf(length, maxPacked.toLong()).toInt())
            if (file.readAll(start, raw) != raw.size) return false
            val inflater = Inflater(true)
            try {
                inflater.setInput(raw)
                var out = 0
                while (out < expected) {
                    val k = inflater.inflate(block, out, expected - out)
                    if (k == 0) return false
                    out += k
                }
            } catch (_: java.util.zip.DataFormatException) {
                return false
            } finally {
                inflater.end()
            }
        }
        cachedBlock = n
        return true
    }

    companion object {
        private const val HEADER_SIZE = 0x18
        private const val INDEX_PAGE_BLOCKS = 1024

        fun open(file: RaFile): CsoRaFile? {
            val header = ByteArray(HEADER_SIZE)
            if (file.readAll(0, header) != header.size) return null
            if (String(header, 0, 4, Charsets.ISO_8859_1) != "CISO") return null
            val fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val total = fields.getLong(8)
            val blockSize = fields.getInt(16)
            val version = header[20].toInt() and 0xFF
            val align = header[21].toInt() and 0xFF
            if (version > 1 || align > 31 || blockSize !in 1..(1 shl 20) || total <= 0) return null
            val blocks = (total - 1) / blockSize + 1
            if (blocks >= Int.MAX_VALUE || HEADER_SIZE + (blocks + 1) * 4 > file.size) return null
            return CsoRaFile(file, total, blockSize, align, blocks.toInt())
        }
    }
}
