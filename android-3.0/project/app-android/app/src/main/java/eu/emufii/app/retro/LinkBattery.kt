package eu.emufii.app.retro

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal class LinkBattery private constructor(
    val format: LinkSave,
    val ram: ByteArray,
    private val clock: ByteArray,
    private val original: Party,
) {
    private data class Party(val trainer: Int, val members: List<Long>, val counter: Int = 0)

    fun clear() {
        ram.fill(0)
        clock.fill(0)
    }

    private fun result(updated: ByteArray): Party? {
        val party = identify(format, updated, final = true) ?: return null
        if (party.trainer != original.trainer || party.members.size != original.members.size) return null
        if (format.generation == 3 && party.counter == original.counter) return null
        return party.takeIf { it.members.sorted() != original.members.sorted() }
    }

    fun exchangedWith(other: LinkBattery, updated: ByteArray, theirs: ByteArray): Boolean {
        val a = result(updated) ?: return false
        val b = other.result(theirs) ?: return false
        return (a.members + b.members).sorted() == (original.members + other.original.members).sorted()
    }

    fun export(updated: ByteArray): ByteArray? = result(updated)?.let { updated + clock }

    companion object {
        fun read(format: LinkSave, input: InputStream): LinkBattery? {
            val data = ByteArray(format.bytes + 49)
            var size = 0
            while (size < data.size) {
                val n = input.read(data, size, data.size - size)
                if (n < 0) break
                if (n == 0) return null
                size += n
            }
            val extra = size - format.bytes
            val validSize = when (format) {
                LinkSave.GS, LinkSave.CRYSTAL -> extra == 0 || extra == 44 || extra == 48
                LinkSave.RS, LinkSave.EMERALD -> extra == 0 || extra == 16
                else -> extra == 0
            }
            if (!validSize) return null
            val ram = data.copyOf(format.bytes)
            val party = identify(format, ram) ?: return null
            return LinkBattery(format, ram, data.copyOfRange(format.bytes, size), party)
        }

        private fun identify(format: LinkSave, ram: ByteArray, final: Boolean = false): Party? {
            if (ram.size != format.bytes) return null
            val data = ByteBuffer.wrap(ram).order(ByteOrder.LITTLE_ENDIAN)
            fun byte(i: Int) = ram[i].toInt() and 255
            fun id(i: Int) = byte(i) * 256 + byte(i + 1)
            // The original trainer and IVs stay with the creature through trades and evolution.
            fun party(offset: Int, stride: Int, ot: Int, iv: Int) = List(byte(offset)) {
                val record = offset + 8 + stride * it
                (id(record + ot).toLong() shl 16) or id(record + iv).toLong()
            }
            return when (format) {
                LinkSave.RBY -> {
                    if (byte(0x2f2c) !in 1..6 || (0x2598..0x259f).none { byte(it) == 0x50 }) return null
                    val sum = (0x2598..0x3523).sumOf(::byte)
                    if (sum and 255 != 255) return null
                    Party(id(0x2605), party(0x2f2c, 44, 12, 27))
                }
                LinkSave.GS, LinkSave.CRYSTAL -> {
                    val crystal = format == LinkSave.CRYSTAL
                    val offset = if (crystal) 0x2865 else 0x288a
                    if (byte(offset) !in 1..6) return null
                    val sum = (0x2009..(if (crystal) 0x2b82 else 0x2d68)).sumOf(::byte)
                    val stored = data.getShort(if (crystal) 0x2d0d else 0x2d69)
                    if (sum.toShort() != stored) return null
                    Party(id(0x2009), party(offset, 48, 6, 21))
                }
                else -> {
                    val a = advanceSlot(format, data, 0)
                    val b = advanceSlot(format, data, 0xe000)
                    if (a == null || b == null) return if (final) null else a ?: b
                    if (b.counter - a.counter > 0) b else a
                }
            }
        }

        private fun advanceSlot(format: LinkSave, data: ByteBuffer, start: Int): Party? {
            val counter = data.getInt(start + 0xffc)
            var found = 0
            var trainer = 0
            var members = emptyList<Long>()
            for (sector in 0 until 14) {
                val base = start + sector * 4096
                val id = data.getShort(base + 0xff4).toInt()
                if (id !in 0..13 || found and (1 shl id) != 0 ||
                    data.getInt(base + 0xff8) != 0x08012025 || data.getInt(base + 0xffc) != counter) return null
                found = found or (1 shl id)
                if (id == 0) {
                    trainer = data.getInt(base + 10)
                    val game = data.getInt(base + 0xac)
                    if ((game == 1) != (format == LinkSave.FRLG) || (game == 0) != (format == LinkSave.RS)) return null
                }
                if (id == 1) {
                    val offset = base + if (format == LinkSave.FRLG) 0x34 else 0x234
                    val count = data.get(offset).toInt()
                    if (count !in 1..6) return null
                    members = List(count) { data.getLong(offset + 4 + it * 100) }
                }

                val length = when (id) {
                    0 -> when (format) {
                        LinkSave.RS -> 0x890
                        LinkSave.EMERALD -> 0xf2c
                        else -> 0xf24
                    }
                    4 -> when (format) {
                        LinkSave.RS -> 0xc40
                        LinkSave.EMERALD -> 0xf08
                        else -> 0xee8
                    }
                    13 -> 2000
                    else -> 3968
                }
                var sum = 0
                for (i in 0 until length step 4) sum += data.getInt(base + i)
                if ((sum + (sum ushr 16)).toShort() != data.getShort(base + 0xff6)) return null
            }
            return Party(trainer, members, counter)
        }
    }
}
