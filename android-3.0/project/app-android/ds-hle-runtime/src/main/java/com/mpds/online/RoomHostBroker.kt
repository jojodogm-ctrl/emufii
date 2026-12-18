package com.mpds.online

import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/** The native broker consumes SDK records, never DS game data or ROM bytes.
 * One serial owner drives pump; framing callbacks only admit bounded chunks. */
internal class RoomHostBroker(players:Int, coordinatedSnapshots:Boolean=false, sdkBlocks:Boolean=false,
    nativeMp:Boolean=false, coordinatedRf:Boolean=false, dq9SourceLifecycle:Boolean=false,
    rofSourceLifecycle:Boolean=false, sharingLead:Int=0) : Closeable {
    init {
        require(!sdkBlocks || !coordinatedSnapshots)
        require(sharingLead==0 || sharingLead in 2..64 && players in 2..4 && !sdkBlocks && !nativeMp && !coordinatedSnapshots &&
            !coordinatedRf && !dq9SourceLifecycle && !rofSourceLifecycle)
        require(!nativeMp || !sdkBlocks && !coordinatedSnapshots && !coordinatedRf)
        require(!dq9SourceLifecycle || players==2 && !nativeMp && !sdkBlocks && !coordinatedSnapshots && !coordinatedRf)
        require(!rofSourceLifecycle || RoomHlePolicy.rofSourceLifecycleEnabled && players==2 &&
            !nativeMp && !sdkBlocks && !coordinatedSnapshots && !coordinatedRf && !dq9SourceLifecycle)
    }
    private val maximumControl=if(nativeMp||dq9SourceLifecycle||rofSourceLifecycle)32768 else if(coordinatedRf)2048 else 1024
    private val ticket=(if(rofSourceLifecycle)HostBrokerBridge.createRofSourceLifecycle(players,0)
        else if(dq9SourceLifecycle)HostBrokerBridge.createDq9SourceLifecycle(players,0)
        else if(sharingLead!=0)HostBrokerBridge.createSharingPipeline(players,0,sharingLead)
        else if(nativeMp)HostBrokerBridge.createNativeMp(players,0)else if(coordinatedRf)HostBrokerBridge.createCoordinatedRf(players,0)else if(sdkBlocks) HostBrokerBridge.createSdkBlocks(players,0,40)
        else HostBrokerBridge.create(players,0,coordinatedSnapshots)).also {check(it>0){"host-broker-init"}}
    private val stopped=AtomicBoolean(false)
    private val peers=linkedMapOf<Long,Peer>()
    internal inner class Peer internal constructor(val id:Long,private val send:(ByteArray)->Boolean) : Closeable {
        private val input=RoomControlFrames(maximumControl)
        internal var traffic: MpdsTraffic.Channel? = null
        // Diagnostic only: broker turnaround for this peer's WM control requests.
        internal val timing=RoomControlTiming("host-peer$id")
        internal var pressureSince=0L
        private var closed=false
        @Synchronized fun receive(bytes:ByteArray):Boolean = !closed&&!stopped.get()&&input.offer(bytes)
        internal fun input()=input.poll()
        internal fun output(bytes:ByteArray)=send(RoomControlFrames.encode(bytes,maximumControl))
        internal fun drained()=input.drained()
        override fun close()=synchronized(this@RoomHostBroker) {
            if(closed)return@synchronized
            closed=true;input.close();peers.remove(id)
            if(!stopped.get())check(HostBrokerBridge.detach(ticket,id)){"host-broker-detach"}
        }
    }
    @Synchronized fun attach(send:(ByteArray)->Boolean):Peer {
        check(!stopped.get())
        val handle=HostBrokerBridge.attach(ticket);check(handle>0&&!peers.containsKey(handle)){"host-broker-capacity"}
        return Peer(handle,send).also {peers[handle]=it}
    }
    @Synchronized fun bindAbmpDownloadBulk(host: Peer, guest: Peer, parentRomSha256: String) {
        check(!stopped.get() && peers.size == 2 && host !== guest &&
            peers[host.id] === host && peers[guest.id] === guest)
        check(HostBrokerBridge.bindAbmpDownloadBulk(ticket, host.id, guest.id, parentRomSha256)) {
            "host-broker-abmp-bind"
        }
    }

    private fun flush() {
        for(peer in peers.values.toList()) for(index in 0 until 128) {
            val bytes=HostBrokerBridge.peek(ticket,peer.id) ?: break
            peer.timing.reply(bytes) { "pumpGapMs=$lastPumpGapMs" }
            // Keep native output until complete framed bytes were admitted. A full carrier
            // queue is retried on later pumps, for as long as the guest tolerates its own.
            if(!peer.output(bytes)) {
                val now=System.nanoTime();if(peer.pressureSince==0L)peer.pressureSince=now
                check(now-peer.pressureSince<5_000_000_000L){"host-broker-output-refused"}
                break
            }
            peer.pressureSince=0L
            check(HostBrokerBridge.pop(ticket,peer.id)){"host-broker-output-pop"}
            peer.traffic?.control(true, bytes[0].toInt() and 255, bytes.size)
        }
    }
    private var lastPumpMs=0L
    private var lastPumpGapMs=0L
    @Synchronized fun pump(nowMs:Long=System.nanoTime()/1_000_000) {
        check(!stopped.get())
        if(lastPumpMs!=0L)lastPumpGapMs=nowMs-lastPumpMs
        lastPumpMs=nowMs
        check(HostBrokerBridge.tick(ticket,nowMs)){"host-broker-tick"};flush()
        for(peer in peers.values.toList()) for(index in 0 until 128) {
            val bytes=peer.input() ?: break
            peer.timing.request(bytes)
            check(HostBrokerBridge.receive(ticket,peer.id,bytes,nowMs)){"host-broker-input"}
            peer.traffic?.control(false, bytes[0].toInt() and 255, bytes.size)
            flush()
        }
        check(!HostBrokerBridge.failed(ticket)){"host-broker-failed"}
    }
    @Synchronized fun snapshotBegin(operation:Long):Int {
        require(operation!=0L);pump()
        if(peers.values.any {!it.drained()})return 1
        return HostBrokerBridge.snapshotStatus(ticket,operation,0)
    }
    @Synchronized override fun close() {
        if(!stopped.compareAndSet(false,true))return
        peers.values.toList().forEach {it.close()};peers.clear();HostBrokerBridge.close(ticket)
    }
}
