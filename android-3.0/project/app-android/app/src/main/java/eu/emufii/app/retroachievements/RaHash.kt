package eu.emufii.app.retroachievements

import java.security.MessageDigest

/** A file read at random offsets; [read] returns how many bytes it filled, 0 past the end. */
interface RaFile {
    val size: Long
    fun read(offset: Long, into: ByteArray, at: Int, count: Int): Int
}

class ByteArrayRaFile(private val bytes: ByteArray) : RaFile {
    override val size: Long get() = bytes.size.toLong()
    override fun read(offset: Long, into: ByteArray, at: Int, count: Int): Int {
        if (offset < 0 || offset >= bytes.size) return 0
        val n = minOf(count.toLong(), bytes.size - offset).toInt()
        System.arraycopy(bytes, offset.toInt(), into, at, n)
        return n
    }
}

/**
 * RetroAchievements' own game hashes, ported from rcheevos (`src/hash/rc_hash_rom.c`, `rc_hash_disc.c`). The server
 * only knows a dump by this MD5, so every quirk is kept, including the stale buffer bytes a short read leaves.
 */
object RaHash {

    /** rcheevos' MAX_BUFFER_SIZE: nothing past 64 MB of one file enters a hash. */
    private const val MAX_BUFFER = 64 * 1024 * 1024
    private const val SECTOR = 2048

    fun nintendoDs(file: RaFile): String? {
        val header = ByteArray(512)
        if (file.read(0, header, 0, 512) != 512) return null
        var offset = 0L
        // SuperCard flash carts prepend their own 512 bytes.
        if (u8(header, 0) == 0x2E && u8(header, 1) == 0 && u8(header, 2) == 0 && u8(header, 3) == 0xEA &&
            u8(header, 0xB0) == 0x44 && u8(header, 0xB1) == 0x46 && u8(header, 0xB2) == 0x96 && u8(header, 0xB3) == 0
        ) {
            offset = 512
            file.read(offset, header, 0, 512)
        }
        val arm9Addr = le32(header, 0x20)
        val arm9Size = le32(header, 0x2C)
        val arm7Addr = le32(header, 0x30)
        val arm7Size = le32(header, 0x3C)
        val iconAddr = le32(header, 0x68)
        if (arm9Size + arm7Size > 16L * 1024 * 1024) return null
        val hashSize = maxOf(0xA00L, arm9Size, arm7Size).toInt()
        val buffer = ByteArray(hashSize)
        val md5 = MessageDigest.getInstance("MD5")
        md5.update(header, 0, 0x160)
        readFully(file, arm9Addr + offset, buffer, arm9Size.toInt())
        md5.update(buffer, 0, arm9Size.toInt())
        readFully(file, arm7Addr + offset, buffer, arm7Size.toInt())
        md5.update(buffer, 0, arm7Size.toInt())
        val got = readFully(file, iconAddr + offset, buffer, 0xA00)
        // Homebrew may end before a full icon block: the rest counts as zeros.
        if (got < 0xA00) buffer.fill(0, got, 0xA00)
        md5.update(buffer, 0, 0xA00)
        return hex(md5.digest())
    }

    fun gamecube(file: RaFile): String? {
        val magic = ByteArray(4)
        file.read(0x1C, magic, 0, 4)
        if (be32(magic, 0) != 0xC2339F3DL) return null
        val md5 = MessageDigest.getInstance("MD5")
        nintendoPartition(md5, file, 0L, 0)
        return hex(md5.digest())
    }

    private fun nintendoPartition(md5: MessageDigest, file: RaFile, part: Long, shift: Int) {
        val baseHeader = 0x2440L
        val quad = ByteArray(8)
        file.read(part + baseHeader + 0x14, quad, 0, 8)
        val body = be32(quad, 0)
        val trailer = be32(quad, 4)
        var headerSize = (baseHeader + 0x20 + body + trailer) and 0xFFFFFFFFL
        if (headerSize > 1024 * 1024) headerSize = 1024L * 1024
        val header = ByteArray(headerSize.toInt())
        readFully(file, part, header, header.size)
        md5.update(header)
        val dolOffset = be32(header, 0x420) shl shift
        val table = ByteArray(0xD8)
        file.read(part + dolOffset, table, 0, 0xD8)
        val chunk = ByteArray(1024 * 1024)
        for (ix in 0 until 18) {
            val at = be32(table, ix * 4) shl shift
            val size = be32(table, 0x90 + ix * 4) shl shift
            if (size == 0L) continue
            var position = part + at
            var remaining = size
            while (remaining > chunk.size) {
                readFully(file, position, chunk, chunk.size)
                md5.update(chunk)
                position += chunk.size
                remaining -= chunk.size
            }
            readFully(file, position, chunk, remaining.toInt())
            md5.update(chunk, 0, remaining.toInt())
        }
    }

