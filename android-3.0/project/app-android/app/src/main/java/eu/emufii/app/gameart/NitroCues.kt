package eu.emufii.app.gameart

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class SoundClip(val name: String, val offset: Long, val length: Int)
internal data class CellStep(val index: Int, val ticks: Int)

internal fun cellTracks(file: ByteArray): List<List<CellStep>> {
    val section = NitroSections.read(file, "RNAN")?.get("KNBA") ?: return emptyList()
    if (section.size < 16) return emptyList()
    val tracks = section.u32(4)
    val frames = section.u32(8)
    val values = section.u32(12)
    return List(section.u16(0).coerceAtMost(512)) { index ->
        val start = tracks + index * 16
        if (start + 16 > section.size) return@List emptyList()
        val at = start.toInt()
        val count = section.u16(at)
        if (count !in 2..64 || section.u32(at + 4) != 0x10000L) return@List emptyList()
        val first = frames + section.u32(at + 12)
        if (first + count * 8 > section.size) return@List emptyList()
        val steps = ArrayList<CellStep>()
        for (frame in 0 until count) {
            val pos = first.toInt() + frame * 8
            val offset = values + section.u32(pos)
            val ticks = section.u16(pos + 4)
            if (offset + 2 > section.size || ticks !in 1..3600) return@List emptyList()
            steps.add(CellStep(section.u16(offset.toInt()), ticks))
        }
        steps
    }
}

internal fun soundClips(rom: RomBytes): List<SoundClip> {
    val files = NitroFs.open(rom)?.files ?: return emptyList()
    val clips = mutableListOf<SoundClip>()
    for (file in files.filter { it.path.endsWith(".sdat", true) }.take(8)) {
        val data = rom.read(file.offset, minOf(file.size, 32L * 1024 * 1024).toInt())
        if (!data.hasTag(0, "SDAT") || data.size < 48) continue
        fun pointer(at: Int): Int = if (at in 0..data.size - 4) data.u32(at).toInt().takeIf { it in 1 until data.size } ?: 0 else 0
        val symbols = pointer(16)
        val info = pointer(24)
        val fat = pointer(32)
        if (!data.hasTag(symbols, "SYMB") || !data.hasTag(info, "INFO") || !data.hasTag(fat, "FAT ")) continue
        val names = symbols + pointer(symbols + 20)
        val banks = info + pointer(info + 20)
        val count = minOf(pointer(names), pointer(banks), 1024)
        for (index in 0 until count) {
            val name = symbols + pointer(names + 4 + index * 4)
            val record = info + pointer(banks + 4 + index * 4)
            if (name !in 1 until data.size || record !in 1 until data.size - 1) continue
            val end = (name until minOf(name + 96, data.size)).firstOrNull { data[it] == 0.toByte() } ?: continue
            val label = String(data, name, end - name, Charsets.US_ASCII)
            val parts = label.uppercase().split('_')
            if ("SE" !in parts || "BGM" in parts) continue
            val allocation = fat + 12 + data.u16(record) * 16
            val archive = pointer(allocation)
            val limit = archive + pointer(allocation + 4)
            if (!data.hasTag(archive, "SWAR") || limit > data.size || limit < archive + 60) continue
            val samples = pointer(archive + 56)
            if (samples !in 1..2048 || archive + 60 + samples * 4 > limit) continue
            for (i in 0 until samples) {
                val at = archive + 60 + i * 4
                val start = archive + pointer(at)
                val stop = if (i + 1 == samples) limit else archive + pointer(at + 4)
                if (start < archive + 60 + samples * 4 || stop > limit || stop - start !in 13..524288) continue
                clips.add(SoundClip("$label · ${i + 1}", file.offset + start, stop - start))
                if (clips.size >= 4096) return clips
            }
        }
    }
    return clips.sortedByDescending { "_MENU_" in it.name }
}

private val steps = intArrayOf(
    7,8,9,10,11,12,13,14,16,17,19,21,23,25,28,31,34,37,41,45,50,55,60,66,73,80,88,97,107,118,
    130,143,157,173,190,209,230,253,279,307,337,371,408,449,494,544,598,658,724,796,876,963,
    1060,1166,1282,1411,1552,1707,1878,2066,2272,2499,2749,3024,3327,3660,4026,4428,4871,
    5358,5894,6484,7132,7845,8630,9493,10442,11487,12635,13899,15289,16818,18500,20350,22385,
    24623,27086,29794,32767,
)
private val changes = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8)

internal fun waveFile(sample: ByteArray): ByteArray? {
    if (sample.size !in 13..524288) return null
    val rate = sample.u16(2)
    val bytes = (sample.u16(6) + sample.u32(8)) * 4
    if (rate !in 4000..48000 || bytes !in 1L..sample.size - 12L) return null
    val size = bytes.toInt()
    val length = when (sample.u8(0)) {
        0 -> size * 2
        1 -> size
        2 -> (size - 4) * 4 + 2
        else -> return null
    }
    if (length !in 2..rate * 2 * 10) return null
    val out = ByteBuffer.allocate(44 + length).order(ByteOrder.LITTLE_ENDIAN)
    out.put("RIFF".toByteArray()).putInt(36 + length).put("WAVEfmt ".toByteArray()).putInt(16)
    out.putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
    out.put("data".toByteArray()).putInt(length)
    when (sample.u8(0)) {
        0 -> for (i in 12 until 12 + size) out.putShort((sample[i].toInt() shl 8).toShort())
        1 -> out.put(sample, 12, size)
        2 -> {
            var value = sample.u16(12).toShort().toInt()
            var index = sample.u8(14) and 127
            if (index > 88) return null
            out.putShort(value.toShort())
            for (i in 0 until (size - 4) * 2) {
                val code = (sample.u8(16 + i / 2) shr (i % 2 * 4)) and 15
                val step = steps[index]
                var delta = step shr 3
                if (code and 4 != 0) delta += step
                if (code and 2 != 0) delta += step shr 1
                if (code and 1 != 0) delta += step shr 2
                value = (value + if (code < 8) delta else -delta).coerceIn(-32768, 32767)
                index = (index + changes[code and 7]).coerceIn(0, 88)
                out.putShort(value.toShort())
            }
        }
    }
    return out.array()
}
