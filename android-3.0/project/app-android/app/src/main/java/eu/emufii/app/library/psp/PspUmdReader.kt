package eu.emufii.app.library.psp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import eu.emufii.app.psp.PpssppGameProfile
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

data class PspData(
    val icon: Bitmap?,
    val title: String?,
    val discId: String?,
    val homebrew: Boolean = false,
    val recognised: Boolean = false
)

class PspUmdReader(private val context: Context) {

    private companion object {
        val ICON_PATH = listOf("PSP_GAME", "ICON0.PNG")
        val SFO_PATH = listOf("PSP_GAME", "PARAM.SFO")

        const val PBP_MAGIC = 0x50425000

        const val PBP_SFO_AT = 0x08
        const val PBP_ICON_AT = 0x0C

        const val MAX_ICON = 512 * 1024
        const val MAX_SFO = 64 * 1024

        /** 144x80 icons are drawn unsmoothed by the grid, so upscale once here. */
        const val UPSCALE = 3
    }

    fun read(uri: Uri, chd: Boolean = false): PspData = withSource(uri) { source ->
        if (chd) return@withSource UmdIso.fromChd(source)?.let(::isoPayload)?.let { decode(it, pbp = false) }
        pbpPayload(source)?.let { decode(it, pbp = true) } ?: isoPayload(source)?.let { decode(it, pbp = false) }
    } ?: empty

    fun pbpSfo(uri: Uri): ByteArray? = withSource(uri) { source -> pbpPayload(source, withIcon = false)?.sfo }

    private fun <T> withSource(uri: Uri, block: (UmdIso.Source) -> T?): T? = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).channel.use { channel ->
                val source = UmdIso.Source { offset, length -> readAt(channel, offset, length) }
                block(source)
            }
        }
    }.getOrNull()

    private val empty get() = PspData(null, null, null)

    private data class Payload(val sfo: ByteArray?, val icon: ByteArray?)

    private fun decode(payload: Payload, pbp: Boolean): PspData {
        val fields = payload.sfo?.let { ParamSfo.read(it, includeDiscTotal = pbp) }.orEmpty()
        val bitmap = payload.icon?.let { bytes ->
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let(::upscale)
        }
        // `PARAM.SFO` titles often contain line breaks.
        val title = fields["TITLE"]
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val id = fields["DISC_ID"]?.filter { it.isLetterOrDigit() }?.takeIf { it.isNotBlank() }

        return PspData(
            icon = bitmap,
            title = title,
            discId = id,
            homebrew = pbp && fields.isNotEmpty() && PpssppGameProfile.usesHomebrewId(fields),
            recognised = true
        )
    }

    private fun upscale(bitmap: Bitmap): Bitmap {
        val w = bitmap.width * UPSCALE
        val h = bitmap.height * UPSCALE
        if (w <= 0 || h <= 0 || w > 2048 || h > 2048) return bitmap
        return runCatching { Bitmap.createScaledBitmap(bitmap, w, h, true) }.getOrDefault(bitmap)
    }

    private fun isoPayload(source: UmdIso.Source): Payload? {
        val icon = UmdIso.find(source, ICON_PATH)
        val sfo = UmdIso.find(source, SFO_PATH)
        if (icon == null && sfo == null) return null
        return Payload(
            sfo = sfo?.let { source.read(it.offset, minOf(it.size, MAX_SFO)) },
            icon = icon?.let { source.read(it.offset, minOf(it.size, MAX_ICON)) }
        )
    }

    private fun pbpPayload(source: UmdIso.Source, withIcon: Boolean = true): Payload? {
        val header = source.read(0, 40) ?: return null
        if (header.size < 40) return null
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.getInt(0) != PBP_MAGIC) return null

        fun slice(at: Int): ByteArray? {
            val start = buf.getInt(at)
            val end = buf.getInt(at + 4)
            val size = end - start
            val limit = if (at == PBP_SFO_AT) MAX_SFO else MAX_ICON
            if (start < header.size || end <= start || size > limit) return null
            return source.read(start.toLong(), size)
        }

        return Payload(sfo = slice(PBP_SFO_AT), icon = if (withIcon) slice(PBP_ICON_AT) else null)
    }

    private fun readAt(channel: FileChannel, position: Long, length: Int): ByteArray? {
        if (length <= 0 || position < 0) return null
        val buffer = ByteBuffer.allocate(length)
        channel.position(position)
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) < 0) break
        }
        val read = buffer.position()
        return if (read == length) buffer.array() else null
    }
}
