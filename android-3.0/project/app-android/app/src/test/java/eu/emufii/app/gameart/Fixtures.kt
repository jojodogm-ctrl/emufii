package eu.emufii.app.gameart

import java.io.ByteArrayOutputStream

/** Little-endian bytes, appended one field after the other. */
internal class Writer {
    private val out = ByteArrayOutputStream()

    val size: Int get() = out.size()

    fun u8(value: Int) = apply { out.write(value and 0xFF) }
    fun u16(value: Int) = u8(value).u8(value shr 8)
    fun u32(value: Int) = u16(value).u16(value ushr 16)
    fun text(value: String) = bytes(value.toByteArray(Charsets.ISO_8859_1))
    fun bytes(value: ByteArray) = apply { out.write(value, 0, value.size) }
    fun align(to: Int, fill: Int = 0) = apply { while (size % to != 0) u8(fill) }
    fun toByteArray(): ByteArray = out.toByteArray()
}

internal fun put16(bytes: ByteArray, at: Int, value: Int) {
    bytes[at] = value.toByte()
    bytes[at + 1] = (value shr 8).toByte()
}

internal fun put32(bytes: ByteArray, at: Int, value: Int) {
    put16(bytes, at, value)
    put16(bytes, at + 2, value ushr 16)
}

/** The name table of [paths], and the paths in the order of the numbers it gives them, counted from [first]. */
internal fun nameTable(paths: List<String>, first: Int = 0): Pair<ByteArray, List<String>> {
    class Folder(val parent: Int) {
        val files = ArrayList<Pair<String, String>>()
        val folders = LinkedHashMap<String, Int>()
    }

    val folders = arrayListOf(Folder(0))
    for (path in paths) {
        val parts = path.split('/')
        var at = 0
        for (part in parts.dropLast(1)) {
            val parent = at
            at = folders[parent].folders.getOrPut(part) {
                folders += Folder(parent)
                folders.lastIndex
            }
        }
        folders[at].files += parts.last() to path
    }
    val lists = folders.map { folder ->
        val list = Writer()
        for ((name, _) in folder.files) list.u8(name.length).text(name)
        for ((name, id) in folder.folders) list.u8(0x80 or name.length).text(name).u16(0xF000 or id)
        list.u8(0).toByteArray()
    }
    val table = Writer()
    var offset = folders.size * 8
    var number = first
    folders.forEachIndexed { index, folder ->
        table.u32(offset).u16(number).u16(if (index == 0) folders.size else 0xF000 or folder.parent)
        offset += lists[index].size
        number += folder.files.size
    }
    lists.forEach { table.bytes(it) }
    return table.toByteArray() to folders.flatMap { folder -> folder.files.map { it.second } }
}

/** A cartridge image holding [files] by path, after [unnamed] files that only have a number. */
internal fun rom(files: List<Pair<String, ByteArray>>, unnamed: List<ByteArray> = emptyList()): ByteArray {
    val (names, order) = nameTable(files.map { it.first }, unnamed.size)
    val contents = unnamed + order.map { path -> files.first { it.first == path }.second }
    val out = Writer().bytes(ByteArray(0x200)).bytes(names).align(4, 0xFF)
    val allocation = out.size
    var at = allocation + contents.size * 8
    for (content in contents) {
        out.u32(at).u32(at + content.size)
        at += content.size
    }
    contents.forEach { out.bytes(it) }
    return out.toByteArray().also {
        put32(it, 0x40, 0x200)
        put32(it, 0x44, names.size)
        put32(it, 0x48, allocation)
        put32(it, 0x4C, contents.size * 8)
    }
}

/** An archive of [files]; without names when [named] is false, in the order given. */
internal fun narc(files: List<Pair<String, ByteArray>>, named: Boolean = true): ByteArray {
    val (names, order) = if (named) {
        nameTable(files.map { it.first })
    } else {
        Writer().u32(4).u16(0).u16(1).toByteArray() to files.map { it.first }
    }
    val nameBlock = Writer().bytes(names).align(4, 0xFF).toByteArray()
    val data = Writer()
    val allocation = Writer().u16(order.size).u16(0)
    for (path in order) {
        val content = files.first { it.first == path }.second
        allocation.u32(data.size).u32(data.size + content.size)
        data.bytes(content).align(4, 0xFF)
    }
    val out = Writer().text("NARC").u16(0xFFFE).u16(0x0100).u32(0).u16(0x10).u16(3)
        .text("BTAF").u32(8 + allocation.size).bytes(allocation.toByteArray())
        .text("BTNF").u32(8 + nameBlock.size).bytes(nameBlock)
        .text("GMIF").u32(8 + data.size).bytes(data.toByteArray())
    return out.toByteArray().also { put32(it, 8, it.size) }
}

