package eu.emufii.app.retro

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.Socket
import java.util.concurrent.locks.LockSupport
import java.util.zip.Deflater
import java.util.zip.Inflater

internal interface LinkControls {
    val buttons: Int
    val ready: Boolean
    fun present(frame: ByteArray, samples: Int, peerReady: Boolean)
    fun retry()
}

internal class LinkWire(
    private val room: LinkRoom,
    socket: Socket,
    private val controls: LinkControls,
) {
    private val input = DataInputStream(socket.getInputStream())
    private val output = DataOutputStream(socket.getOutputStream())
    private val pixels = if (room.host.id.startsWith("GBA-")) 240 * 160 * 2 else 160 * 144 * 2
    private val frameSize = pixels + 2048 * 4

    init {
        require(room.mode != LinkMode.WIRELESS)
        socket.tcpNoDelay = true
        socket.soTimeout = 15000
    }

    private fun hello(code: String, host: Boolean) {
        val label = "Emufii/1/$code/${room.id}/"
        output.writeUTF(label + if (host) "1" else "2")
        if (input.readUTF() != label + if (host) "2" else "1") throw IOException("Different Game Link rooms")
    }

    fun host(code: String, own: LinkBattery?, open: (LinkBattery?) -> LinkPair): ByteArray {
        require(room.mode.trade == (own != null) && own?.format == room.host.save)
        hello(code, true)
        val guest = if (room.mode.trade) {
            val kind = requireNotNull(room.guest?.save)
            val bytes = ByteArray(kind.bytes)
            try {
                input.readFully(bytes)
                requireNotNull(LinkBattery.read(kind, bytes.inputStream()))
            } finally {
                bytes.fill(0)
            }
        } else null
        try {
            return open(guest).use { play(it, own, guest) }
        } finally {
            guest?.clear()
        }
    }

    private fun play(pair: LinkPair, own: LinkBattery?, guest: LinkBattery?): ByteArray {
        val first = ByteArray(frameSize)
        val second = ByteArray(frameSize)
        val buffer = ByteArray(frameSize + 4)
        val codec = Deflater(Deflater.BEST_SPEED, true)
        var pending = 0
        var remote = 0
        var due = System.nanoTime()
        fun receive() {
            remote = input.readInt()
            require(remote in 0..(READY or PAD) && (guest != null || remote and READY == 0))
            pending--
        }
        try {
            while (true) {
                while (pending >= WINDOW || (pending > 0 && input.available() >= 4)) receive()
                if (own != null && guest != null && controls.ready && remote and READY != 0) {
                    // Drain older pad replies before reading the guest's export acknowledgement.
                    while (pending > 0) receive()
                    if (controls.ready && remote and READY != 0) {
                        val a = requireNotNull(pair.battery(0))
                        val b = requireNotNull(pair.battery(1))
                        try {
                            if (own.exchangedWith(guest, a, b)) {
                                output.writeInt(OFFER)
                                output.write(b)
                                check(input.readInt() == ACCEPT && controls.ready)
                                output.writeInt(COMMIT)
                                return requireNotNull(own.export(a))
                            }
                            output.writeInt(RETRY)
                            remote = 0
                            controls.retry()
                        } finally {
                            a.fill(0)
                            b.fill(0)
                        }
                    }
                }
                val samples = pair.step(controls.buttons and PAD, remote and PAD, first, second)
                check(samples >= 0)
                val size = pixels + (samples and 65535) * 4
                codec.reset()
                codec.setInput(second, 0, size)
                codec.finish()
                val compressed = codec.deflate(buffer, 4, frameSize)
                val raw = !codec.finished() || compressed >= size
                val count = if (raw) size else compressed
                if (raw) second.copyInto(buffer, 4, 0, count)
                val header = count or (if (raw) RAW else 0) or (if (controls.ready) PEER_READY else 0)
                for (i in 0..3) buffer[i] = (header ushr (24 - i * 8)).toByte()
                output.write(buffer, 0, count + 4)
                pending++
                controls.present(first, samples ushr 16, remote and READY != 0)
                due += FRAME_NS
                val pause = due - System.nanoTime()
                if (pause > 0) LockSupport.parkNanos(pause) else if (pause < -FRAME_NS) due = System.nanoTime()
            }
        } finally {
            codec.end()
        }
    }

    fun guest(code: String, own: LinkBattery?): ByteArray {
        require(room.mode.trade == (own != null) && own?.format == room.guest?.save)
        hello(code, false)
        if (own != null) output.write(own.ram)
        val codec = Inflater(true)
        val buffer = ByteArray(frameSize)
        val frame = ByteArray(frameSize)
        try {
            while (true) {
                val header = input.readInt()
                if (header == RETRY && own != null) {
                    controls.retry()
                    continue
                }
                if (header == OFFER && own != null && controls.ready) {
                    val ram = ByteArray(own.format.bytes)
                    try {
                        input.readFully(ram)
                        val result = requireNotNull(own.export(ram))
                        try {
                            check(controls.ready)
                            output.writeInt(ACCEPT)
                            check(input.readInt() == COMMIT)
                            return result
                        } catch (failure: Exception) {
                            result.fill(0)
                            throw failure
                        }
                    } finally {
                        ram.fill(0)
                    }
                }
                val count = header and (RAW or PEER_READY).inv()
                require(count in 1..frameSize)
                val size = if (header and RAW != 0) {
                    input.readFully(frame, 0, count)
                    count
                } else {
                    input.readFully(buffer, 0, count)
                    codec.reset()
                    codec.setInput(buffer, 0, count)
                    val written = codec.inflate(frame)
                    require(codec.finished() && codec.remaining == 0)
                    written
                }
                require(size >= pixels && (size - pixels) % 4 == 0)
                output.writeInt((controls.buttons and PAD) or if (controls.ready) READY else 0)
                controls.present(frame, (size - pixels) / 4, header and PEER_READY != 0)
            }
        } finally {
            codec.end()
        }
    }

    companion object {
        const val PORT = 7312
        private const val WINDOW = 8
        private const val FRAME_NS = 16_742_706L
        private const val RAW = 1 shl 24
        private const val PEER_READY = 1 shl 25
        private const val PAD = 0xfff
        private const val READY = 1 shl 12
        private const val RETRY = -1
        private const val OFFER = -2
        private const val ACCEPT = -3
        private const val COMMIT = -4
    }
}
