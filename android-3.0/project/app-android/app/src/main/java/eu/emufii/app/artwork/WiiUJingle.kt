package eu.emufii.app.artwork

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import eu.emufii.app.library.Rom
import okio.buffer
import okio.source
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object WiiUJingle {
    private const val SAMPLE_RATE = 48000
    private const val BYTES_PER_FRAME = 4
    private const val HEADER_SIZE = 8
    const val MAX_BOOT_SOUND_BYTES = HEADER_SIZE + SAMPLE_RATE * 20 * BYTES_PER_FRAME

    fun extract(context: Context, rom: Rom, output: OutputStream): Boolean {
        val resolver = context.contentResolver
        val sound = when (rom.filename.substringAfterLast('.').lowercase()) {
            "wua" -> {
                val fd = resolver.openFileDescriptor(rom.uri, "r") ?: return false
                ParcelFileDescriptor.AutoCloseInputStream(fd).use { WiiUArchive.bootSound(it.channel) }
            }
            "rpx" -> {
                val uri = bootSoundUri(context, rom.uri) ?: return false
                resolver.openInputStream(uri)?.source()?.buffer()?.use { source ->
                    if (source.request(MAX_BOOT_SOUND_BYTES + 1L)) null else source.readByteArray()
                }
            }
            else -> null
        } ?: return false
        val wav = decodeBootSound(sound) ?: return false
        output.write(wav)
        return true
    }

    private fun bootSoundUri(context: Context, rpx: Uri): Uri? {
        if (rpx.scheme == ContentResolver.SCHEME_FILE) {
            val code = rpx.path?.let { File(it).parentFile } ?: return null
            if (!code.name.equals("code", true)) return null
            return File(code.parentFile, "meta/bootSound.btsnd").takeIf { it.isFile }?.let { Uri.fromFile(it) }
        }
        if (!DocumentsContract.isTreeUri(rpx) || !DocumentsContract.isDocumentUri(context, rpx)) return null
        val resolver = context.contentResolver
        // Document IDs are opaque. Use the provider's ancestry within the user's folder grant.
        val path = DocumentsContract.findDocumentPath(resolver, rpx)?.path ?: return null
        if (path.size < 3 || path.last() != DocumentsContract.getDocumentId(rpx)) return null
        val codeUri = DocumentsContract.buildDocumentUriUsingTree(rpx, path[path.lastIndex - 1])
        val codeName = resolver.query(codeUri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        if (!codeName.equals("code", true)) return null
        val meta = child(resolver, rpx, path[path.lastIndex - 2], "meta") ?: return null
        val sound = child(resolver, rpx, meta, "bootSound.btsnd") ?: return null
        return DocumentsContract.buildDocumentUriUsingTree(rpx, sound)
    }

    private fun child(resolver: ContentResolver, tree: Uri, parentId: String, name: String): String? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
        resolver.query(children, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                if (name.equals(cursor.getString(1), true)) return cursor.getString(0)
            }
        }
        return null
    }

    internal fun decodeBootSound(sound: ByteArray): ByteArray? {
        val pcmSize = sound.size - HEADER_SIZE
        if (sound.size > MAX_BOOT_SOUND_BYTES || pcmSize < BYTES_PER_FRAME || pcmSize % BYTES_PER_FRAME != 0) return null
        val src = ByteBuffer.wrap(sound).order(ByteOrder.BIG_ENDIAN)
        val type = src.int
        if (type != 0 && type != 2) return null
        // Play looping menu sounds once so the community track can follow.
        if (src.int >= pcmSize / BYTES_PER_FRAME) return null
        val wav = ByteBuffer.allocate(44 + pcmSize).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36 + pcmSize)
        wav.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16).putShort(1).putShort(2)
        wav.putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * BYTES_PER_FRAME).putShort(BYTES_PER_FRAME.toShort()).putShort(16)
        wav.put("data".toByteArray(Charsets.US_ASCII)).putInt(pcmSize)
        wav.asShortBuffer().put(src.asShortBuffer())
        return wav.array()
    }
}