/** [data] as an LZ stream made of literal bytes only. */
internal fun lzStored(data: ByteArray, type: Int = 0x10): ByteArray {
    val out = Writer().u32(type or (data.size shl 8))
    data.asList().chunked(8).forEach { out.u8(0).bytes(it.toByteArray()) }
    return out.toByteArray()
}

/** Tile after tile, the pixel values of a [width] x [height] picture given by [value]. */
internal fun tileBytes(width: Int, height: Int, bits: Int, value: (x: Int, y: Int) -> Int): ByteArray {
    val out = Writer()
    for (tileY in 0 until height / 8) {
        for (tileX in 0 until width / 8) {
            for (y in tileY * 8 until tileY * 8 + 8) row(out, tileX * 8, y, bits, value)
        }
    }
    return out.toByteArray()
}

/** The same picture stored as one bitmap, row after row. */
internal fun bitmapBytes(width: Int, height: Int, bits: Int, value: (x: Int, y: Int) -> Int): ByteArray {
    val out = Writer()
    for (y in 0 until height) for (x in 0 until width step 8) row(out, x, y, bits, value)
    return out.toByteArray()
}

private fun row(out: Writer, left: Int, y: Int, bits: Int, value: (x: Int, y: Int) -> Int) {
    if (bits == 8) {
        for (x in left until left + 8) out.u8(value(x, y))
    } else {
        for (x in left until left + 8 step 2) out.u8(value(x, y) or (value(x + 1, y) shl 4))
    }
}

internal fun nitro(magic: String, sections: List<Pair<String, ByteArray>>): ByteArray {
    val out = Writer().text(magic).u16(0xFEFF).u16(0x0100).u32(0).u16(0x10).u16(sections.size)
    for ((tag, body) in sections) out.text(tag).u32(8 + body.size).bytes(body)
    return out.toByteArray().also { put32(it, 8, it.size) }
}

internal fun ncgr(data: ByteArray, bits: Int, widthTiles: Int = 0xFFFF, heightTiles: Int = 0xFFFF, flags: Int = 0): ByteArray =
    nitro(
        "RGCN",
        listOf(
            "RAHC" to Writer().u16(heightTiles).u16(widthTiles).u32(if (bits == 8) 4 else 3)
                .u32(if (widthTiles == 0xFFFF) 0x10 else 0).u32(flags).u32(data.size).u32(0x18).bytes(data).toByteArray(),
        ),
    )

/** [colors] are 15-bit values; [numbers] adds the section that says which palettes the file kept. */
internal fun nclr(colors: List<Int>, bits: Int = 4, numbers: List<Int>? = null): ByteArray {
    val palette = Writer().u32(if (bits == 8) 4 else 3).u32(0).u32(colors.size * 2).u32(0x10)
    colors.forEach { palette.u16(it) }
    val sections = arrayListOf("TTLP" to palette.toByteArray())
    if (numbers != null) {
        val map = Writer().u16(numbers.size).u16(0xBEEF).u32(8)
        numbers.forEach { map.u16(it) }
        sections += "PMCP" to map.toByteArray()
    }
    return nitro("RLCN", sections)
}

/** One sprite of a cell; [flags] goes into the first attribute word as it is. */
internal class Obj(
    val x: Int,
    val y: Int,
    val shape: Int,
    val size: Int,
    val tile: Int,
    val palette: Int = 0,
    val flipX: Boolean = false,
    val flipY: Boolean = false,
    val priority: Int = 0,
    val flags: Int = 0,
)

internal fun ncer(cells: List<List<Obj>>, mapping: Int = 0, bounds: Boolean = false, transfer: Int = 0): ByteArray {
    val records = Writer()
    val objects = Writer()
    for (cell in cells) {
        records.u16(cell.size).u16(0).u32(objects.size)
        if (bounds) records.u16(0).u16(0).u16(0).u16(0)
        for (obj in cell) {
            objects.u16((obj.y and 0xFF) or obj.flags or (obj.shape shl 14))
            objects.u16((obj.x and 0x1FF) or (if (obj.flipX) 0x1000 else 0) or (if (obj.flipY) 0x2000 else 0) or (obj.size shl 14))
            objects.u16(obj.tile or (obj.priority shl 10) or (obj.palette shl 12))
        }
    }
    val bank = Writer().u16(cells.size).u16(if (bounds) 1 else 0).u32(0x18).u32(mapping).u32(transfer).u32(0).u32(0)
        .bytes(records.toByteArray()).bytes(objects.toByteArray())
    return nitro("RECN", listOf("KBEC" to bank.toByteArray()))
}

/** 15-bit colour to ARGB, the way the hardware widens five bits to eight. */
internal fun argb(color: Int): Int {
    fun channel(shift: Int) = (color shr shift and 31).let { (it shl 3) or (it shr 2) }
    return (255 shl 24) or (channel(0) shl 16) or (channel(5) shl 8) or channel(10)
}
