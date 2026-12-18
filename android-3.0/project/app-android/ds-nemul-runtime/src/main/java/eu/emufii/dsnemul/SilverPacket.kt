package eu.emufii.dsnemul

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object SilverPacket {
    const val REGISTER = 1
    const val INPUT = 2
    const val REQUEST = 3
    const val VOTE = 4
    const val PAUSE = 5
    const val HALTED = 6
    const val READY = 7
    const val RUNNING = 8
    const val LEAVE = 9
    const val MARGINS = 10
    const val PREPARED = 11
    const val APPLIED = 12

    const val RUN = 32
    const val FREEZE = 33
    const val ALIGN = 34
    const val AGREED = 35
    const val END = 36
    const val PROPOSE = 37
    const val COMMIT = 38
    const val CANCEL = 39

    const val TIMEOUT = 1
    const val DRIFT = 2
    const val HISTORY = 3
    const val LEFT = 4
    const val ENGINE = 5
    const val LIMIT = 6
    const val CONFLICT = 7
    const val RESTART = 8

    const val PERIOD = 120
    const val LAST_FRAME = 2_000_000
    const val BINS = 29
    const val HEADER = 12
    const val MAX_BYTES = HEADER + 8 + BINS
    private const val MAGIC = 0xf2

    fun message(seat: Int, kind: Int, detail: Int = 0, id: Int = 0, frame: Int = 0, extra: Int = 0): ByteBuffer =
        ByteBuffer.allocate(HEADER + extra).order(ByteOrder.BIG_ENDIAN)
            .put(MAGIC.toByte()).put(seat.toByte()).put(kind.toByte()).put(detail.toByte())
            .putInt(id).putInt(frame)

    fun command(keys: Int, x: Int, y: Int, down: Boolean, mic: Int): Long {
        require(keys in 0..4095 && mic in 0..255)
        require(!down || x in 0..255 && y in 0..191)
        val stylus = if (down) (1 shl 28) or (x shl 12) or (y shl 20) else 0
        return (keys or stylus).toLong() or (mic.toLong() shl 29)
    }

    fun readCommand(data: ByteBuffer): Long =
        ((data.get().toLong() and 255) shl 32) or (data.int.toLong() and 0xffffffffL)

    fun writeCommand(data: ByteBuffer, value: Long) {
        data.put((value ushr 32).toByte()).putInt(value.toInt())
    }

    fun validCommand(value: Long): Boolean {
        if (value ushr 37 != 0L) return false
        val xy = value.toInt() ushr 12 and 65535
        return if ((value.toInt() and (1 shl 28)) != 0) xy ushr 8 < 192 else xy == 0
    }

    fun accepts(data: ByteArray, sender: Int, players: Int): Boolean {
        if (data.size !in HEADER..MAX_BYTES || players !in 2..4 || sender !in 0..players) return false
        val b = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
        if (b.get() != MAGIC.toByte() || b.get().toInt() != sender) return false
        val kind = b.get().toInt()
        val detail = b.get().toInt() and 255
        val id = b.int
        val frame = b.int
        if (id !in 0..LAST_FRAME || frame !in 0..LAST_FRAME || (sender == 0) != (kind >= RUN)) return false
        val plain = data.size == HEADER
        return when (kind) {
            REGISTER -> plain && detail == 0 && id == 0 && frame == 0
            INPUT -> id == 0 && detail in 1..3 && frame in 1..(LAST_FRAME + 1 - detail) &&
                b.remaining() == 5 * detail && (1..detail).all { validCommand(readCommand(b)) }
            REQUEST -> plain && id == 0 && frame > 0 && detail in 1..players && detail != sender
            VOTE -> b.remaining() == 16 && detail == 0 && id == 0 && frame > 0 && frame % PERIOD == 0
            PAUSE -> plain && detail in 0..players
            FREEZE -> plain && id > 0 && frame == 0 && detail in 0..players
            HALTED, ALIGN -> plain && id > 0 && detail == 0
            READY -> b.remaining() == 16 && detail == 0 && (id > 0 || frame == 0)
            RUNNING, RUN -> plain && detail == 0 && (id > 0 || frame == 0)
            AGREED -> plain && detail == 0 && id == 0 && frame > 0 && frame % PERIOD == 0
            LEAVE, END -> plain && detail in TIMEOUT..RESTART && id == 0
            MARGINS -> data.size == MAX_BYTES && detail in 1..players && detail != sender &&
                b.int in 1..LAST_FRAME && (16..19).all { (data[it].toInt() and 255) <= 64 } &&
                (20 until MAX_BYTES).sumOf { data[it].toInt() and 255 } <= 64
            PREPARED, APPLIED, PROPOSE, COMMIT, CANCEL -> plain && id > 0 && frame > 0 && detail in 2..8
            else -> false
        }
    }
}
