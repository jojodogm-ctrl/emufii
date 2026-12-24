package eu.emufii.app.gameart

/** The name table shared by the cartridge file system and NARC archives: directories of names, files numbered in order. */
internal object NitroNames {
    private const val MAX_DIRECTORIES = 4096

    /** What a table within the format's limits holds at most: 61440 files and the directories. */
    private const val MAX_ENTRIES = 65536

    const val MAX_PATH = 512

    /** The path of each file number below [files], null where the table names none. */
    fun paths(table: ByteArray, files: Int): Array<String?> {
        val paths = arrayOfNulls<String>(files)
        if (table.size < 8) return paths
        // The root's entry holds the number of directories where the others hold their parent.
        val directories = minOf(table.u16(6), MAX_DIRECTORIES, table.size / 8)
        if (directories == 0) return paths
        val visited = BooleanArray(directories)
        val pending = ArrayDeque<Pair<Int, String>>()
        visited[0] = true
        pending += 0 to ""
        var budget = MAX_ENTRIES
        while (pending.isNotEmpty()) {
            val (directory, prefix) = pending.removeFirst()
            var at = table.u32(directory * 8)
            var file = table.u16(directory * 8 + 4)
            while (at < table.size && budget-- > 0) {
                val head = table.u8(at.toInt())
                val length = head and 0x7F
                val folder = head > 0x80
                if (length == 0) break
                val next = at + 1 + length + if (folder) 2 else 0
                if (next > table.size) break
                val fits = prefix.length + length <= MAX_PATH
                val name = String(table, at.toInt() + 1, length, Charsets.ISO_8859_1)
                if (folder) {
                    val id = table.u16(at.toInt() + 1 + length)
                    val child = id and 0xFFF
                    if (id >= 0xF000 && child < directories && !visited[child] && fits) {
                        visited[child] = true
                        pending += child to "$prefix$name/"
                    }
                } else {
                    if (file < files && paths[file] == null && fits) paths[file] = prefix + name
                    file++
                }
                at = next
            }
        }
        return paths
    }
}
