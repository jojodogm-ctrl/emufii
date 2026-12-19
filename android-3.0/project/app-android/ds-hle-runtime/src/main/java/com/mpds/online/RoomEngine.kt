package com.mpds.online

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import java.io.Closeable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Synchronous room-only JNI facade. There is deliberately no local JNI fallback.
 * Open and close on a worker. A failed/dead lease must still be closed. A close
 * timeout retains the reservation until confirmed Binder death; never reuse that process.
 */
object RoomEngine {
    private val ownership = Any()
    private var active: Lease? = null
    internal fun hasReservedLease() = synchronized(ownership) { active != null }
    // Serialize emulator calls BEFORE entering Binder, keeping its pool available
    // for carrier traffic and stop while a frame/boot waits for WM network replies.
    private val emulator = Any()
    private val incoming = Any()
    private val outgoing = Any()
    // Only used under emulator; normal DsView arrays are filled directly.
    private val screenScratchTop = IntArray(RoomWire.PIXELS)
    private val screenScratchBottom = IntArray(RoomWire.PIXELS)

    fun open(context: Context, onReserved:(Closeable)->Unit = {}): Closeable {
        check(Looper.myLooper() != Looper.getMainLooper()) { "Open room on a worker" }
        val lease = synchronized(ownership) {
            check(active == null) { "A room lease is already reserved" }
            Lease(context.applicationContext).also { active = it }
        }
        try {
            // Publish the exact acquired reservation before handshake can fail.
            // The caller can retain/retry this lease's real close, never a newer one.
            onReserved(lease)
            lease.bind()
            check(lease.ready.await(15, TimeUnit.SECONDS)) { "Room binding timed out" }
            lease.failure?.let { throw IllegalStateException(it) }
            check(lease.binder != null && lease.dead.count != 0L) { "Room process unavailable" }
            return lease
        } catch (error: Throwable) {
            try { lease.close() } catch (cleanup: Throwable) { if(error!==cleanup)error.addSuppressed(cleanup) }
            throw error
        }
    }

    private class Lease(val context: Context) : Closeable, ServiceConnection {
        val ready = CountDownLatch(1)
        val dead = CountDownLatch(1)
        val callbacks = HandlerThread("room-binding").apply { start() }
        val handler = Handler(callbacks.looper)
        val client = Binder()
        @Volatile var binder: IBinder? = null
        @Volatile var failure: String? = null
        @Volatile var closing = false
        @Volatile private var observedShutdown:Pair<Long,Long>?=null
        private var bound = false
        val saves = RoomSaveRecovery(
            checkDeath = { if (!checkNotNull(binder).isBinderAlive) died() },
            release = ::release
        )
        private val death = IBinder.DeathRecipient { died() }

        fun bind() {
            // This method is called by the start worker, never the main thread.
            synchronized(this) {
                bound = context.bindService(Intent(context, RoomEngineService::class.java),
                    this, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
                if (!bound) {
                    failure = "Room service binding rejected"
                    dead.countDown()
                    ready.countDown()
                }
            }
        }

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            // Public bindService overload works on minSdk 26. Framework callbacks
            // only post work; the handshake and lifecycle handling stay off UI.
            handler.post { connected(service) }
        }

