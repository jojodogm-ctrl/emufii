package eu.emufii.app.artwork

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import com.mpds.online.NativeBridge
import eu.emufii.app.library.NdsArchive
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.InputStream

/** Runs exclusively in the jingle service's process. The DS core owns one console per process. */
internal object DsJingle {
    private const val MAX_CART_BYTES = 512L * 1024 * 1024
    private val cartSizes = 512L..MAX_CART_BYTES

    init {
        System.loadLibrary("emufii_retro")
    }

    fun capture(context: Context, uri: Uri, filename: String): ByteArray? {
        val resolver = context.contentResolver
        if (!NdsArchive.isArchive(filename)) {
            resolver.openAssetFileDescriptor(uri, "r")?.use { asset ->
                val size = asset.parcelFileDescriptor.statSize
                if (size > 0 && asset.startOffset == 0L && asset.length == size) {
                    if (size !in cartSizes) return null
                    // A grant can allow using the provider's descriptor while SELinux denies
                    // reopening its backing file. The core calls fopen on its cartridge path.
                    val canReopen = try {
                        FileInputStream(fdPath(asset.parcelFileDescriptor)).use { true }
                    } catch (_: FileNotFoundException) {
                        false
                    }
                    if (canReopen) return boot(asset.parcelFileDescriptor)
                }
                return asset.createInputStream().use { stageAndBoot(context, it) }
            }
            return null
        }
        return resolver.openInputStream(uri)?.use { archive ->
            NdsArchive.openRom(archive)?.use { stageAndBoot(context, it) }
        }
    }

    // Pipes, ZIP entries and sliced assets need a seekable cartridge for melon's direct boot.
    private fun stageAndBoot(context: Context, source: InputStream): ByteArray? {
        val temp = File.createTempFile("ds-jingle-", ".nds", context.cacheDir)
        try {
            ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_WRITE).use { cart ->
                // Keep only the descriptor. Android reclaims the file even if the service is killed.
                check(temp.delete())
                val buffer = ByteArray(64 * 1024)
                var bytes = 0L
                FileOutputStream(fdPath(cart)).use { output ->
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        bytes += count
                        if (bytes > MAX_CART_BYTES) return null
                        output.write(buffer, 0, count)
                    }
                }
                return if (bytes in cartSizes) boot(cart) else null
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun boot(cart: ParcelFileDescriptor): ByteArray? {
        try {
            // Supplying only a read-only ROM path uses FreeBIOS, generated firmware and fresh RAM.
            if (NativeBridge.nativeInit(fdPath(cart), "") != 1) return null
            return captureAudio()
        } finally {
            NativeBridge.nativeStopSingleOwner()
        }
    }

    private fun fdPath(cart: ParcelFileDescriptor): String = "/proc/self/fd/${cart.fd}"

    @Keep
    private fun readFrame(stereo: ShortArray, startPressed: Boolean): Int {
        NativeBridge.nativeSetInput(if (startPressed) NativeBridge.Keys.START else 0, 0, 0, false)
        NativeBridge.nativeRunFrame()
        return NativeBridge.nativeReadSingleOwnerAudio(stereo, stereo.size / 2)
    }

    private external fun captureAudio(): ByteArray?
}