    /** A PS2 disc: the boot file SYSTEM.CNF names, its name first (games sharing one engine differ by serial only). */
    fun ps2(iso: RaFile): String? {
        val disc = Iso9660(iso)
        val (name, sector, size) = disc.playstationExecutable("BOOT2", "cdrom0:") ?: return null
        val md5 = MessageDigest.getInstance("MD5")
        md5.update(name.toByteArray(Charsets.ISO_8859_1))
        if (!disc.hashFile(md5, sector, size)) return null
        return hex(md5.digest())
    }

    /** A PSP disc: PARAM.SFO then the encrypted EBOOT.BIN. A PBP is hashed whole, as rcheevos does. */
    fun psp(iso: RaFile): String? {
        val disc = Iso9660(iso)
        val md5 = MessageDigest.getInstance("MD5")
        val sfo = disc.findFile("PSP_GAME\\PARAM.SFO") ?: return null
        if (!disc.hashFile(md5, sfo.first, sfo.second)) return null
        val eboot = disc.findFile("PSP_GAME\\SYSDIR\\EBOOT.BIN") ?: return null
        if (!disc.hashFile(md5, eboot.first, eboot.second)) return null
        return hex(md5.digest())
    }

    /** An iNES or FDS header is the dumper's, not the cartridge's: 16 bytes left out. */
    fun nes(file: RaFile): String {
        val magic = ByteArray(4)
        val headed = file.size > 16 && file.read(0, magic, 0, 4) == 4 && magic[3].toInt() == 0x1A &&
            String(magic, 0, 3, Charsets.ISO_8859_1).let { it == "NES" || it == "FDS" }
        return wholeFile(file, if (headed) 16 else 0)
    }

    /** A copier's 512 bytes ahead of the cartridge show as that much over a multiple of 8 KB. */
    fun snes(file: RaFile): String {
        val size = minOf(file.size, MAX_BUFFER.toLong())
        return wholeFile(file, if (size % 0x2000 == 512L) 512 else 0)
    }

    /** Hashed as a z64: a v64 has its bytes swapped by pairs, an n64 by fours; a 64DD disk is taken as it is. */
    fun n64(file: RaFile): String? {
        val first = ByteArray(1)
        if (file.read(0, first, 0, 1) != 1) return null
        val word = when (u8(first, 0)) {
            0x80, 0xE8, 0x22 -> 1
            0x37 -> 2
            0x40 -> 4
            else -> return null
        }
        return wholeFile(file) { buffer, count ->
            var i = 0
            while (i + word <= count) {
                buffer.reverse(i, i + word)
                i += word
            }
        }
    }

    /** An arcade set is known by its name alone, `sf2.zip` as `sf2`: the cores refuse a set that is not the right one. */
    fun arcade(filename: String): String =
        hex(MessageDigest.getInstance("MD5").digest(filename.substringBeforeLast('.').toByteArray(Charsets.UTF_8)))

    fun wholeFile(file: RaFile, skip: Int = 0, swap: ((ByteArray, Int) -> Unit)? = null): String {
        val md5 = MessageDigest.getInstance("MD5")
        var remaining = minOf(file.size, MAX_BUFFER.toLong()) - skip
        val buffer = ByteArray(65536)
        var position = skip.toLong()
        while (remaining > 0) {
            val want = minOf(remaining, buffer.size.toLong()).toInt()
            val got = readFully(file, position, buffer, want)
            if (swap != null && want > 1) swap(buffer, want)
            md5.update(buffer, 0, want)
            if (got <= 0) break
            position += want
            remaining -= want
        }
        return hex(md5.digest())
    }

    fun isPbp(file: RaFile): Boolean {
        val magic = ByteArray(4)
        return file.read(0, magic, 0, 4) == 4 && magic[0].toInt() == 0 && magic[1] == 'P'.code.toByte() &&
            magic[2] == 'B'.code.toByte() && magic[3] == 'P'.code.toByte()
    }

    /** rcheevos' cdreader on a 2048-byte-sector image: sector N is the bytes at N * 2048. */
    private class Iso9660(private val file: RaFile) {
        private val buffer = ByteArray(SECTOR)
        private var blockSize = 0L
        private var sectorIndex = 0L
        private var remaining = 0L
        private var at = -1
        private var nameAt = 0
        private var nameLength = 0

        private fun readSector(sector: Long, into: ByteArray, count: Int): Int = readFully(file, sector * SECTOR, into, count)

        private fun init(): Boolean {
            if (readSector(16, buffer, 256) <= 0) return false
            if (u8(buffer, 0) != 1 || String(buffer, 1, 5, Charsets.ISO_8859_1) != "CD001") return false
            blockSize = (u8(buffer, 128) or (u8(buffer, 129) shl 8)).toLong()
            sectorIndex = le24(buffer, 158)
            remaining = le32(buffer, 166)
            at = -1
            return true
        }