        private fun connected(service: IBinder) {
            synchronized(this) {
                // Automatic reconnection must never substitute a fresh native process.
                if (binder != null || dead.count == 0L) return
                binder = service
                try {
                    service.linkToDeath(death, 0)
                    transact(service, RoomWire.HELLO, { writeStrongBinder(client) }) { }
                } catch (_: Exception) {
                    failure = "Room service handshake failed"
                    closing = true
                    if (!service.isBinderAlive) died()
                } finally {
                    ready.countDown()
                }
                if (closing && dead.count != 0L) requestShutdown(service)
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            handler.post { disconnected() }
        }

        private fun disconnected() {
            failure = "Room process disconnected"
            ready.countDown()
            // Only the death recipient / a positively dead binder releases ownership.
            binder?.let { if (!it.isBinderAlive) died() }
        }

        override fun onBindingDied(name: ComponentName) {
            handler.post { bindingDied() }
        }

        private fun bindingDied() {
            failure = "Room service binding died"
            ready.countDown()
            binder?.let { if (!it.isBinderAlive) died() else requestShutdown(it) }
        }

        override fun onNullBinding(name: ComponentName) {
            handler.post { nullBinding() }
        }

        private fun nullBinding() {
            failure = "Room service returned no binder"
            ready.countDown()
            // No native session was acquired; this service never returns a null binder.
            dead.countDown()
            if (closing) release()
        }

        private fun died() {
            failure = "Room process died"
            dead.countDown()
            ready.countDown()
            saves.died()
            if (closing) release()
        }

        private fun requestShutdown(service: IBinder) {
            try {
                // Synchronous admission preserves getCallingPid() for ownership
                // validation. The service starts teardown on a separate thread.
                val observed=observedShutdown
                if(observed==null)transact(service, RoomWire.SHUTDOWN, {}) { }
                else transact(service, RoomWire.SHUTDOWN_AFTER_DISPOSED, {
                    writeLong(observed.first);writeLong(observed.second)
                }) { }
            } catch (_: Exception) {
                if (!service.isBinderAlive) died()
                // If alive, retain ownership; do not pretend teardown completed.
            }
        }

        override fun close() {
            check(Looper.myLooper() != Looper.getMainLooper()) { "Close room on a worker" }
            synchronized(this) {
                closing = true
                binder?.let { if (dead.count != 0L) requestShutdown(it) }
                if (!bound && binder == null) dead.countDown()
            }
            check(dead.await(15, TimeUnit.SECONDS)) {
                "Room death not confirmed; lease remains reserved"
            }
            release()
        }

        fun closeAfterObservedDisposed(ticket:Long,invocationId:Long) {
            check(Looper.myLooper()!=Looper.getMainLooper()) { "Close room on a worker" }
            synchronized(this) {
                check(ticket>0&&invocationId>0) { "Room disposal identity missing" }
                val identity=Pair(ticket,invocationId)
                check(observedShutdown==null||observedShutdown==identity) { "Room disposal identity mismatch" }
                check(!closing||observedShutdown!=null) { "Room legacy shutdown already requested" }
                check(binder!=null) { "Room disposal binder missing" }
                observedShutdown=identity;closing=true
                binder?.let { if(dead.count!=0L)requestShutdown(it) }
            }
            // Only actual Binder death discharges this phase. No unbound/null
            // shortcut and no NativeStop replay on this qualified close path.
            check(dead.await(15,TimeUnit.SECONDS)) { "Room death not confirmed; lease remains reserved" }
            release()
        }
        fun expectObservedDisposal(ticket:Long,invocationId:Long) = synchronized(this) {
            check(ticket>0&&invocationId>0&&!closing) { "Room disposal identity unavailable" }
            val identity=Pair(ticket,invocationId)
            check(observedShutdown==null||observedShutdown==identity) { "Room disposal identity mismatch" }
            // This is only a shutdown-route choice. Native +28 still requires
            // actual disposal, and cannot be admitted from this marker alone.
            observedShutdown=identity
        }

        private fun release() {
            synchronized(this) {
                if (bound) {
                    context.unbindService(this)
                    bound = false
                }
                callbacks.quitSafely()
            }
            synchronized(ownership) { if (active === this) active = null }
        }
    }

    private fun <T> call(code: Int, write: Parcel.() -> Unit = {}, read: Parcel.() -> T): T {
        val lease = synchronized(ownership) { active }
            ?: error("RoomEngine requires an open lease")
        check(!lease.closing && lease.dead.count != 0L && lease.failure == null) {
            lease.failure ?: "Room lease is closed"
        }
        return transact(checkNotNull(lease.binder) { "Room lease is not ready" }, code, write, read)
    }

    // Capture the acquired Lease identity before Binder. An old game cannot
    // retarget the next process even when its native ticket has the same value.
    private fun <T> callOwner(owner: Closeable?, code: Int,
        write: Parcel.() -> Unit = {}, read: Parcel.() -> T): T {
        if(owner==null)return call(code,write,read) // existing non-scoped callers
        val lease=synchronized(ownership) { active?.takeIf { (it===owner) } }
            ?: error("Room carrier reservation mismatch")
        check(!lease.closing && lease.dead.count!=0L && lease.failure==null) { "Room carrier lease closed" }
        val service=checkNotNull(lease.binder) { "Room carrier lease not ready" }
        return transact(service,code,write,read)
    }

