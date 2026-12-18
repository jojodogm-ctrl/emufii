package eu.emufii.app.artwork

import eu.emufii.app.library.ZstdDecoder
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Reads only the WUA directory entries and ZArchive v1 blocks needed for the boot sound. */
internal object WiiUArchive {
    private const val FOOTER_SIZE = 144
    private const val ENTRY_SIZE = 16
    private const val BLOCK_SIZE = 65536
    private const val BLOCKS_PER_RECORD = 16
    private const val RECORD_SIZE = 8 + 2 * BLOCKS_PER_RECORD
    private val titleFolder = Regex("([0-9a-f]{8})([0-9a-f]{8})_v([0-9]+)", RegexOption.IGNORE_CASE)

    fun bootSound(file: FileChannel): ByteArray? = try {
        Reader(file).bootSound()
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    private fun FileChannel.bytes(position: Long, count: Int): ByteBuffer {
        val buffer = ByteBuffer.allocate(count)
        while (buffer.hasRemaining()) {
            if (read(buffer, position + buffer.position()) <= 0) throw IOException("Incomplete WUA")
        }
        buffer.flip()
        return buffer
    }

    private data class Section(val offset: Long, val size: Long) {
        fun position(relative: Long, count: Int): Long {
            require(relative >= 0 && relative <= size - count)
            return offset + relative
        }
    }

    private data class Node(val name: String, val file: Boolean, val offset: Long, val size: Long)
    private data class Title(val node: Node, val type: String, val id: String, val version: Int)

    private class Reader(val file: FileChannel) {
        private val data: Section
        private val records: Section
        private val names: Section
        private val tree: Section

        init {
            val fileSize = file.size()
            val footerOffset = fileSize - FOOTER_SIZE
            require(footerOffset >= 0)
            val footer = file.bytes(footerOffset, FOOTER_SIZE)
            require(footer.getInt(140) == 0x169f52d6 && footer.getInt(136) == 0x61bf3a01)
            require(footer.getLong(128) == fileSize)
            fun section(): Section {
                val offset = footer.long
                val size = footer.long
                require(offset >= 0 && size >= 0 && offset <= footerOffset - size)
                return Section(offset, size)
            }
            data = section()
            records = section()
            names = section()
            tree = section()
            require(tree.size % ENTRY_SIZE == 0L && records.size % RECORD_SIZE == 0L)
        }

        fun bootSound(): ByteArray? {
            val root = node(file.bytes(tree.position(0, ENTRY_SIZE), ENTRY_SIZE))
            if (root.file) return null
            val children = children(root)
            val titles = children.filter { !it.file }.mapNotNull { entry ->
                val (type, id, version) = titleFolder.matchEntire(entry.name)?.destructured ?: return@mapNotNull null
                Title(entry, type.lowercase(), id.lowercase(), version.toIntOrNull() ?: return@mapNotNull null)
            }
            val base = titles.firstOrNull { it.type != "0005000e" && it.type != "0005000c" }
            if (base != null) {
                val candidates = titles.filter { it.id == base.id && (it.type == base.type || it.type == "0005000e") }
                    .sortedWith(compareByDescending<Title> { it.type == "0005000e" }.thenByDescending { it.version })
                for (title in candidates) {
                    findSound(children(title.node))?.let { return readFile(it) }
                }
            }
            return findSound(children)?.let(::readFile)
        }

        private fun findSound(titleChildren: List<Node>): Node? {
            val meta = titleChildren.firstOrNull { !it.file && it.name.equals("meta", true) } ?: return null
            return children(meta).firstOrNull { it.file && it.name.equals("bootSound.btsnd", true) }
        }

        private fun children(parent: Node): List<Node> {
            // Only the root, title and meta directories are visited; content may contain millions of files.
            require(!parent.file && parent.size <= 4096)
            val count = parent.size.toInt()
            val size = count * ENTRY_SIZE
            val entries = file.bytes(tree.position(parent.offset * ENTRY_SIZE, size), size)
            return List(count) { node(entries) }
        }

        private fun node(entry: ByteBuffer): Node {
            val tag = entry.int
            val lowOffset = entry.int.toLong() and 0xffffffffL
            val lowSize = entry.int.toLong() and 0xffffffffL
            val high = entry.int
            val nameOffset = tag and Int.MAX_VALUE
            val name = if (nameOffset == Int.MAX_VALUE) "" else name(nameOffset.toLong())
            if (tag >= 0) return Node(name, false, lowOffset, lowSize)
            val offset = ((high.toLong() and 0xffff) shl 32) or lowOffset
            val size = ((high ushr 16).toLong() shl 32) or lowSize
            return Node(name, true, offset, size)
        }

        private fun name(offset: Long): String {
            // Every name used for lookup here fits in the one-byte ZArchive length prefix.
            val count = minOf(64L, names.size - offset).toInt()
            require(count > 0)
            val buffer = file.bytes(names.position(offset, count), count)
            val length = buffer.get().toInt() and 0xff
            if (length >= count) return ""
            return String(buffer.array(), 1, length, Charsets.US_ASCII)
        }

        private fun readFile(node: Node): ByteArray? {
            if (node.size !in 1L..WiiUJingle.MAX_BOOT_SOUND_BYTES.toLong()) return null
            val output = ByteArray(node.size.toInt())
            val decoded = ByteArray(BLOCK_SIZE)
            var written = 0
            while (written < output.size) {
                val position = node.offset + written
                val block = position / BLOCK_SIZE
                val record = file.bytes(records.position(block / BLOCKS_PER_RECORD * RECORD_SIZE, RECORD_SIZE), RECORD_SIZE)
                var encodedOffset = record.long
                require(encodedOffset in 0..data.size)
                fun blockSize() = (record.short.toInt() and 0xffff) + 1
                repeat((block % BLOCKS_PER_RECORD).toInt()) { encodedOffset += blockSize() }
                val encodedSize = blockSize()
                val encoded = file.bytes(data.position(encodedOffset, encodedSize), encodedSize).array()
                val source = if (encodedSize == BLOCK_SIZE) encoded else {
                    require(ZstdDecoder.decompress(encoded, decoded))
                    decoded
                }
                val start = (position % BLOCK_SIZE).toInt()
                val count = minOf(output.size - written, BLOCK_SIZE - start)
                source.copyInto(output, written, start, start + count)
                written += count
            }
            return output
        }
    }
}
