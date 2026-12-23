package eu.emufii.app.retro

import android.content.Context
import android.net.Uri
import eu.emufii.app.library.Console
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

internal object LinkFirmware {
    private const val BIOS = "fd2547724b505f487e6dcb29ec2ecff3af35a841a77ab2e85fd87350abd36570"

    fun read(input: InputStream): ByteArray {
        val bytes = ByteArray(16384)
        DataInputStream(input).readFully(bytes)
        require(input.read() == -1)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        require(digest.joinToString("") { "%02x".format(it) } == BIOS)
        return bytes
    }
}

internal class LinkFiles(private val context: Context, private val console: Console) {
    fun cartridge(uri: Uri, name: String?, game: LinkGame, host: Boolean): ByteArray? {
        val temp = if (host) File.createTempFile("retro-link-", ".rom", context.cacheDir) else null
        return try {
            val actual = checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                temp?.outputStream().use { output ->
                    LinkCartridge.read(input, console, name ?: uri.lastPathSegment.orEmpty(), context.cacheDir, output)
                }
            }
            require(game.id == actual)
            temp?.readBytes()
        } finally {
            temp?.delete()
        }
    }

    fun <T> read(uri: Uri, load: (InputStream) -> T): T {
        require(uri.scheme == "content")
        return checkNotNull(context.contentResolver.openInputStream(uri)).use(load)
    }

    fun export(uri: Uri, original: Uri, bytes: ByteArray) {
        require(uri != original && uri.scheme == "content")
        val resolver = context.contentResolver
        checkNotNull(resolver.openFileDescriptor(uri, "rw")).use { file ->
            require(file.statSize == 0L)
            android.os.ParcelFileDescriptor.AutoCloseOutputStream(file).use { it.write(bytes) }
        }
        val copy = ByteArray(bytes.size)
        try {
            read(uri) {
                DataInputStream(it).readFully(copy)
                check(it.read() == -1 && bytes.contentEquals(copy))
            }
        } finally {
            copy.fill(0)
        }
    }
}