    private fun <T> transact(service: IBinder, code: Int, write: Parcel.() -> Unit,
                            read: Parcel.() -> T): T {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(RoomWire.DESCRIPTOR)
            data.write()
            require(data.dataSize() <= RoomWire.MAX_REQUEST) { "Room request too large" }
            check(service.transact(code, data, reply, 0)) { "Room transaction rejected" }
            check(reply.dataSize() <= RoomWire.MAX_REPLY) { "Room reply too large" }
            reply.readException()
            return reply.read()
        } finally { reply.recycle(); data.recycle() }
    }

    fun nativeConfigureRoom(game: Int, boot: Int, players: Int, seat: Int,
        bufferTicks: Int, language: Int, epoch: String, nickname: String,
        romSha: String, romBytes: Long, personalSave: Boolean, roomNames: Boolean,
        generatedSha: String, preparationDirectory: String): Long = synchronized(emulator) {
        call(RoomWire.CONFIGURE, {
            writeInt(game); writeInt(boot); writeInt(players); writeInt(seat)
            writeInt(bufferTicks); writeInt(language)
            RoomWire.writeText(this, epoch); RoomWire.writeText(this, nickname)
            RoomWire.writeText(this, romSha); writeLong(romBytes)
            writeInt(if (personalSave) 1 else 0); writeInt(if (roomNames) 1 else 0)
            RoomWire.writeText(this, generatedSha); RoomWire.writeText(this, preparationDirectory)
        }) { readLong() }
    }

    fun nativeConfigureHleRoom(game: Int, boot: Int, players: Int, seat: Int,
        bufferTicks: Int, language: Int, epoch: String, nickname: String,
        romSha: String, romBytes: Long, personalSave: Boolean, roomNames: Boolean,
        generatedSha: String, preparationDirectory: String, adapter: Int, rowJournalLead: Int = 0,
        abmpDownloadDigest: ByteArray? = null): Long = synchronized(emulator) {
        require(abmpDownloadDigest == null || abmpDownloadDigest.size == 32)
        call(RoomWire.CONFIGURE_HLE, {
            writeInt(game); writeInt(boot); writeInt(players); writeInt(seat)
            writeInt(bufferTicks); writeInt(language)
            RoomWire.writeText(this, epoch); RoomWire.writeText(this, nickname)
            RoomWire.writeText(this, romSha); writeLong(romBytes)
            writeInt(if (personalSave) 1 else 0); writeInt(if (roomNames) 1 else 0)
            RoomWire.writeText(this, generatedSha); RoomWire.writeText(this, preparationDirectory);writeInt(adapter)
            // Preserve the legacy row-journal slot when appending the optional digest.
            if (rowJournalLead != 0 || abmpDownloadDigest != null) writeInt(rowJournalLead)
            if (abmpDownloadDigest != null) writeByteArray(abmpDownloadDigest)
        }) { readLong() }
    }

    internal fun nativeConfigureDq9SourceLifecycleRoom(players:Int,seat:Int,bufferTicks:Int,language:Int,
        epoch:String,nickname:String,romSha:String,romBytes:Long,personalSave:Boolean):Long = synchronized(emulator) {
        require(RoomHlePolicy.dq9LifecycleOwnerScope(players,seat,romSha,romBytes))
        call(RoomWire.CONFIGURE_DQ9_SOURCE_LIFECYCLE, {
            writeInt(players); writeInt(seat); writeInt(bufferTicks); writeInt(language)
            RoomWire.writeText(this,epoch); RoomWire.writeText(this,nickname)
            RoomWire.writeText(this,romSha); writeLong(romBytes); writeInt(if(personalSave)1 else 0)
        }) { readLong() }
    }

    internal fun nativeConfigureRofSourceLifecycleRoom(players: Int, seat: Int, bufferTicks: Int, language: Int,
        epoch: String, nickname: String, romSha: String, romBytes: Long, personalSave: Boolean): Long =
        synchronized(emulator) {
            require(RoomHlePolicy.rofSourceLifecycleEnabled &&
                RoomHlePolicy.rofLifecycleOwnerScope(players, seat, romSha, romBytes))
            call(RoomWire.CONFIGURE_ROF_SOURCE_LIFECYCLE, {
                writeInt(players); writeInt(seat); writeInt(bufferTicks); writeInt(language)
                RoomWire.writeText(this, epoch); RoomWire.writeText(this, nickname)
                RoomWire.writeText(this, romSha); writeLong(romBytes); writeInt(if (personalSave) 1 else 0)
            }) { readLong() }
        }

