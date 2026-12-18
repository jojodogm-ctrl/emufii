package eu.emufii.app.artwork

import android.content.Context
import android.os.ParcelFileDescriptor
import eu.emufii.app.library.Rom
import eu.emufii.app.library.psp.UmdIso
import eu.emufii.app.retroachievements.ChannelRaFile
import eu.emufii.app.retroachievements.RaFile
import eu.emufii.app.retroachievements.openRaDisc
import eu.emufii.app.retroachievements.readAll
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object PspJingle {
    private val soundPath = listOf("PSP_GAME", "SND0.AT3")
    private val moviePath = listOf("PSP_GAME", "ICON1.PMF")
    private const val MAX_SOUND = 4 * 1024 * 1024

    fun extract(context: Context, rom: Rom, output: OutputStream): Boolean {
        val descriptor = context.contentResolver.openFileDescriptor(rom.uri, "r") ?: return false
        val sound = ParcelFileDescriptor.AutoCloseInputStream(descriptor).use {
            readSound(ChannelRaFile(it.channel))
        } ?: return false
        return AtracJingle.decode(sound, output)
    }

    internal fun readSound(file: RaFile): ByteArray? {
        val header = file.readBytes(0, 40) ?: return null
        val sections = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        if (sections.getInt(0) == 0x50425000) {
            fun section(index: Int): ByteArray? {
                val at = 8 + index * 4
                val start = sections.getInt(at).toLong() and 0xffffffffL
                val end = sections.getInt(at + 4).toLong() and 0xffffffffL
                val length = end - start
                if (start < header.size || length !in 1L..MAX_SOUND.toLong()) return null
                return file.readBytes(start, length.toInt())
            }
            // PBP section 5 is SND0.AT3, section 2 is ICON1.PMF.
            return section(5) ?: section(2)?.let(PspMenuMovie::sound)
        }

        val disc = openRaDisc(file) ?: return null
        val source = UmdIso.Source { offset, length -> disc.readBytes(offset, length) }
        fun entry(path: List<String>): ByteArray? =
            UmdIso.find(source, path)?.let { source.read(it.offset, it.size) }
        return entry(soundPath) ?: entry(moviePath)?.let(PspMenuMovie::sound)
    }

    private fun RaFile.readBytes(offset: Long, length: Int): ByteArray? {
        if (offset < 0 || length !in 1..MAX_SOUND || offset > size - length) return null
        return ByteArray(length).takeIf { readAll(offset, it) == length }
    }
}
