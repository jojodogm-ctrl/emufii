package eu.emufii.app.artwork

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import eu.emufii.app.retro.prepareDolphinSys
import java.io.File
import java.io.IOException
import java.nio.file.Files

private const val WORK_DIRECTORY = "gamecube-jingle"

/** Called after the worker has finished, including when Android terminates a cancelled capture. */
internal fun clearGameCubeJingleWork(context: Context) {
    val root = File(context.cacheDir, WORK_DIRECTORY)
    File(root, "boot.gcm").delete()
    File(root, "staging").delete()
    File(root, "User").deleteRecursively()
    File(root, "Cache").deleteRecursively()
}

internal object GameCubeJingle {
    init {
        System.loadLibrary("emufii_retro")
    }

    fun capture(context: Context, uri: Uri): ByteArray? {
        clearGameCubeJingleWork(context)
        val root = File(context.cacheDir, WORK_DIRECTORY)
        val sys = prepareDolphinSys(context, root)
        val user = File(root, "User")
        // Dolphin recognizes compressed and plain discs by their header, but requires a disc suffix.
        val disc = File(root, "boot.gcm")
        if (!user.mkdir()) return null
        try {
            return context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { asset ->
                val fd = asset.parcelFileDescriptor
                val boot = { captureNative(disc.path, user.path, sys.path) }
                if (asset.startOffset == 0L && fd.statSize > 0L && asset.length == fd.statSize &&
                    linkDisc(fd, disc)) boot() else stageAndBoot(asset, disc, boot)
            }
        } finally {
            clearGameCubeJingleWork(context)
        }
    }

    private fun linkDisc(fd: ParcelFileDescriptor, disc: File): Boolean {
        return try {
            Files.createSymbolicLink(disc.toPath(), File("/proc/self/fd/${fd.fd}").toPath())
            // Some providers grant an open descriptor while denying a fresh open of its backing file.
            disc.inputStream().use { true }
        } catch (_: IOException) {
            Files.deleteIfExists(disc.toPath())
            false
        }
    }

    private fun stageAndBoot(asset: AssetFileDescriptor, disc: File, boot: () -> ByteArray?): ByteArray? {
        val directory = requireNotNull(disc.parentFile)
        val maxBytes = minOf(2L shl 30, directory.usableSpace - (64L shl 20))
        if (maxBytes <= 0 || asset.length > maxBytes) return null
        val temp = File(directory, "staging")
        val mode = ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE
        return ParcelFileDescriptor.open(temp, mode).use { fd ->
            // Scrolling away kills the worker. The OS then frees even a partially copied disc.
            Files.delete(temp.toPath())
            if (!linkDisc(fd, disc)) return null
            asset.createInputStream().use { source ->
                disc.outputStream().use { out ->
                    val buffer = ByteArray(128 * 1024)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count == -1) break
                        total += count
                        if (total > maxBytes) return null
                        out.write(buffer, 0, count)
                    }
                    if (total == 0L) return null
                }
            }
            boot()
        }
    }

    @Keep private external fun captureNative(gamePath: String, userPath: String, sysPath: String): ByteArray?
}