    fun nativeBootRoom(ticket: Long, directory: String): Int = synchronized(emulator) {
        call(RoomWire.BOOT, { writeLong(ticket); RoomWire.writeText(this, directory) }) { readInt() }
    }

    fun nativeDeliverRoomPacket(ticket: Long, lane: Int, source: Int, bytes: ByteArray, owner:Closeable?=null): Int = synchronized(incoming) {
        require(bytes.size <= RoomWire.MAX_PACKET) { "Room packet too large" }
        var offset = 0
        var result: Int
        do {
            val end = minOf(bytes.size, offset + RoomWire.PACKET_CHUNK)
            result = callOwner(owner,RoomWire.DELIVER, {
                writeLong(ticket); writeInt(lane); writeInt(source)
                writeInt(bytes.size); writeInt(offset); writeByteArray(bytes, offset, end - offset)
            }) { readInt() }
            offset = end
            if (offset < bytes.size) check(result == RoomWire.MORE) { "Room packet transfer interrupted" }
        } while (offset < bytes.size)
        check(result in -1..1) { "Invalid room packet admission" }
        result
    }

    fun nativeTakeRoomPacket(ticket: Long, owner:Closeable?=null): ByteArray? = synchronized(outgoing) {
        var packet: ByteArray? = null
        var offset = 0
        do {
            callOwner(owner,RoomWire.TAKE, { writeLong(ticket); writeInt(offset) }) {
                val total = readInt()
                if (total == -1) {
                    check(offset == 0) { "Room packet transfer interrupted" }
                } else {
                    check(total in 2..RoomWire.MAX_PACKET + 2) { "Invalid room packet size" }
                    if (offset == 0) packet = ByteArray(total)
                    val target = checkNotNull(packet)
                    check(target.size == total)
                    val chunk = checkNotNull(createByteArray())
                    check(chunk.size == minOf(RoomWire.PACKET_CHUNK, total - offset))
                    chunk.copyInto(target, offset)
                    offset += chunk.size
                }
            }
        } while (packet != null && offset < packet!!.size)
        packet
    }

    // Signal must remain independent of the Java emulator/frame monitor.
    fun nativeRequestSingleOwnerStop(owner:Closeable,ticket:Long):Int = callOwner(owner,RoomWire.LOCAL_STOP_REQUEST,{writeLong(ticket)}) { readInt().also { check(it in -3..1) } }
    // Exact Lease and ticket, independent of the emulator/frame monitor.
    fun nativeQueryLocalStopStatus(owner:Closeable,ticket:Long):Int =
        callOwner(owner,RoomWire.LOCAL_STOP_STATUS,{writeLong(ticket)}) { RoomWire.localStopStatus(readInt()) }
    data class LocalStopObservation internal constructor(val result:Int,val invocationId:Long,val status:Int) {
        fun finalizationReturned(expectedId:Long=invocationId):Boolean =
            expectedId>0&&invocationId==expectedId&&(result==1||result== -2)&&
                (status and RoomWire.LOCAL_STATUS_SCOPE)==RoomWire.LOCAL_STATUS_LOCAL&&
                (status and RoomWire.LOCAL_STATUS_CLEANUP_FAILED)==0&&
                (status and RoomWire.LOCAL_STATUS_FINALIZATION_RETURNED)!=0&&(status and 0xf00)==0xf00
        fun carrierRetired(expectedId:Long):Boolean = finalizationReturned(expectedId)&&
            (status and RoomWire.LOCAL_STATUS_CARRIER_RETIRED)!=0
        fun ownerDisposed(expectedId:Long):Boolean = carrierRetired(expectedId)&&
            (status and RoomWire.LOCAL_STATUS_OWNER_DISPOSED)!=0&&
            (status and RoomWire.LOCAL_STATUS_BINDING)==RoomWire.LOCAL_STATUS_ABSENT
    }
    fun nativeFinishSingleOwnerStopObserved(owner:Closeable,ticket:Long,hardClose:Boolean=false,
        expectedFinalizationId:Long=0):LocalStopObservation = synchronized(emulator) {
        callOwner(owner,RoomWire.LOCAL_STOP_FINISH_OBSERVED,{
            writeLong(ticket);writeInt(if(hardClose)1 else 0);writeLong(expectedFinalizationId)
        }) { RoomWire.readLocalStopObservation(this) }
    }
    fun nativeDisposeLocalStopOwnerObserved(owner:Closeable,ticket:Long,expectedFinalizationId:Long):LocalStopObservation =
        synchronized(emulator) {
            callOwner(owner,RoomWire.LOCAL_STOP_DISPOSE_OBSERVED,{
                writeLong(ticket);writeLong(expectedFinalizationId)
            }) { RoomWire.readLocalStopObservation(this) }
        }
    fun closeAfterObservedDisposed(owner:Closeable,ticket:Long,proof:LocalStopObservation) {
        check(proof.ownerDisposed(proof.invocationId)) { "Room disposal unproven" }
        val lease=synchronized(ownership) { active?.takeIf { it===owner } }
            ?:error("Room disposal reservation mismatch")
        lease.closeAfterObservedDisposed(ticket,proof.invocationId)
    }
    fun expectObservedDisposal(owner:Closeable,ticket:Long,proof:LocalStopObservation) {
        check(proof.carrierRetired(proof.invocationId)) { "Room carrier retirement unproven" }
        val lease=synchronized(ownership) { active?.takeIf { it===owner } }
            ?:error("Room disposal reservation mismatch")
        lease.expectObservedDisposal(ticket,proof.invocationId)
    }
    fun nativeCloseRoomCarrier(ticket: Long, owner:Closeable?=null) {
        callOwner(owner,RoomWire.CLOSE_CARRIER, { writeLong(ticket) }) { }
    }

