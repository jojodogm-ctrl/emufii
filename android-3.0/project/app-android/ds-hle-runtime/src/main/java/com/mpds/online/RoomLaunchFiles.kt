package com.mpds.online

import java.io.Closeable
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
import java.util.Comparator
import java.util.concurrent.atomic.AtomicBoolean

/** Fresh private inputs for one round. The staged cartridge and
 * player saves are never modified. Lifetime must exceed the native process. */
internal class RoomLaunchFiles private constructor(val directory:File) : Closeable {
    private val closed=AtomicBoolean(false)
    override fun close() {
        if(!closed.compareAndSet(false,true))return
        // Files.walk does not follow symlinks. Only our freshly allocated tree.
        Files.walk(directory.toPath()).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }
    companion object {
        fun stage(admission:RoomInvitation.Admission,assets:RoomAssetReceiver.Assets,
                  names:List<String>,emblems:List<String?>?,personalSave:ByteArray?,
                  privateRoot:File,checkCurrent:()->Unit):RoomLaunchFiles {
            fun active() { checkCurrent();check(admission.isCurrent() && assets.isCurrent()) }
            active();require(privateRoot.isDirectory)
            val result=RoomLaunchFiles(Files.createTempDirectory(privateRoot.toPath(),"room-launch-").toFile())
            try {
                val room=admission.room
                val seat=RoomInvitation.number(room["seat"]).toInt()
                val expected=RoomAssetManifest.entries(admission,host=seat==1)
                require(assets.files.keys == expected.map { it.kind }.toSet() && assets.manifest.size == expected.size)
                require(expected.zip(assets.manifest).all { (entry, actual) ->
                    actual == entry || seat == 2 && actual == RoomAssetManifest.partnerCartridge(room, entry)
                })
                for(entry in assets.manifest) {
                    active()
                    val source=assets.files.getValue(entry.kind).toPath()
                    require(Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS))
                    val target=File(result.directory,"game.nds")
                    val digest=MessageDigest.getInstance("SHA-256");var total=0L
                    Files.newInputStream(source).use { input -> target.outputStream().use { output ->
                        val buffer=ByteArray(65536)
                        while(true) {
                            active();val n=input.read(buffer);if(n<0)break
                            total+=n;check(total<=entry.bytes)
                            digest.update(buffer,0,n);output.write(buffer,0,n)
                        }
                    } }
                    check(total==entry.bytes && RoomInvitation.hex(digest.digest())==entry.sha256)
                }
                RoomPlayerProfile.files(room,names,emblems).forEach { (name,bytes) ->
                    try { active();File(result.directory,name).writeBytes(bytes) } finally { bytes.fill(0) }
                }
                personalSave?.let { active();File(result.directory,"player.sav").writeBytes(it) }
                active();return result
            } catch(error:Throwable) {
                try { result.close() } catch(cleanup:Throwable) { error.addSuppressed(cleanup) }
                throw error
            }
        }
    }
}
