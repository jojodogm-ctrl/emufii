package com.mpds.online

import android.app.ActivityManager
import android.app.Application
import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

/** One native round per process. Never load this service in the activity process. */
class RoomEngineService : Service() {
    private val stopping = AtomicBoolean(false)

    private fun readMicrophone(data: Parcel): ByteArray? {
        if (data.dataAvail() == 0) return null
        val microphone = ByteArray(MicFrames.BYTES)
        data.readByteArray(microphone)
        require(data.dataAvail() == 0)
        return microphone
    }
    private val configuring = Any()
    private val admission = Semaphore(1)
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "room-native") }
    @Volatile private var ticket = 0L
    private var client: IBinder? = null
    @Volatile private var clientPid = -1
    private var roundProcess = false
    @Volatile private var observedDisposal:Pair<Long,Long>?=null
    private val clientDeath = IBinder.DeathRecipient { shutdown() }
    private val incoming = Any()
    private val outgoing = Any()
    private var inPacket: ByteArray? = null
    private var inOffset = 0
    private var inTicket = 0L
    private var inLane = 0
    private var inSource = 0
    private var outPacket: ByteArray? = null
    private var outOffset = 0
    private var outTicket = 0L
    private val frameOutput = Any()
    private var mpdsFrames: MpdsFrameMemory? = null
    private val frameTop = IntArray(RoomWire.PIXELS)
    private val frameBottom = IntArray(RoomWire.PIXELS)
    private val audioOutput = Any()
    private val audioSamples = ShortArray(RoomWire.MAX_AUDIO_PAIRS * 2)

    override fun onCreate() {
        super.onCreate()
        val processName = if (Build.VERSION.SDK_INT >= 28) Application.getProcessName()
        else (getSystemService(ACTIVITY_SERVICE) as ActivityManager).runningAppProcesses
            ?.firstOrNull { it.pid == Process.myPid() }?.processName
        roundProcess = processName == "$packageName:round"
        check(roundProcess) { "Room service requires its dedicated process" }
    }

    override fun onBind(intent: Intent): IBinder = endpoint
    override fun onUnbind(intent: Intent): Boolean { shutdown(); return false }
    override fun onDestroy() { shutdown(); super.onDestroy() }

    private fun shutdown() {
        if (!roundProcess || !stopping.compareAndSet(false, true)) return
        // Separate from both the Binder pool and emulator executor. Closing the
        // carrier must run while a blocked native boot/frame still owns its lock.
        Thread({
            try {
                synchronized(configuring) {
                    val observed=observedDisposal
                    if(observed==null||!NativeBridge.nativeValidateLocalStopDisposal(observed.first,observed.second)) {
                        // Preserve main's hard wake for ordinary/unqualified shutdown.
                        try {
                            if(ticket!=0L)NativeBridge.nativeCloseRoomCarrier(ticket)
                        } finally { NativeBridge.nativeStopSingleOwner() }
                    }
                }
            } finally {
                // Never use a PID supplied by the caller. Binder death is the
                // acknowledgement; onDestroy alone is not round isolation.
                Process.killProcess(Process.myPid())
            }
        }, "room-shutdown").start()
    }

    private fun shutdownAfterObservedDisposed(ownerTicket:Long,invocationId:Long) {
        check(roundProcess&&ownerTicket>0&&invocationId>0) { "Room disposal identity missing" }
        // Exclude a newly starting emulator operation between native validation
        // and stopping admission. Carrier traffic/status never needs this permit.
        check(admission.tryAcquire()) { "Concurrent room emulator request" }
        try { synchronized(configuring) {
            check(!stopping.get()&&ticket==ownerTicket) { "Room disposal owner mismatch" }
            check(NativeBridge.nativeValidateLocalStopDisposal(ownerTicket,invocationId)) { "Room disposal unproven" }
            check(stopping.compareAndSet(false,true)) { "Room already stopping" }
            // The actual owner reset already returned. Never run legacy Stop or
            // Finish again; onDestroy/onUnbind see stopping and cannot replay it.
            Thread({ Process.killProcess(Process.myPid()) },"room-disposed-shutdown").start()
        } } finally { admission.release() }
    }

    private fun <T> emulation(block: () -> T): T {
        // Reject extra simultaneous emulator requests instead of filling Binder
        // threads with queued frames. Carrier/audio/stop calls never take this permit.
        check(admission.tryAcquire()) { "Concurrent room emulator request" }
        try {
            return worker.submit(Callable {
                check(!stopping.get()) { "Room is stopping" }
                block()
            }).get()
        } finally { admission.release() }
    }

    private val endpoint = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            return try {
                dispatch(code, data, reply, flags)
            } catch (_: Exception) {
                // Binder's default uncaught-exception reporting can log native
                // messages containing paths. Return a bounded transport error.
                if (reply != null && flags and IBinder.FLAG_ONEWAY == 0) {
                    reply.setDataSize(0)
                    reply.setDataPosition(0)
                    reply.writeException(IllegalStateException("Room service operation failed"))
                }
                true
            }
        }

        private fun dispatch(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) { reply?.writeString(RoomWire.DESCRIPTOR); return true }
            if (code !in RoomWire.HELLO..RoomWire.CONFIGURE_HLE && code != RoomWire.LOCAL_STOP_REQUEST &&
                code !in RoomWire.LOCAL_STOP_STATUS..RoomWire.SHUTDOWN_AFTER_DISPOSED &&
                code != RoomWire.CONFIGURE_DQ9_SOURCE_LIFECYCLE && code != RoomWire.CONFIGURE_ROF_SOURCE_LIFECYCLE &&
                code != RoomWire.MPDS_FRAME_MEMORY && code != RoomWire.MPDS_FRAME &&
                !(code in RoomWire.CAMPAIGN_FRAME..RoomWire.CAMPAIGN_UNION_PAIR && BuildConfig.DEBUG && BuildConfig.TEST_HLE))
                return super.onTransact(code, data, reply, flags)
            require(data.dataSize() <= RoomWire.MAX_REQUEST) { "Room request too large" }
            data.enforceInterface(RoomWire.DESCRIPTOR)
            check(Binder.getCallingUid() == Process.myUid()) { "Room caller rejected" }
            if (code == RoomWire.HELLO) {
                synchronized(configuring) {
                    check(!stopping.get() && client == null) { "Room already claimed" }
                    check(Binder.getCallingPid() != Process.myPid()) { "Room must be remote" }
                    clientPid = Binder.getCallingPid()
                    client = requireNotNull(data.readStrongBinder())
                    client!!.linkToDeath(clientDeath, 0)
                }
                reply!!.writeNoException()
                return true
            }
            check(Binder.getCallingPid() == clientPid) { "Room lease owner mismatch" }
            if (code == RoomWire.SHUTDOWN) {
                requireNotNull(reply).writeNoException()
                shutdown()
                return true
            }
            if(code==RoomWire.SHUTDOWN_AFTER_DISPOSED) {
                val ownerTicket=data.readLong();val invocationId=data.readLong()
                shutdownAfterObservedDisposed(ownerTicket,invocationId)
                requireNotNull(reply).writeNoException()
                return true
            }
            check(!stopping.get()) { "Room is stopping" }
            val output = requireNotNull(reply)
            output.writeNoException()
            when (code) {
                RoomWire.CONFIGURE, RoomWire.CONFIGURE_HLE -> {
                    val game = data.readInt(); val boot = data.readInt()
                    val players = data.readInt(); val seat = data.readInt()
                    val ticks = data.readInt(); val language = data.readInt()
                    val epoch = RoomWire.readText(data); val nickname = RoomWire.readText(data)
                    val sha = RoomWire.readText(data); val bytes = data.readLong()
                    val save = data.readInt() != 0; val names = data.readInt() != 0
                    val generated = RoomWire.readText(data); val preparation = RoomWire.readText(data)
                    val typed = code == RoomWire.CONFIGURE_HLE
                    val adapter = if (typed) data.readInt().also { require(it in 0..7) } else 0
                    val rowJournalLead = if (typed && data.dataAvail() != 0) data.readInt() else 0
                    val abmpDownloadDigest = if (typed && data.dataAvail() != 0)
                        requireNotNull(data.createByteArray()) else null
                    require(data.dataAvail() == 0)
                    if (abmpDownloadDigest != null) {
                        require(abmpDownloadDigest.size == 32 && abmpDownloadDigest.any { it != 0.toByte() } &&
                            players == 2 && boot == 2 && adapter == RoomHlePolicy.adapterId("sdk300-dev") &&
                            game == 4 && seat in 1..2 && RoomHlePolicy.isAbmpCartridge(sha, bytes) &&
                            rowJournalLead == 0 && !save && !names &&
                            generated.isEmpty() && preparation.isEmpty())
                    }
                    require(!RoomHlePolicy.rofSourceLifecycleEnabled || game != 4 || boot != 0 ||
                        adapter != RoomHlePolicy.adapterId("sdk320-dev") ||
                        !RoomHlePolicy.rofLifecycleOwnerScope(players, seat, sha, bytes))
                    require(rowJournalLead == 0 || game == 4 && boot == 0 && adapter == 0 &&
                        RoomHlePolicy.allowsCartridgeRowJournal(rowJournalLead, sha, bytes, players))
                    output.writeLong(emulation {
                        synchronized(configuring) {
                            check(!stopping.get()) { "Room is stopping" }
                            if (boot == 1 || generated.isNotEmpty() || preparation.isNotEmpty()) return@synchronized 0L
                            if (rowJournalLead != 0 && !NativeBridge.nativeSetRoomRowJournal(rowJournalLead))
                                return@synchronized 0L
                            val configured = NativeBridge.nativeConfigureHleRoom(game, boot, players, seat, ticks, language,
                                epoch, nickname, sha, bytes, save, names, generated, preparation, adapter)
                            if (configured == 0L) return@synchronized 0L
                            ticket = configured
                            if (abmpDownloadDigest != null &&
                                !NativeBridge.nativeConfigureAbmpDownload(configured, abmpDownloadDigest))
                                return@synchronized 0L
                            configured
                        }
                    })
                }
                RoomWire.CONFIGURE_DQ9_SOURCE_LIFECYCLE -> {
                    val players=data.readInt();val seat=data.readInt()
                    val ticks=data.readInt();val language=data.readInt()
                    val epoch=RoomWire.readText(data);val nickname=RoomWire.readText(data)
                    val sha=RoomWire.readText(data);val bytes=data.readLong();val save=data.readInt()
                    require(data.dataAvail()==0 && ticks in 2..12 && save in 0..1 &&
                        RoomHlePolicy.dq9LifecycleOwnerScope(players,seat,sha,bytes))
                    output.writeLong(emulation {
                        synchronized(configuring) {
                            check(!stopping.get()) { "Room is stopping" }
                            val configured=NativeBridge.nativeConfigureDq9SourceLifecycleRoom(players,seat,ticks,language,
                                epoch,nickname,sha,bytes,save==1)
                            if(configured!=0L)ticket=configured
                            configured
                        }
                    })
                }
                RoomWire.CONFIGURE_ROF_SOURCE_LIFECYCLE -> {
                    val players = data.readInt(); val seat = data.readInt()
                    val ticks = data.readInt(); val language = data.readInt()
                    val epoch = RoomWire.readText(data); val nickname = RoomWire.readText(data)
                    val sha = RoomWire.readText(data); val bytes = data.readLong(); val save = data.readInt()
                    require(RoomHlePolicy.rofSourceLifecycleEnabled && data.dataAvail() == 0 &&
                        ticks in 2..12 && save in 0..1 &&
                        RoomHlePolicy.rofLifecycleOwnerScope(players, seat, sha, bytes))
                    output.writeLong(emulation {
                        synchronized(configuring) {
                            check(!stopping.get()) { "Room is stopping" }
                            val configured = NativeBridge.nativeConfigureRofSourceLifecycleRoom(players, seat, ticks,
                                language, epoch, nickname, sha, bytes, save == 1)
                            if (configured != 0L) ticket = configured
                            configured
                        }
                    })
                }
                RoomWire.BOOT -> {
                    val id = data.readLong(); val directory = RoomWire.readText(data)
                    output.writeInt(emulation { NativeBridge.nativeBootRoom(id, directory) })
                }
                RoomWire.DELIVER -> {
                    val id = data.readLong(); val lane = data.readInt(); val source = data.readInt()
                    val total = data.readInt(); val offset = data.readInt()
                    require(total in 0..RoomWire.MAX_PACKET && offset in 0..total)
                    val bytes = requireNotNull(data.createByteArray())
                    require(bytes.size == minOf(RoomWire.PACKET_CHUNK, total - offset))
                    synchronized(incoming) {
                        if (offset == 0) {
                            inPacket = ByteArray(total); inOffset = 0
                            inTicket = id; inLane = lane; inSource = source
                        }
                        val packet = checkNotNull(inPacket)
                        check(id == inTicket && lane == inLane && source == inSource &&
                            offset == inOffset && total == packet.size)
                        bytes.copyInto(packet, offset)
                        inOffset += bytes.size
                        if (inOffset == total) {
                            inPacket = null
                            output.writeInt(NativeBridge.nativeDeliverRoomPacket(id, lane, source, packet))
                        } else output.writeInt(RoomWire.MORE)
                    }
                }
                RoomWire.TAKE -> {
                    val id = data.readLong(); val offset = data.readInt()
                    synchronized(outgoing) {
                        if (offset == 0) {
                            outPacket = NativeBridge.nativeTakeRoomPacket(id)
                            outTicket = id; outOffset = 0
                        }
                        val packet = outPacket
                        if (packet == null) {
                            check(offset == 0)
                            output.writeInt(-1)
                        } else {
                            check(packet.size in 2..RoomWire.MAX_PACKET + 2 &&
                                id == outTicket && offset == outOffset && offset < packet.size)
                            val size = minOf(RoomWire.PACKET_CHUNK, packet.size - offset)
                            output.writeInt(packet.size)
                            output.writeByteArray(packet, offset, size)
                            outOffset += size
                            if (outOffset == packet.size) outPacket = null
                        }
                    }
                }
                RoomWire.LOCAL_STOP_REQUEST -> output.writeInt(NativeBridge.nativeRequestSingleOwnerStop(data.readLong()))
                // Pure carrier status must remain observable during a blocked frame.
                RoomWire.LOCAL_STOP_STATUS -> output.writeInt(NativeBridge.nativeQueryLocalStopStatus(data.readLong()))
                RoomWire.LOCAL_STOP_FINISH_OBSERVED -> {
                    val owner=data.readLong();val hard=data.readInt().also {require(it in 0..1)}!=0
                    val expected=data.readLong()
                    RoomWire.writeLocalStopObservation(output,emulation {
                        NativeBridge.nativeFinishSingleOwnerStopObserved(owner,hard,expected)
                    })
                }
                RoomWire.LOCAL_STOP_DISPOSE_OBSERVED -> {
                    val owner=data.readLong();val expected=data.readLong()
                    val values=emulation { synchronized(configuring) {
                        val received=NativeBridge.nativeDisposeLocalStopOwnerObserved(owner,expected)
                        check(received.size==3&&received[0] in -3L..1L&&received[2] in 0L..Int.MAX_VALUE.toLong()) { "local-observation-shape" }
                        val proof=RoomWire.localStopObservation(received[0].toInt(),received[1],received[2].toInt())
                        if(proof.ownerDisposed(expected))observedDisposal=Pair(owner,expected)
                        received
                    } }
                    RoomWire.writeLocalStopObservation(output,values)
                }
                RoomWire.CLOSE_CARRIER -> NativeBridge.nativeCloseRoomCarrier(data.readLong())
                RoomWire.CHECKPOINT_STATUS -> {
                    val id=data.readLong();val action=data.readInt()
                    val operation=RoomWire.readText(data);val incarnation=RoomWire.readText(data)
                    val mask=data.readInt();val accounted=data.readInt()
                    require(action in 0..10 && mask in 0..255 && accounted in 0..1)
                    output.writeInt(emulation { NativeBridge.nativeCheckpointStatus(id,action,operation,incarnation,mask,accounted==1) })
                }
                RoomWire.CHECKPOINT_PART -> {
                    val id=data.readLong();val operation=RoomWire.readText(data);val incarnation=RoomWire.readText(data)
                    val component=data.readInt();val offset=data.readInt()
                    require(component in 0..6 && offset>=0)
                    output.writeByteArray(emulation { NativeBridge.nativeCheckpointPart(id,operation,incarnation,component,offset) })
                }
                RoomWire.TAKE_HELD_STATE -> {
                    val id=data.readLong()
                    synchronized(incoming) { output.writeByteArray(NativeBridge.nativeTakeHeldRoomState(id)) }
                }
                RoomWire.CHECKPOINT_UPLOAD -> {
                    val id=data.readLong();val operation=RoomWire.readText(data);val fresh=RoomWire.readText(data)
                    val captured=RoomWire.readText(data);val component=data.readInt();val total=data.readInt();val offset=data.readInt()
                    val bytes=requireNotNull(data.createByteArray())
                    require(component in 0..5&&total>=0&&offset in 0..total&&bytes.size<=RoomWire.PACKET_CHUNK)
                    try{output.writeInt(emulation { NativeBridge.nativeCheckpointUpload(id,operation,fresh,captured,component,total,offset,bytes) })}
                    finally{bytes.fill(0)}
                }
                RoomWire.CHECKPOINT_MATERIALIZE -> {
                    val id=data.readLong();val operation=RoomWire.readText(data);val fresh=RoomWire.readText(data);val captured=RoomWire.readText(data)
                    val endpoint=RoomWire.readText(data);val frame=data.readLong();require(frame in 0..4294967295L)
                    output.writeInt(emulation { NativeBridge.nativeCheckpointMaterialize(id,operation,fresh,captured,endpoint,frame) })
                }
                RoomWire.CHECKPOINT_CARRIER -> {
                    val id=data.readLong();val operation=RoomWire.readText(data);val fresh=RoomWire.readText(data)
                    output.writeLong(emulation { NativeBridge.nativeCheckpointNewCarrier(id,operation,fresh) })
                }
                RoomWire.STOP -> synchronized(configuring) {
                    try {
                        if(ticket!=0L)NativeBridge.nativeCloseRoomCarrier(ticket)
                    } finally { NativeBridge.nativeStopSingleOwner() }
                }
                RoomWire.ERROR -> RoomWire.writeText(output, emulation { NativeBridge.nativeSingleOwnerError() })
                RoomWire.AUDIO -> {
                    val maximum = data.readInt()
                    require(maximum in 0..RoomWire.MAX_AUDIO_PAIRS)
                    synchronized(audioOutput) {
                        val pairs = NativeBridge.nativeReadSingleOwnerAudio(audioSamples, maximum)
                        check(pairs in 0..maximum)
                        output.writeInt(pairs)
                        repeat(pairs * 2) { output.writeInt(audioSamples[it].toInt()) }
                    }
                }
                RoomWire.MPDS_FRAME_MEMORY -> synchronized(frameOutput) {
                    require(data.dataAvail() == 0)
                    check(ticket != 0L)
                    val memory = mpdsFrames ?: MpdsFrameMemory.create()?.also { mpdsFrames = it }
                    output.writeInt(if (memory == null) 0 else 1)
                    memory?.writeHandle(output)
                }
                RoomWire.MPDS_FRAME -> synchronized(frameOutput) {
                    val memory = checkNotNull(mpdsFrames)
                    val buttons = data.readInt()
                    val x = data.readInt()
                    val y = data.readInt()
                    val down = data.readInt() != 0
                    val counters = if (data.dataAvail() == 0) null else when (data.readInt()) {
                        0 -> null
                        1 -> { require(BuildConfig.DEBUG && BuildConfig.TEST_HLE); LongArray(8) }
                        else -> error("Invalid frame options")
                    }
                    val microphone = readMicrophone(data)
                    val ready = emulation {
                        if (NativeBridge.nativeIsBooted() == 0) false else {
                            NativeBridge.nativeSetInput(buttons, x, y, down)
                            NativeBridge.runFrame(microphone)
                            check(NativeBridge.nativeIsBooted() == 1) { "native-frame-stopped" }
                            NativeBridge.nativeGetFramebuffer(frameTop, frameBottom)
                            counters == null || NativeBridge.nativeReadCampaignFrame(counters)
                        }
                    }
                    if (ready) memory.write(frameTop, frameBottom)
                    output.writeInt(if (ready) 1 else 0)
                    if (ready && counters != null) output.writeLongArray(counters)
                }
                RoomWire.FRAME -> {
                    val microphone = readMicrophone(data)
                    emulation { NativeBridge.runFrame(microphone) }
                }
                RoomWire.CAMPAIGN_UNION_PAIR -> {
                    require(data.dataAvail() == 0)
                    output.writeInt(emulation { NativeBridge.nativeCampaignUnionPair() })
                }
                RoomWire.CAMPAIGN_FRAME -> {
                    require(data.dataAvail() == 0)
                    val counters = LongArray(8)
                    val ready = emulation { NativeBridge.nativeReadCampaignFrame(counters) }
                    output.writeInt(if (ready) 1 else 0)
                    if (ready) output.writeLongArray(counters)
                }
                RoomWire.FRAMEBUFFER -> {
                    synchronized(frameOutput) {
                        emulation { NativeBridge.nativeGetFramebuffer(frameTop, frameBottom) }
                        output.writeIntArray(frameTop); output.writeIntArray(frameBottom)
                    }
                }
                RoomWire.INPUT -> {
                    val buttons = data.readInt(); val x = data.readInt(); val y = data.readInt()
                    val down = data.readInt() != 0
                    emulation { NativeBridge.nativeSetInput(buttons, x, y, down) }
                }
                RoomWire.IS_BOOTED -> output.writeInt(emulation { NativeBridge.nativeIsBooted() })
                RoomWire.EXPORT_SAVE -> {
                    // Destination is chosen here, never supplied by a peer or Binder caller.
                    val saves=java.io.File(filesDir,"gold-hle/saves").apply { check(isDirectory || mkdirs()) }
                    val destination=java.io.File(saves,"cartridge-${System.currentTimeMillis()}-${java.util.UUID.randomUUID()}.pending")
                    val result=emulation { NativeBridge.nativeExportRoomSave(destination.absolutePath) }
                    check(result>=0) { "Cartridge save export failed" }
                    val complete=java.io.File(saves,destination.nameWithoutExtension+".sav")
                    if(result>0)java.nio.file.Files.move(destination.toPath(),complete.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                    RoomWire.writeText(output,if(result>0)complete.absolutePath else "")
                }
            }
            check(output.dataSize() <= RoomWire.MAX_REPLY) { "Room reply too large" }
            return true
        }
    }
}