        private fun nextFile(): Boolean {
            if (at < 0) {
                if (readSector(sectorIndex, buffer, SECTOR) == 0) return false
                at = 0
            }
            while (true) {
                if (at >= SECTOR - 34 || buffer[at].toInt() == 0) {
                    if (remaining > blockSize) {
                        remaining -= blockSize
                        if (readSector(++sectorIndex, buffer, SECTOR) != 0) {
                            at = 0
                            continue
                        }
                    }
                    return false
                }
                nameAt = at + 33
                nameLength = u8(buffer, at + 32)
                at += u8(buffer, at)
                if (at > SECTOR) continue
                return true
            }
        }

        private fun nameEquals(path: String, length: Int): Boolean {
            if (nameAt + length > SECTOR) return false
            for (i in 0 until length) {
                if (buffer[nameAt + i].toInt().toChar().lowercaseChar() != path[i].lowercaseChar()) return false
            }
            return true
        }

        private fun entrySector(): Long = le24(buffer, nameAt - 33 + 2)
        private fun entrySize(): Long = le32(buffer, nameAt - 33 + 10)

        /** Sector and size of a `DIR\FILE` path; rcheevos keeps the root's remaining size while in a subdirectory. */
        fun findFile(full: String): Pair<Long, Long>? {
            if (!init()) return null
            var path = full.removePrefix("\\")
            while (true) {
                val slash = path.indexOf('\\')
                if (slash < 0) break
                var found = false
                while (nextFile()) {
                    if (nameLength == slash && nameEquals(path, slash)) {
                        sectorIndex = entrySector()
                        at = -1
                        found = true
                        break
                    }
                }
                if (!found) return null
                path = path.substring(slash + 1)
            }
            val length = path.length
            while (nextFile()) {
                val versioned = nameAt + length < SECTOR && buffer[nameAt + length] == ';'.code.toByte()
                if ((nameLength == length || versioned) && nameEquals(path, length)) {
                    val sector = entrySector()
                    return if (sector == 0L) null else sector to entrySize()
                }
            }
            return null
        }

        fun playstationExecutable(key: String, prefix: String): Triple<String, Long, Long>? {
            val cnf = findFile("SYSTEM.CNF") ?: return null
            val raw = ByteArray(SECTOR)
            val got = readSector(cnf.first, raw, SECTOR - 1)
            val end = (0 until got).firstOrNull { raw[it].toInt() == 0 } ?: got
            val text = String(raw, 0, end, Charsets.ISO_8859_1)
            var p = 0
            while (p < text.length) {
                if (text.startsWith(key, p)) {
                    p += key.length
                    while (p < text.length && isSpace(text[p])) p++
                    if (p < text.length && text[p] == '=') {
                        p++
                        while (p < text.length && isSpace(text[p])) p++
                        if (text.startsWith(prefix, p)) p += prefix.length
                        while (p < text.length && text[p] == '\\') p++
                        val start = p
                        while (p < text.length && !isSpace(text[p]) && text[p] != ';') p++
                        val name = text.substring(start, p).take(63)
                        val (sector, size) = findFile(name) ?: return null
                        return Triple(name, sector, size)
                    }
                }
                while (p < text.length && text[p] != '\n') p++
                p++
            }
            return null
        }

        fun hashFile(md5: MessageDigest, first: Long, length: Long): Boolean {
            val data = ByteArray(SECTOR)
            var sector = first
            var read = readSector(sector, data, SECTOR)
            if (read < SECTOR) return false
            var size = minOf(length, MAX_BUFFER.toLong())
            if (size < read) read = size.toInt()
            while (true) {
                md5.update(data, 0, read)
                if (size <= read) break
                size -= read
                sector++
                read = readSector(sector, data, if (size >= SECTOR) SECTOR else size.toInt())
                if (read <= 0) break
            }
            return true
        }
    }

    private fun isSpace(c: Char): Boolean = c == ' ' || c in '\t'..'\r'

    /** Fills [count] bytes from [offset] as far as the file goes; what is not read keeps its previous content. */
    private fun readFully(file: RaFile, offset: Long, into: ByteArray, count: Int): Int {
        var done = 0
        while (done < count) {
            val n = file.read(offset + done, into, done, count - done)
            if (n <= 0) break
            done += n
        }
        return done
    }

    private fun u8(b: ByteArray, at: Int): Int = b[at].toInt() and 0xFF
    private fun le24(b: ByteArray, at: Int): Long = (u8(b, at) or (u8(b, at + 1) shl 8) or (u8(b, at + 2) shl 16)).toLong()
    private fun le32(b: ByteArray, at: Int): Long = le24(b, at) or (u8(b, at + 3).toLong() shl 24)
    private fun be32(b: ByteArray, at: Int): Long =
        (u8(b, at).toLong() shl 24) or (u8(b, at + 1).toLong() shl 16) or (u8(b, at + 2).toLong() shl 8) or u8(b, at + 3).toLong()

    private fun hex(digest: ByteArray): String = digest.joinToString("") { "%02x".format(it) }
}
