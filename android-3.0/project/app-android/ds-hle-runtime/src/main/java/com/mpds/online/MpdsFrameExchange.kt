package com.mpds.online

internal class MpdsFrameExchange {
    class Frame {
        val top = IntArray(RoomWire.PIXELS)
        val bottom = IntArray(RoomWire.PIXELS)
    }

    var current: Frame? = null
        private set
    private var generation = -1L

    fun publish(frame: Frame, nextGeneration: Long): Frame {
        val spare = current.takeIf { generation == nextGeneration }
        current = frame
        generation = nextGeneration
        return spare ?: Frame()
    }

    fun clear() {
        current = null
        generation = -1L
    }
}