    fun nativeCheckpointStatus(ticket:Long,action:Int,operation:String,incarnation:String,
        releasedMask:Int=0,inFlightAccounted:Boolean=false):Int=synchronized(emulator){
        require(action in 0..10 && releasedMask in 0..255)
        call(RoomWire.CHECKPOINT_STATUS,{
            writeLong(ticket);writeInt(action);RoomWire.writeText(this,operation);RoomWire.writeText(this,incarnation)
            writeInt(releasedMask);writeInt(if(inFlightAccounted)1 else 0)
        }){readInt().also { check(it in 0..7) }}
    }
    fun nativeCheckpointPart(ticket:Long,operation:String,incarnation:String,component:Int,offset:Int):ByteArray?=
        synchronized(emulator){
            require(component in 0..6 && offset>=0)
            call(RoomWire.CHECKPOINT_PART,{
                writeLong(ticket);RoomWire.writeText(this,operation);RoomWire.writeText(this,incarnation)
                writeInt(component);writeInt(offset)
            }){createByteArray()?.also { check(it.size in 4..RoomWire.PACKET_CHUNK+4) }}
        }
    fun nativeTakeHeldRoomState(ticket:Long,owner:Closeable?=null):ByteArray?=synchronized(incoming){
        callOwner(owner,RoomWire.TAKE_HELD_STATE,{writeLong(ticket)}){
            createByteArray()?.also { check(it.size in 34..545) }
        }
    }
    fun nativeCheckpointUpload(ticket:Long,operation:String,freshIncarnation:String,capturedIncarnation:String,
        component:Int,total:Int,offset:Int,bytes:ByteArray):Int=synchronized(emulator){
        require(component in 0..5&&total>=0&&offset in 0..total&&bytes.size<=RoomWire.PACKET_CHUNK)
        call(RoomWire.CHECKPOINT_UPLOAD,{
            writeLong(ticket);RoomWire.writeText(this,operation);RoomWire.writeText(this,freshIncarnation)
            RoomWire.writeText(this,capturedIncarnation);writeInt(component);writeInt(total);writeInt(offset);writeByteArray(bytes)
        }){readInt().also { check(it in 0..7) }}
    }
    fun nativeCheckpointMaterialize(ticket:Long,operation:String,freshIncarnation:String,capturedIncarnation:String,endpoint:String,frame:Long):Int=synchronized(emulator){
        require(frame in 0..4294967295L)
        call(RoomWire.CHECKPOINT_MATERIALIZE,{
            writeLong(ticket);RoomWire.writeText(this,operation);RoomWire.writeText(this,freshIncarnation);RoomWire.writeText(this,capturedIncarnation)
            RoomWire.writeText(this,endpoint);writeLong(frame)
        }){readInt().also { check(it in 0..7) }}
    }
    fun nativeCheckpointNewCarrier(ticket:Long,operation:String,freshIncarnation:String):Long=synchronized(emulator){
        call(RoomWire.CHECKPOINT_CARRIER,{
            writeLong(ticket);RoomWire.writeText(this,operation);RoomWire.writeText(this,freshIncarnation)
        }){readLong().also { check(it>0) {"checkpoint-carrier-rejected"} }}
    }

