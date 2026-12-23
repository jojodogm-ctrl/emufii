package eu.emufii.app.retro

import java.io.Closeable

internal interface LinkPair : Closeable {
    fun step(p1: Int, p2: Int, first: ByteArray, second: ByteArray): Int
    fun battery(player: Int): ByteArray?
}

internal object LinkMachine {
    init { System.loadLibrary("emufii_retro") }

    @JvmStatic private external fun open(
        directory: String, advance: Boolean, wireless: Boolean, first: ByteArray, second: ByteArray?,
        battery1: ByteArray?, battery2: ByteArray?, firmware: ByteArray?,
    ): Long

    @JvmStatic private external fun step(handle: Long, p1: Int, p2: Int, first: ByteArray, second: ByteArray): Int
    @JvmStatic private external fun battery(handle: Long, player: Int): ByteArray?
    @JvmStatic private external fun close(handle: Long)

    fun start(
        directory: String, advance: Boolean, wireless: Boolean, first: ByteArray, second: ByteArray?,
        battery1: ByteArray?, battery2: ByteArray?, firmware: ByteArray?,
    ): LinkPair {
        val handle = open(directory, advance, wireless, first, second, battery1, battery2, firmware)
        check(handle != 0L)
        return object : LinkPair {
            private var active = true

            override fun step(p1: Int, p2: Int, first: ByteArray, second: ByteArray): Int {
                check(active)
                return LinkMachine.step(handle, p1, p2, first, second)
            }

            override fun battery(player: Int): ByteArray? {
                check(active)
                return LinkMachine.battery(handle, player)
            }

            override fun close() {
                if (active) LinkMachine.close(handle)
                active = false
            }
        }
    }
}
