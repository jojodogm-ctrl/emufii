package com.mpds.online

import android.os.Parcel
import android.os.SharedMemory
import android.system.ErrnoException
import android.system.OsConstants
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal class MpdsFrameMemory private constructor(
    private val memory: SharedMemory,
    private val mapping: ByteBuffer
) : Closeable {
    private val pixels = mapping.order(ByteOrder.nativeOrder()).asIntBuffer()

    fun writeHandle(reply: Parcel) = memory.writeToParcel(reply, 0)

    fun write(top: IntArray, bottom: IntArray) {
        pixels.position(0)
        pixels.put(top)
        pixels.put(bottom)
    }

    fun read(top: IntArray, bottom: IntArray) {
        pixels.position(0)
        pixels.get(top)
        pixels.get(bottom)
    }

    override fun close() {
        try { SharedMemory.unmap(mapping) } finally { memory.close() }
    }

    companion object {
        private const val BYTES = RoomWire.PIXELS * 2 * Int.SIZE_BYTES

        fun create(): MpdsFrameMemory? = try {
            map(SharedMemory.create("mpds-frame", BYTES), true)
        } catch (_: ErrnoException) { null }

        fun fromParcel(reply: Parcel): MpdsFrameMemory? = try {
            map(SharedMemory.CREATOR.createFromParcel(reply), false)
        } catch (_: ErrnoException) { null }

        private fun map(memory: SharedMemory, producer: Boolean): MpdsFrameMemory? {
            var mapping: ByteBuffer? = null
            var retained = false
            try {
                require(memory.size == BYTES)
                mapping = if (producer) memory.mapReadWrite() else memory.mapReadOnly()
                // The existing writer keeps its mapping. Every subsequently offered FD is read-only.
                if (producer && !memory.setProtect(OsConstants.PROT_READ)) return null
                return MpdsFrameMemory(memory, mapping).also { retained = true }
            } finally {
                if (!retained) {
                    try { mapping?.let(SharedMemory::unmap) } finally { memory.close() }
                }
            }
        }
    }
}
