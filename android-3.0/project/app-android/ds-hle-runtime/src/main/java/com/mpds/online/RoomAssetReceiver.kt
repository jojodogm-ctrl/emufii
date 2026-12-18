package com.mpds.online

import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Stages the player's own cartridge into private, per-attempt files, never into a supplied
 * player save. Its hash and exact length are checked before COMMITTED and before publication.
 * Call on the loading worker; the gateway keeps its own heartbeat executor.
 */
internal object RoomAssetReceiver {
    class Assets internal constructor(
        private val directory: File,
        val files: Map<String, File>,
        val manifest: List<RoomAssetManifest.Entry>,
        private val current: () -> Boolean
    ) : Closeable {
        private val retired = AtomicBoolean(false)
        fun isCurrent() = !retired.get() && current()
        private val pending = files.values.toMutableSet()
        private var cleaned = false
        @Synchronized override fun close() {
            if (cleaned) return
            retired.set(true)
            var failure: Throwable? = null
            fun cleanup(action: () -> Unit) {
                try { action() } catch (e: Throwable) {
                    val previous = failure
                    if (previous == null) failure = e else if (previous !== e) previous.addSuppressed(e)
                }
            }
            // Only these exact files and this newly created directory are owned.
            for (file in pending.toList()) cleanup {
                Files.deleteIfExists(file.toPath())
                pending.remove(file)
            }
            cleanup { Files.deleteIfExists(directory.toPath()) }
            failure?.let { throw it }
            cleaned = true
        }
    }
    fun receive(round: RoomGuestSession.Round, admission: RoomInvitation.Admission,
                privateRoot: File, localRom: (() -> InputStream)?): Assets {
        val entries = RoomAssetManifest.entries(admission)
        require(privateRoot.isDirectory) { "asset-private-directory" }
        val openRom = checkNotNull(localRom) { "asset-local-rom-required" }
        val directory = Files.createTempDirectory(privateRoot.toPath(), "room-assets-").toFile()
        val files = entries.associate { it.kind to File(directory, it.kind + ".bin") }
        val selected = entries.toMutableList()
        val owner = Assets(directory, files, selected) { !round.isCancelled && admission.isCurrent() }
        var channel: RoomGatewayChannel? = null
        var wire: RoomAssetWire? = null
        val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "emufii-assets").apply { isDaemon = true } }
        val key = admission.assets.capability.copyOf()
        val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(5)
        var completed = false
        fun checkOwner() {
            round.checkCurrent(); check(admission.isCurrent()) { "asset-cancelled" }
            check(System.nanoTime() < deadline) { "asset-timeout" }
            check(channel?.isClosed != true) { "asset-carrier-closed" }
        }
        fun ensure() { checkOwner(); wire?.ensure() }
        try {
            ensure()
            val cartridge = entries.single()
            stageCartridge(openRom, files.getValue(cartridge.kind), cartridge.bytes, ::ensure)
            ensure()
            val activeWire = RoomAssetWire(send = { bytes ->
                ensure(); channel?.send(bytes)?.get(10, TimeUnit.SECONDS) == true
            }, ensureCurrent = ::checkOwner)
            wire = activeWire
            val activeChannel = RoomGatewayChannel.open(round, admission, admission.assets, true,
                onData = activeWire::push, onClosed = { activeWire.close("asset-carrier-closed") })
            channel = activeChannel
            activeWire.traffic = activeChannel.traffic
            timer.scheduleWithFixedDelay({
                try { ensure(); activeWire.writable() }
                catch (_: Exception) { activeWire.close("asset-cancelled"); activeChannel.close() }
            }, 20, 20, TimeUnit.MILLISECONDS)
            activeChannel.ready.get(30, TimeUnit.SECONDS); ensure()
            val features = activeWire.authenticateReceiver(key)
            claim(activeWire, features, admission.room, selected, files, ::ensure)
            ensure(); check(activeWire.pendingBytes == 0) { "asset-trailing-data" }
            activeWire.write(byteArrayOf(RoomAssetWire.COMMITTED.toByte()))
            activeWire.traffic?.committed(true)
            // An empty journal after accepting COMMITTED proves its transport ACK.
            val receiptDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            while (!activeChannel.drained().get(10, TimeUnit.SECONDS)) {
                ensure(); check(System.nanoTime() < receiptDeadline) { "asset-receipt-timeout" }; Thread.sleep(20)
            }
            ensure(); check(activeWire.pendingBytes == 0) { "asset-trailing-data" }
            activeWire.traffic?.confirmed()
            completed = true; return owner
        } finally {
            timer.shutdownNow(); wire?.close(); channel?.close(); key.fill(0)
            if (!completed) owner.close()
        }
    }

    internal fun stageCartridge(openRom: () -> InputStream, output: File, bytes: Long, ensure: () -> Unit) {
        openRom().use { input -> output.outputStream().use { target ->
            val buffer = ByteArray(65536)
            var copied = 0L
            while (copied < bytes) {
                ensure()
                val n = input.read(buffer, 0, minOf(buffer.size.toLong(), bytes - copied).toInt())
                check(n > 0) { "asset-local-rom-invalid" }
                target.write(buffer, 0, n)
                copied += n
            }
            ensure()
            check(input.read() == -1) { "asset-local-rom-invalid" }
        } }
    }

    internal fun claim(wire: RoomAssetWire, features: RoomAssetWire.Auth, room: Map<String, Any?>,
                       selected: MutableList<RoomAssetManifest.Entry>, files: Map<String, File>,
                       ensure: () -> Unit) {
        check(features.reuse) { "asset-local-rom-required" }
        fun hashFile(file: File, bytes: Long): String? {
            if (!file.isFile || file.length() != bytes) return null
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    ensure(); val n = input.read(buffer); if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return RoomInvitation.hex(digest.digest())
        }
        for ((index, entry) in selected.toList().withIndex()) {
            ensure()
            val output = files.getValue(entry.kind)
            val actual = hashFile(output, entry.bytes)
            if (actual != entry.sha256) {
                val partner = RoomAssetManifest.partnerCartridge(room, entry)
                check(partner != null && actual == partner.sha256) { "asset-local-rom-required" }
                selected[index] = partner
            }
            val agreed = selected[index]
            wire.send(RoomAssetWire.REQUEST, agreed.metadata(true))
            ensure()
            check(wire.frame(RoomAssetWire.END).contentEquals(agreed.metadata())) { "asset-metadata" }
        }
        check(wire.pendingBytes == 0) { "asset-trailing-data" }
        for (entry in selected) check(hashFile(files.getValue(entry.kind), entry.bytes) == entry.sha256) { "asset-staged-hash" }
    }
}
