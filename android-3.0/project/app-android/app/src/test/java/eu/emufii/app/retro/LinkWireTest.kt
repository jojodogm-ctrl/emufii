package eu.emufii.app.retro

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class LinkWireTest {
    private val first = LinkGame("GB-00000001", "First", LinkSave.RBY, false, false, false)
    private val second = first.copy(id = "GB-00000002", name = "Second")
    private val trade = LinkRoom.choices(first, listOf(second)).last()
    private val soloCart = LinkRoom.choices(LinkGame("GBA-00000003", "Third", null, false, false, true), emptyList()).single()

    private fun save(owner: Int) = requireNotNull(LinkBattery.read(LinkSave.RBY, redSave(owner, owner).inputStream()))

    private fun sockets(block: (Socket, Socket) -> Unit) {
        val loopback = InetAddress.getLoopbackAddress()
        ServerSocket(0, 1, loopback).use { server ->
            Socket(loopback, server.localPort).use { client ->
                server.accept().use { block(it, client) }
            }
        }
    }

    private class Controls(override val buttons: Int) : LinkControls {
        var frames = 0
        var retries = 0
        var sawPeer = false
        override var ready = false
        var onFrame: (ByteArray, Int) -> Unit = { _, _ -> }

        override fun present(frame: ByteArray, samples: Int, peerReady: Boolean) {
            frames++
            if (peerReady) sawPeer = true
            onFrame(frame, samples)
        }

        override fun retry() {
            retries++
            ready = false
        }
    }

    @Test(timeout = 10000) fun theHostChecksBothPartiesAndTheGuestOnlyReceivesItsOwnFrameAndSave() = sockets { a, b ->
        val host = Controls(8)
        val guest = Controls(256)
        val own = save(1)
        val other = save(2)
        val player1 = redSave(1, 2)
        val player2 = redSave(2, 1)
        val random = ByteArray(160 * 144 * 2 + 2048 * 4).also { Random(15).nextBytes(it) }
        var closed = false
        var sawGuestButtons = false
        host.onFrame = { frame, samples ->
            assertEquals(7, samples)
            assertEquals(42, frame.first().toInt())
            host.ready = host.frames >= 2
        }
        guest.onFrame = { frame, samples ->
            if (guest.frames % 2 == 0) {
                assertEquals(2048, samples)
                assertArrayEquals(random, frame)
            } else {
                assertEquals(2, samples)
                assertEquals(57, frame.first().toInt())
            }
            guest.ready = guest.frames >= 5
        }
        val executor = Executors.newSingleThreadExecutor()
        try {
            val result = executor.submit<ByteArray> {
                b.use { LinkWire(trade, b, guest).guest("123456", other) }
            }
            val local = LinkWire(trade, a, host).host("123456", own) { partner ->
                assertArrayEquals(other.ram, partner?.ram)
                object : LinkPair {
                    override fun step(p1: Int, p2: Int, first: ByteArray, second: ByteArray): Int {
                        assertEquals(host.buttons, p1)
                        if (p2 == guest.buttons) sawGuestButtons = true
                        first.fill(42)
                        if (host.frames % 2 == 0) second.fill(57) else random.copyInto(second)
                        return (7 shl 16) or if (host.frames % 2 == 0) 2 else 2048
                    }
                    override fun battery(player: Int): ByteArray = when {
                        host.retries == 0 -> redSave(player + 1, player + 1)
                        player == 0 -> player1.copyOf()
                        else -> player2.copyOf()
                    }
                    override fun close() { closed = true }
                }
            }
            assertArrayEquals(player1, local)
            assertArrayEquals(player2, result.get(3, TimeUnit.SECONDS))
            assertTrue(closed && guest.sawPeer && sawGuestButtons)
            assertEquals(1, host.retries)
            assertEquals(1, guest.retries)
            assertEquals(host.frames, guest.frames)
            assertArrayEquals(redSave(1, 1), own.ram)
            assertArrayEquals(redSave(2, 2), other.ram)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test(timeout = 5000) fun noBatteryIsSentBeforeTheGuestRecognizesTheRoomAndSeat() = sockets { a, b ->
        val output = DataOutputStream(a.getOutputStream())
        output.writeUTF("Emufii/1/123456/${trade.id}/2")
        val wire = LinkWire(trade, b, Controls(1))
        assertTrue(runCatching { wire.guest("123456", save(1)) }.isFailure)
        b.shutdownOutput()
        val input = DataInputStream(a.getInputStream())
        assertEquals("Emufii/1/123456/${trade.id}/2", input.readUTF())
        assertEquals(-1, input.read())
    }

    @Test(timeout = 5000) fun losingTheHostBeforeTheFinalReplyProducesNoSave() = sockets { a, b ->
        val output = DataOutputStream(a.getOutputStream())
        output.writeUTF("Emufii/1/123456/${trade.id}/1")
        output.writeInt(-2)
        output.write(redSave(2, 1))
        a.shutdownOutput()
        val player = Controls(1).apply { ready = true }
        val original = save(2)
        val wire = LinkWire(trade, b, player)
        val result = runCatching { wire.guest("123456", original) }
        assertTrue(result.exceptionOrNull() is IOException)
        assertNull(result.getOrNull())
        assertArrayEquals(redSave(2, 2), original.ram)
    }

    @Test(timeout = 5000) fun anInvalidFrameCannotReachTheGuestDisplay() = sockets { a, b ->
        val output = DataOutputStream(a.getOutputStream())
        output.writeUTF("Emufii/1/123456/${soloCart.id}/1")
        output.writeInt((1 shl 24) or 8)
        output.writeLong(0)
        val player = Controls(8)
        val wire = LinkWire(soloCart, b, player)
        assertTrue(runCatching { wire.guest("123456", null) }.isFailure)
        assertEquals(0, player.frames)
        assertFalse(player.ready)
    }

    @Test(timeout = 5000) fun singlePakCannotImportASave() = sockets { a, b ->
        val host = LinkWire(soloCart, a, Controls(0))
        val guest = LinkWire(soloCart, b, Controls(0))
        assertTrue(runCatching { host.host("123456", save(1)) { error("unexpected core") } }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { guest.guest("123456", save(2)) }.exceptionOrNull() is IllegalArgumentException)
    }
}
