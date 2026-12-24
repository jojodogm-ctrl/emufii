package eu.emufii.app.gameart

/** The file system of a DS cartridge: every file of the game, found by path and read straight from the ROM. */
internal class NitroFs private constructor(private val rom: RomBytes, val files: List<Entry>) {
    /** [index] is the file's number in the allocation table; a file the name table leaves out has it for [path]. */
    data class Entry(val path: String, val index: Int, val offset: Long, val size: Long)

    private val byPath by lazy { files.asReversed().associateBy { it.path } }

    fun find(path: String): Entry? = byPath[path]

    /** The whole file, or null when it is larger than [limit] or the ROM ends before it does. */
    fun read(file: Entry, limit: Int = MAX_FILE): ByteArray? {
        if (file.size < 0 || file.size > limit) return null
        if (file.size == 0L) return ByteArray(0)
        return rom.read(file.offset, file.size.toInt()).takeIf { it.size.toLong() == file.size }
    }

    companion object {
        const val MAX_FILE = 8 * 1024 * 1024
        const val MAX_FILES = 20_000
        const val MAX_NAME_TABLE = 2 * 1024 * 1024

        /** Null when the header's allocation table is not inside the ROM; a damaged name table only costs the names. */
        fun open(rom: RomBytes): NitroFs? {
            val header = rom.read(0, 0x50)
            if (header.size < 0x50) return null
            val allocation = table(rom, header.u32(0x48), header.u32(0x4C), MAX_FILES * 8) ?: return null
            val count = allocation.size / 8
            val names = table(rom, header.u32(0x40), header.u32(0x44), MAX_NAME_TABLE) ?: ByteArray(0)
            val paths = NitroNames.paths(names, count)
            val files = ArrayList<Entry>(count)
            for (index in 0 until count) {
                val start = allocation.u32(index * 8)
                val end = allocation.u32(index * 8 + 4)
                // Zero in both marks a slot the game does not use.
                if (end == 0L || start > end || end > rom.size) continue
                files += Entry(paths[index] ?: index.toString(), index, start, end - start)
            }
            return NitroFs(rom, files)
        }

        private fun table(rom: RomBytes, offset: Long, size: Long, limit: Int): ByteArray? {
            if (offset > rom.size || size > rom.size - offset) return null
            val length = minOf(size, limit.toLong()).toInt()
            return rom.read(offset, length).takeIf { it.size == length }
        }
    }
}
