package eu.emufii.dsnemul

internal class SilverInputs(private val players: Int) {
    class Row(players: Int) {
        var frame = 0
        var sources = 0
        var missing = 0
        var captured = 0L
        var due = 0L
        var revision = -1
        val commands = LongArray(players)
        val arrivals = LongArray(players)

        fun contains(seat: Int) = sources and bit(seat) != 0

        fun put(seat: Int, value: Long, now: Long): Boolean {
            if (contains(seat)) return commands[seat - 1] == value
            commands[seat - 1] = value
            arrivals[seat - 1] = now
            sources = sources or bit(seat)
            return true
        }
    }

    private val slots = Array(RETAIN) { Row(players) }
    private val all = (1 shl players) - 1

    operator fun get(frame: Int): Row {
        val row = slots[frame % RETAIN]
        if (row.frame != frame) {
            check(row.frame < frame)
            row.frame = frame
            row.sources = 0
            row.missing = 0
            row.revision = -1
        }
        return row
    }

    fun retained(frame: Int): Row? = slots[frame % RETAIN].takeIf { it.frame == frame }

    fun complete(frame: Int): Boolean = retained(frame)?.sources == all

    companion object {
        const val RETAIN = 512
        const val AHEAD = 32
        fun bit(seat: Int) = 1 shl (seat - 1)
    }
}