    // Must bypass the emulator monitor: native stop first wakes any blocked frame.
    fun nativeStopSingleOwner() { call(RoomWire.STOP) { } }

    fun nativeSingleOwnerError(): String = synchronized(emulator) {
        call(RoomWire.ERROR) { RoomWire.readText(this) }
    }

    fun nativeReadSingleOwnerAudio(out: ShortArray, maxPairs: Int): Int {
        // Match JNI's invalid-buffer behavior; verify a lease even for an empty read.
        val requested = if (maxPairs in 1..RoomWire.MAX_AUDIO_PAIRS && out.size >= maxPairs * 2)
            maxPairs else 0
        return call(RoomWire.AUDIO, { writeInt(requested) }) {
            val pairs = readInt()
            check(pairs in 0..requested) { "Invalid room audio reply" }
            repeat(pairs * 2) { out[it] = readInt().toShort() }
            pairs
        }
    }

    internal fun openMpdsFrameMemory(): MpdsFrames? = synchronized(emulator) {
        val owner = synchronized(ownership) { checkNotNull(active) }
        callOwner(owner, RoomWire.MPDS_FRAME_MEMORY) {
            if (readInt() == 0) null else MpdsFrameMemory.fromParcel(this)?.let { MpdsFrames(owner, it) }
        }
    }

    internal class MpdsFrames(private val owner: Closeable, private val memory: MpdsFrameMemory) : Closeable {
        fun run(buttons: Int, x: Int, y: Int, down: Boolean, top: IntArray, bottom: IntArray,
                counters: LongArray? = null, microphone: ByteArray? = null): Boolean =
            synchronized(emulator) {
                require(top.size == RoomWire.PIXELS && bottom.size == RoomWire.PIXELS)
                val ready = callOwner(owner, RoomWire.MPDS_FRAME, {
                    writeInt(buttons); writeInt(x); writeInt(y); writeInt(if (down) 1 else 0)
                    if (counters != null) check(BuildConfig.DEBUG && BuildConfig.TEST_HLE)
                    if (counters != null || microphone != null) {
                        writeInt(if (counters != null) 1 else 0)
                        if (microphone != null) writeByteArray(microphone)
                    }
                }) {
                    val available = readInt() != 0
                    if (available && counters != null) readLongArray(counters)
                    available
                }
                // The reply completes the write. Keep both reads under the same lock as the next producer step.
                if (ready) memory.read(top, bottom)
                ready
            }

        override fun close() = synchronized(emulator) { memory.close() }
    }

    fun nativeRunFrame(microphone: ByteArray? = null) {
        synchronized(emulator) {
            call(RoomWire.FRAME, { if (microphone != null) writeByteArray(microphone) }) { }
        }
    }

    fun campaignUnionPair(): Int = synchronized(emulator) {
        check(BuildConfig.TEST_HLE && BuildConfig.DEBUG)
        call(RoomWire.CAMPAIGN_UNION_PAIR) { readInt() }
    }

    internal fun campaignFrame(counters: LongArray): Boolean = synchronized(emulator) {
        check(BuildConfig.TEST_HLE && BuildConfig.DEBUG)
        call(RoomWire.CAMPAIGN_FRAME) {
            if (readInt() == 0) false else { readLongArray(counters); true }
        }
    }

    fun nativeGetFramebuffer(top: IntArray, bottom: IntArray) {
        require(top.size >= RoomWire.PIXELS && bottom.size >= RoomWire.PIXELS)
        synchronized(emulator) {
            call(RoomWire.FRAMEBUFFER) {
                // Always transmit exactly two screens, regardless of caller capacity.
                val first = if(top.size == RoomWire.PIXELS)top else screenScratchTop
                val second = if(bottom.size == RoomWire.PIXELS)bottom else screenScratchBottom
                // Parcel enforces the encoded length equals the destination.
                readIntArray(first); readIntArray(second)
                if(first !== top)first.copyInto(top)
                if(second !== bottom)second.copyInto(bottom)
            }
        }
    }

