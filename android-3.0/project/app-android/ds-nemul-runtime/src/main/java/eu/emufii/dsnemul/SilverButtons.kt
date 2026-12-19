package eu.emufii.dsnemul

internal class SilverButtons {
    private var touch = 0
    private var keys = 0
    private var axes = 0

    @Volatile var mask = 0
        private set

    fun touch(bit: Int, down: Boolean): Boolean {
        touch = if (down) touch or bit else touch and bit.inv()
        return update()
    }

    fun key(bit: Int, down: Boolean): Boolean {
        keys = if (down) keys or bit else keys and bit.inv()
        return update()
    }

    fun axes(value: Int): Boolean {
        axes = value
        return update()
    }

    fun clear() {
        touch = 0
        keys = 0
        axes = 0
        mask = 0
    }

    private fun update(): Boolean {
        val next = touch or keys or axes
        if (next == mask) return false
        mask = next
        return true
    }
}
