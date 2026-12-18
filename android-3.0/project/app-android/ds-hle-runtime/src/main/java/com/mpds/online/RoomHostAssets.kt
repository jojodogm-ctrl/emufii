package com.mpds.online

import android.content.Context
import android.net.Uri
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Private immutable copy of the host's own cartridge; the supplied content URI never
 * becomes an emulator path. A guest declares the cartridge it holds: no file leaves this device. */
internal class RoomHostAssets(private val root:File,private val current:()->Unit) : Closeable {
    private val owned=mutableListOf<RoomAssetReceiver.Assets>()
    fun stage(context:Context,rom:Uri,admission:RoomInvitation.Admission):RoomAssetReceiver.Assets {
        current();val entries=RoomAssetManifest.entries(admission,host=true)
        val directory=Files.createTempDirectory(root.toPath(),"host-assets-").toFile()
        val files=entries.associate {it.kind to File(directory,it.kind+".bin")}
        val owner=RoomAssetReceiver.Assets(directory,files,entries) {
            try {current();admission.isCurrent()} catch(_:Exception){false}
        }
        try {
            for(entry in entries) {
                current()
                requireNotNull(context.contentResolver.openInputStream(rom)){"host-asset-source"}
                    .use {copyVerified(it,files.getValue(entry.kind),entry)}
            }
            owned.add(owner);return owner
        } catch(e:Throwable){owner.close();throw e}
    }
    private fun copyVerified(input:InputStream,target:File,entry:RoomAssetManifest.Entry) {
        val digest=MessageDigest.getInstance("SHA-256");var count=0L
        target.outputStream().use {out->
            val buffer=ByteArray(65536)
            while(count<entry.bytes) {
                current();val n=input.read(buffer,0,minOf(buffer.size.toLong(),entry.bytes-count).toInt())
                check(n>0){"host-asset-length"};digest.update(buffer,0,n);out.write(buffer,0,n);count+=n
            }
            check(input.read()==-1){"host-asset-length"}
        }
        current();check(count==entry.bytes&&RoomInvitation.hex(digest.digest())==entry.sha256){"host-asset-hash"}
    }
    fun confirmGuestCartridge(round:RoomGuestSession.Round,admission:RoomInvitation.Admission) {
        val entries=RoomAssetManifest.entries(admission)
        var channel:RoomGatewayChannel?=null
        val deadline=RoomAssetWire.deadlineAfter(300000)
        fun ensure(){current();round.checkCurrent();check(admission.isCurrent());
            check(System.nanoTime()<deadline&&channel?.isClosed!=true)}
        val wire=RoomAssetWire(send={bytes->ensure();channel?.send(bytes)?.get(10,TimeUnit.SECONDS)==true},ensureCurrent=::ensure)
        val timer=java.util.concurrent.Executors.newSingleThreadScheduledExecutor {Thread(it,"hle-host-assets").apply {isDaemon=true}}
        try {
            val opened=RoomGatewayChannel.openHost(round,admission,admission.assets,true,wire::push,{wire.close()})
            channel=opened
            wire.traffic = opened.traffic
            timer.scheduleWithFixedDelay({
                try{ensure();wire.writable()}catch(_:Exception){wire.close("host-asset-retired");opened.close()}
            },20,20,TimeUnit.MILLISECONDS)
            opened.ready.get(30,TimeUnit.SECONDS);ensure();wire.authenticateSender(admission.assets.capability,deadlineNanos=deadline)
            acknowledge(wire,admission.room,entries,deadline)
            val grace=System.nanoTime()+TimeUnit.SECONDS.toNanos(1)
            while(System.nanoTime()<grace||!opened.drained().get(10,TimeUnit.SECONDS)) {ensure();Thread.sleep(20)}
            ensure();check(wire.pendingBytes==0)
            wire.traffic?.confirmed()
        } finally {timer.shutdownNow();wire.close();channel?.close()}
    }
    override fun close(){owned.asReversed().forEach {it.close()};owned.clear()}

    companion object {
        /** After the mutual proof. Only a cartridge the guest already holds is acknowledged;
         * any other request ends the exchange before a single file byte is read. */
        internal fun acknowledge(wire:RoomAssetWire,room:Map<String,Any?>,entries:List<RoomAssetManifest.Entry>,deadline:Long) {
            for(entry in entries) {
                val request=wire.frame(RoomAssetWire.REQUEST,deadlineNanos=deadline)
                val held=checkNotNull(RoomAssetManifest.requestedLocalEntry(room,entry,request)){"host-asset-rom-required"}
                wire.send(RoomAssetWire.END,held.metadata(),deadline)
            }
            check(wire.read(1,deadline).contentEquals(byteArrayOf(RoomAssetWire.COMMITTED.toByte())))
            wire.traffic?.committed(false)
            check(wire.pendingBytes==0){"host-asset-trailing"}
        }
    }
}