    fun nativeSetInput(buttons: Int, touchX: Int, touchY: Int, touchDown: Boolean) {
        synchronized(emulator) {
            call(RoomWire.INPUT, {
                writeInt(buttons); writeInt(touchX); writeInt(touchY); writeInt(if (touchDown) 1 else 0)
            }) { }
        }
    }

    fun nativeIsBooted(): Int = synchronized(emulator) { call(RoomWire.IS_BOOTED) { readInt() } }
    internal fun exportGuestRoomSave(owner: Closeable, onLostSave: () -> Unit) = synchronized(emulator) {
        val lease = synchronized(ownership) { checkNotNull(active?.takeIf { it === owner }) }
        lease.saves.export(onLostSave) {
            callOwner(owner, RoomWire.EXPORT_SAVE) { RoomWire.readText(this) }
        }
    }

    fun exportRoomSave():String = synchronized(emulator) {
        call(RoomWire.EXPORT_SAVE) { RoomWire.readText(this) }
    }
}

internal class RoomSaveRecovery(
    private val checkDeath: () -> Unit, private val release: () -> Unit
) {
    private val confirmedDeath = CompletableFuture<Unit>()
    fun died() { confirmedDeath.complete(Unit) }

    fun export(onLostSave: () -> Unit, write: () -> String): String {
        try {
            return write()
        } catch (failure: Exception) {
            try {
                // A live service may still own the only copy of the cartridge save.
                checkDeath()
                confirmedDeath.thenRun(release).whenComplete { _, error ->
                    if (error == null) onLostSave() else failure.addSuppressed(error)
                }
            } catch (cleanup: Exception) {
                if (cleanup !== failure) failure.addSuppressed(cleanup)
            }
            throw failure
        }
    }
}

/** Private, versioned protocol; all limits apply on both sides of Binder. */
internal object RoomWire {
    const val DESCRIPTOR = "com.mpds.online.RoomEngine.v1"
    const val HELLO = IBinder.FIRST_CALL_TRANSACTION
    const val CONFIGURE = HELLO + 1
    const val BOOT = HELLO + 2
    const val DELIVER = HELLO + 3
    const val TAKE = HELLO + 4
    const val CLOSE_CARRIER = HELLO + 5
    const val STOP = HELLO + 6
    const val ERROR = HELLO + 7
    const val AUDIO = HELLO + 8
    const val FRAME = HELLO + 9
    const val FRAMEBUFFER = HELLO + 10
    const val INPUT = HELLO + 11
    const val IS_BOOTED = HELLO + 12
    const val SHUTDOWN = HELLO + 13
    const val EXPORT_SAVE = HELLO + 14
    const val CHECKPOINT_STATUS = HELLO + 15
    const val CHECKPOINT_PART = HELLO + 16
    const val TAKE_HELD_STATE = HELLO + 17
    const val CHECKPOINT_UPLOAD = HELLO + 18
    const val CHECKPOINT_MATERIALIZE = HELLO + 19
    const val CHECKPOINT_CARRIER = HELLO + 20
    const val CONFIGURE_HLE = HELLO + 21
    const val LOCAL_STOP_REQUEST = HELLO + 22
    const val LOCAL_STOP_STATUS = HELLO + 25
    const val LOCAL_STOP_FINISH_OBSERVED = HELLO + 26
    const val LOCAL_STOP_DISPOSE_OBSERVED = HELLO + 27
    const val SHUTDOWN_AFTER_DISPOSED = HELLO + 28
    const val CONFIGURE_DQ9_SOURCE_LIFECYCLE = HELLO + 29
    const val CONFIGURE_ROF_SOURCE_LIFECYCLE = HELLO + 30
    const val MPDS_FRAME_MEMORY = HELLO + 32
    const val MPDS_FRAME = HELLO + 33
    const val CAMPAIGN_FRAME = HELLO + 34
    const val CAMPAIGN_UNION_PAIR = HELLO + 35
    const val LOCAL_STATUS_VERSION = 0x01000000
    const val LOCAL_STATUS_SCOPE = 0x3
    const val LOCAL_STATUS_STALE = 0
    const val LOCAL_STATUS_NOT_LOCAL = 1
    const val LOCAL_STATUS_LOCAL = 2
    const val LOCAL_STATUS_BINDING = 0x1c
    const val LOCAL_STATUS_UNKNOWN = 0
    const val LOCAL_STATUS_BOOTING = 4
    const val LOCAL_STATUS_ACTIVE = 8
    const val LOCAL_STATUS_DISPOSING = 12
    const val LOCAL_STATUS_ABSENT = 16
    const val LOCAL_STATUS_FAILED = 0x20
    const val LOCAL_STATUS_REQUESTED = 0x40
    const val LOCAL_STATUS_CHANNEL_CLOSED = 0x80
    const val LOCAL_STATUS_HAD_SAME_NDS = 0x100
    const val LOCAL_STATUS_CALLED = 0x200
    const val LOCAL_STATUS_RETURNED_TRUE = 0x400
    const val LOCAL_STATUS_CARRIER_COMPLETE = 0x800
    const val LOCAL_STATUS_FINALIZATION_RETURNED = 0x1000
    const val LOCAL_STATUS_SKIPPED_NO_OWNER = 0x2000
    const val LOCAL_STATUS_FINISH_FAILED = 0x4000
    const val LOCAL_STATUS_OWNER_DISPOSED = 0x8000
    const val LOCAL_STATUS_CARRIER_RETIRED = 0x10000
    const val LOCAL_STATUS_RETAINED_REPORT = 0x20000
    const val LOCAL_STATUS_CLEANUP_FAILED = 0x40000

