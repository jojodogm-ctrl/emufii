package eu.emufii.dsnemul

import android.app.Application
import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SharedMemory
import android.os.SystemClock
import java.io.File
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

class NemulEngineService : Service() {
    @Volatile private var status = NemulRpc.Status(0, 0, "")
    @Volatile private var input = 0L
    @Volatile private var loaded = false
    @Volatile private var shared: SharedMemory? = null
    private val audio = SilverAudio()
    private val inbox = SilverInbox()
    private val admitted = AtomicBoolean(false)
    private val closing = AtomicBoolean(false)
    private val clock = SystemClock::elapsedRealtimeNanos

    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) { reply?.writeString(NemulRpc.DESCRIPTOR); return true }
            if (code !in NemulRpc.START..NemulRpc.STOP) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(NemulRpc.DESCRIPTOR)
            check(Binder.getCallingUid() == Process.myUid())
            when (code) {
                NemulRpc.START -> {
                    val request = NemulRpc.readRequest(data)
                    data.enforceNoDataAvail()
                    val allowed = !closing.get() && request.valid() && admitted.compareAndSet(false, true)
                    reply?.writeNoException(); reply?.writeInt(if (allowed) 1 else 0)
                    if (allowed) launch(request) else request.destroySecrets()
                }
                NemulRpc.STATUS -> {
                    val current = status
                    reply?.writeNoException()
                    reply?.writeInt(current.state)
                    reply?.writeLong(current.frames)
                    reply?.writeString(current.error)
                }
                NemulRpc.MEMORY -> { reply?.writeNoException(); reply?.writeTypedObject(shared, 0) }
                NemulRpc.INPUT -> {
                    val keys = data.readInt()
                    val x = data.readInt()
                    val y = data.readInt()
                    val down = data.readInt() != 0
                    val mic = data.readInt()
                    data.enforceNoDataAvail()
                    input = SilverPacket.command(keys and 4095, x.coerceIn(0, 255), y.coerceIn(0, 191),
                        down, mic.coerceIn(0, 255))
                    reply?.writeNoException()
                }
                NemulRpc.AUDIO -> { reply?.writeNoException(); reply?.writeByteArray(audio.read()) }
                NemulRpc.STOP -> { reply?.writeNoException(); retire() }
            }
            return true
        }
    }

    override fun onCreate() {
        super.onCreate()
        check(Application.getProcessName() == "$packageName:ds_silver_round")
    }

    override fun onBind(intent: Intent): IBinder = binder
    override fun onUnbind(intent: Intent): Boolean { retire(); return false }

    private fun launch(request: NemulRoundRequest) {
        Thread({
            var started = false
            var video: ByteBuffer? = null
            try {
                System.loadLibrary("emufii_silver_core")
                loaded = true
                if (closing.get()) return@Thread
                val id = ByteBuffer.wrap(request.sessionId).long
                val sha = request.expectedRomSha256.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                val code = withCartridge(request) { fd ->
                    SilverCore.begin(fd.fd.toLong(), sha, request.nativeSeat, request.players, id)
                }
                if (code != 0) {
                    fail(if (code == SilverCore.BAD_CARTRIDGE) "Check your local DS game file."
                        else "Silver could not start the DS consoles.")
                    return@Thread
                }
                started = true
                if (closing.get()) return@Thread
                val screens = SharedMemory.create("emufii-silver-frame", SilverCore.FRAME_BYTES)
                video = screens.mapReadWrite()
                shared = screens
                val metrics = if (BuildConfig.SILVER_TEST_METRICS) SilverMetrics(request.nativeSeat) else null
                val console = SilverConsole(video, audio, clock, metrics) { input }
                SilverUdpProxy(InetAddress.getByName(request.relayAddress), request.relayPort, request.capability,
                    request.sessionId, request.nativeSeat, request.players, clock, inbox).use { proxy ->
                    request.destroySecrets()
                    play(console, proxy, request.nativeSeat, request.players)
                }
            } catch (_: Exception) {
                fail("Silver could not run this round.")
            } catch (_: LinkageError) {
                fail("This installation does not contain a compatible Silver engine.")
            } finally {
                request.destroySecrets()
                if (started) SilverCore.release()
                video?.let { SharedMemory.unmap(it) }
                val screens = shared
                shared = null
                screens?.close()
            }
        }, "silver-round").start()
    }

    private fun withCartridge(request: NemulRoundRequest, open: (ParcelFileDescriptor) -> Int): Int {
        val source = checkNotNull(contentResolver.openFileDescriptor(request.romUri, "r"))
        source.use {
            if (source.statSize >= 0) return open(source)
            // Providers can return a pipe. The interpreter needs a seekable read-only descriptor.
            val file = File.createTempFile("silver-local-", ".nds", cacheDir)
            try {
                file.outputStream().use { output ->
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { local ->
                        check(file.delete())
                        ParcelFileDescriptor.AutoCloseInputStream(source).use { stream ->
                            val buffer = ByteArray(256 * 1024)
                            var size = 0L
                            while (!closing.get()) {
                                val count = stream.read(buffer)
                                if (count < 0) break
                                size += count
                                require(size <= 512L * 1024 * 1024)
                                output.write(buffer, 0, count)
                            }
                        }
                        check(!closing.get())
                        output.flush()
                        return open(local)
                    }
                }
            } finally { file.delete() }
        }
    }

    private fun play(console: SilverConsole, proxy: SilverUdpProxy, seat: Int, players: Int) {
        val metrics = console.metrics
        val round = SilverRound(seat, players, console, proxy::send, metrics ?: object : SilverObserver {}, clock = clock)
        var reportAt = clock() + 5_000_000_000L
        try {
            round.begin(clock())
            while (!closing.get() && round.phase != SilverRound.Phase.ENDED) {
                val now = clock()
                proxy.deliver(round.pollWaitNs(now)) { payload, arrival -> round.receive(payload, clock(), arrival) }
                if (closing.get()) break
                val tick = clock()
                metrics?.polled(tick - now)
                round.tick(tick)
                if (metrics != null && now >= reportAt) {
                    val measuredAt = clock()
                    metrics.report(round, proxy, measuredAt)
                    reportAt = measuredAt + 5_000_000_000L
                }
                if (round.reconnecting || round.awaitingProgress) {
                    val who = round.waitingFor
                    val message = if (who in 1..players) "Reconnecting player $who…" else "Reconnecting players…"
                    status = NemulRpc.Status(4, round.frame.toLong(), message)
                } else if (round.phase == SilverRound.Phase.PLAY) {
                    status = NemulRpc.Status(1, round.frame.toLong(), "")
                }
            }
            if (!closing.get()) fail(when (round.reason) {
                SilverPacket.TIMEOUT -> "The connection timed out."
                SilverPacket.LEFT -> "A player left the round."
                SilverPacket.DRIFT, SilverPacket.CONFLICT -> "The consoles disagree at frame ${round.problemFrame}."
                SilverPacket.HISTORY -> "A player's input history is incomplete."
                SilverPacket.RESTART -> "A player or the relay restarted."
                else -> "This round has ended."
            })
        } finally {
            if (round.phase != SilverRound.Phase.ENDED) {
                round.leave(if (closing.get()) SilverPacket.LEFT else SilverPacket.ENGINE)
            }
            metrics?.report(round, proxy, clock())
        }
    }

    private fun fail(message: String) {
        if (!closing.get()) status = NemulRpc.Status(2, status.frames, message)
    }

    private fun retire() {
        if (!closing.compareAndSet(false, true)) return
        inbox.stop()
        if (loaded) SilverCore.requestStop()
        Handler(Looper.getMainLooper()).postDelayed({
            stopSelf()
            Process.killProcess(Process.myPid())
        }, 500)
    }

    override fun onDestroy() {
        retire()
        super.onDestroy()
    }
}
