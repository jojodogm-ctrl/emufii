package eu.emufii.app.gameart

/** One tagged section of a 2D graphics file. Offsets count from [start], past the tag and the length; [size] bytes follow. */
internal class NitroSection(val data: ByteArray, val start: Int, val size: Int) {
    fun u16(at: Int): Int = data.u16(start + at)
    fun u32(at: Int): Long = data.u32(start + at)
}

/** The container of the 2D graphics files: a 16-byte header, then sections that each open with a tag and a length. */
internal object NitroSections {
    private const val MAX_SECTIONS = 8

    /** The sections of a file that opens with [magic], unpacked first when the game stores it LZ-packed. */
    fun read(file: ByteArray, magic: String): Map<String, NitroSection>? {
        val data = if (file.hasTag(0, magic)) file else NitroLz.unpack(file)?.takeIf { it.hasTag(0, magic) } ?: return null
        if (data.size < 0x10) return null
        val sections = HashMap<String, NitroSection>()
        var at = data.u16(0x0C)
        repeat(minOf(data.u16(0x0E), MAX_SECTIONS)) {
            if (at < 0x10 || at > data.size - 8) return sections
            val size = data.u32(at + 4)
            if (size < 8 || size > data.size - at) return sections
            sections.getOrPut(String(data, at, 4, Charsets.ISO_8859_1)) { NitroSection(data, at + 8, size.toInt() - 8) }
            at += size.toInt()
        }
        return sections
    }
}