    fun localStopStatus(value:Int):Int {
        check((value ushr 24)==1 && (value and 0x00f80000)==0) { "local-status-version" }
        val scope=value and LOCAL_STATUS_SCOPE
        check(scope in LOCAL_STATUS_STALE..LOCAL_STATUS_LOCAL) { "local-status-scope" }
        if(scope!=LOCAL_STATUS_LOCAL)check(value==(LOCAL_STATUS_VERSION or scope)) { "local-status-flags" }
        else {
            check((value and LOCAL_STATUS_BINDING) in listOf(LOCAL_STATUS_UNKNOWN,LOCAL_STATUS_BOOTING,
                LOCAL_STATUS_ACTIVE,LOCAL_STATUS_DISPOSING,LOCAL_STATUS_ABSENT)) { "local-status-binding" }
            if((value and LOCAL_STATUS_FINALIZATION_RETURNED)!=0)
                check((value and 0xf00)==0xf00) { "local-status-finalization" }
            // A retained report keeps the actual known binding, including UNKNOWN
            // if no native owner was stamped. It is never eligible for activation.
        }
        return value // Factual observations only, never a retirement-success decoder.
    }
    fun localStopObservation(result:Int,invocationId:Long,status:Int):RoomEngine.LocalStopObservation {
        check(result in -3..1&&invocationId>=0) { "local-observation-shape" }
        if(result==1||result== -2)check(invocationId>0) { "local-observation-invocation" }
        return RoomEngine.LocalStopObservation(result,invocationId,localStopStatus(status))
    }
    fun readLocalStopObservation(parcel:Parcel):RoomEngine.LocalStopObservation =
        localStopObservation(parcel.readInt(),parcel.readLong(),parcel.readInt())
    fun writeLocalStopObservation(parcel:Parcel,values:LongArray) {
        check(values.size==3&&values[0] in -3L..1L&&values[2] in 0L..Int.MAX_VALUE.toLong()) { "local-observation-shape" }
        val observed=localStopObservation(values[0].toInt(),values[1],values[2].toInt())
        parcel.writeInt(observed.result);parcel.writeLong(observed.invocationId);parcel.writeInt(observed.status)
    }
    const val PIXELS = 256 * 192
    const val MAX_PACKET = 1024 * 1024 // Native RoomCarrier::MaxPacket
    const val PACKET_CHUNK = 64 * 1024
    const val MORE = 2
    const val MAX_AUDIO_PAIRS = 4096
    const val MAX_TEXT = 4096
    const val MAX_REQUEST = 96 * 1024
    const val MAX_REPLY = 400 * 1024 // two 196608-byte screens plus Parcel framing

    fun writeText(parcel: Parcel, value: String) {
        require(value.length <= MAX_TEXT) { "Room text too large" }
        parcel.writeString(value)
    }

    fun readText(parcel: Parcel): String = requireNotNull(parcel.readString()).also {
        require(it.length <= MAX_TEXT) { "Room text too large" }
    }
}
