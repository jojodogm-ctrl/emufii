package eu.emufii.app.gameart

/** A NARC archive held in memory: the files a game packs together, plain or LZ-packed as a `.carc` is. */
internal class Narc private constructor(private val data: ByteArray, private val base: Int, val files: List<Entry>) {
    /** [offset] counts from the start of the archive's file data; a file without a name has its [index] for [path]. */
    data class Entry(val path: String, val index: Int, val offset: Int, val size: Int)

    /** The bytes the archive takes in memory once unpacked. */
    val size: Int get() = data.size

    private val byPath by lazy { files.asReversed().associateBy { it.path } }

    fun find(path: String): Entry? = byPath[path]

    fun read(file: Entry, limit: Int = NitroFs.MAX_FILE): ByteArray? {
        if (file.offset < 0 || file.size < 0 || file.size > limit || file.offset > data.size - base - file.size) return null
        return data.copyOfRange(base + file.offset, base + file.offset + file.size)
    }

    private class Block(val start: Int, val end: Int)

    companion object {
        const val MAX_FILES = 4096

        fun open(bytes: ByteArray): Narc? {
            val data = if (bytes.hasTag(0, "NARC")) bytes else NitroLz.unpack(bytes)?.takeIf { it.hasTag(0, "NARC") } ?: return null
            val allocation = block(data, 0x10, "BTAF") ?: return null
            val names = block(data, allocation.end, "BTNF") ?: return null
            // The file data runs to the end of the archive whatever its own length field says.
            if (names.end > data.size - 8 || !data.hasTag(names.end, "GMIF")) return null
            val base = names.end + 8
            if (allocation.end - allocation.start < 4) return null
            val count = minOf(data.u16(allocation.start), (allocation.end - allocation.start - 4) / 8, MAX_FILES)
            val paths = NitroNames.paths(data.copyOfRange(names.start, names.end), count)
            val files = ArrayList<Entry>(count)
            for (index in 0 until count) {
                val start = data.u32(allocation.start + 4 + index * 8)
                val end = data.u32(allocation.start + 8 + index * 8)
                if (start > end || end > data.size - base) continue
                files += Entry(paths[index] ?: index.toString(), index, start.toInt(), (end - start).toInt())
            }
            return Narc(data, base, files)
        }

        /** The inside of the block at [at]: past its tag and its length, which counts both. */
        private fun block(data: ByteArray, at: Int, tag: String): Block? {
            if (at > data.size - 8 || !data.hasTag(at, tag)) return null
            val size = data.u32(at + 4)
            if (size < 8 || size > data.size - at) return null
            return Block(at + 8, at + size.toInt())
        }
    }
}
