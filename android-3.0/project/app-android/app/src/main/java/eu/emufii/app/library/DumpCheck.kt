package eu.emufii.app.library

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.zip.CRC32

/** What one whole read of a DS file says. [sha256] only on builds that run the HLE rooms. */
class DumpFacts(val crc32: String, val sha256: String?, val clean: Boolean, val encrypted: Boolean, val revision: Int)

/**
 * Every DS file read once, whole, on one background thread: a hack keeps its original's banner and product code, only
 * its bytes tell it apart. The facts are kept per file, by size and date, so a file is never read twice; they name
 * the game and mark its versions, while a launch still reads the cartridge itself before trusting it.
 */
object DumpCheck {
    private const val TAG = "DumpCheck"
    private const val PREFS = "dump_check_2"
    private const val PREFS_BEFORE_SELF_CHECK = "dump_check"
    private const val MAX_BYTES = 512L * 1024 * 1024

    // The pad's last press: the reads wait for the player to rest, the carousel is never read against.
    private const val IDLE_MS = 2_000L
    private const val WAIT_MS = 250L

    private var prefs: SharedPreferences? = null
    private val facts = ConcurrentHashMap<String, Pair<String, DumpFacts>>()

    /** Set while the library is on screen in front: no read while a game or another page holds the device. */
    @Volatile
    var allowed = false

    private val _revision = MutableStateFlow(0)

    /** Bumped when a file fails its own header's checks: its name changes. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Executors.newSingleThreadExecutor { job ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            job.run()
        }, "dump-check")
    }.asCoroutineDispatcher())

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        context.applicationContext.deleteSharedPreferences(PREFS_BEFORE_SELF_CHECK)
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        for ((uri, value) in p.all) decode(value as? String ?: continue)?.let { facts[uri] = it }
        prefs = p
    }

    fun of(rom: Rom): DumpFacts? =
        facts[rom.uri.toString()]?.takeIf { it.first == stamp(rom) }?.second

    /** Queues the DS files not read yet; returns at once. */
    fun check(context: Context, roms: List<Rom>) {
        val app = context.applicationContext
        val wanted = roms.filter { it.console == Console.DS && of(it) == null }
        if (wanted.isEmpty()) return
        val sha = eu.emufii.app.ds.DsCatalog.enabled
        scope.launch {
            for (rom in wanted) {
                if (of(rom) != null) continue
                val started = android.os.SystemClock.uptimeMillis()
                val read = runCatching {
                    app.contentResolver.openInputStream(rom.uri)?.use { file ->
                        val input = if (NdsArchive.isArchive(rom.filename)) NdsArchive.openRom(file) ?: return@use null else file
                        read(input, sha, { eu.emufii.app.ds.DsCatalog.pinned(app, it) }, ::rest)
                    }
                }.onFailure { Log.w(TAG, "cannot read ${rom.filename}", it) }.getOrNull() ?: continue
                Log.i(TAG, "${rom.filename}: ${if (read.clean) "intact" else "fails its own checks"}, ${android.os.SystemClock.uptimeMillis() - started} ms")
                store(rom, read)
                if (!read.clean) {
                    // Its settings were shared with the clean game of the same product code until now.
                    DumpGroups.adopt(app, rom.console, rom.preferenceKey, rom.copy(ownName = true).preferenceKey, names = false, hidden = true)
                    _revision.value++
                }
            }
        }
    }

    private fun rest() {
        while (!allowed || android.os.SystemClock.uptimeMillis() - eu.emufii.app.ui.nav.Nav.lastInputAt < IDLE_MS) {
            Thread.sleep(WAIT_MS)
        }
    }

    /**
     * CRC32 of the whole file, its SHA-256 when asked, and whether the cartridge agrees with its own header. [pinned]
     * says a SHA-256 is one the HLE catalogue names: that dump needs no other proof.
     */
    internal fun read(input: InputStream, sha: Boolean, pinned: (String) -> Boolean = { false }, pause: () -> Unit = {}): DumpFacts {
        val crc = CRC32()
        val digest = if (sha) MessageDigest.getInstance("SHA-256") else null
        val head = ByteArray(DsCartridge.HEAD)
        var headLength = 0
        val buffer = ByteArray(1 shl 20)
        var total = 0L
        while (true) {
            pause()
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0) continue
            if (headLength < head.size) {
                val take = minOf(n, head.size - headLength)
                System.arraycopy(buffer, 0, head, headLength, take)
                headLength += take
            }
            crc.update(buffer, 0, n)
            digest?.update(buffer, 0, n)
            total += n
            if (total > MAX_BYTES) throw IOException("DS file too large")
        }
        val header = head.copyOf(headLength)
        val sha256 = digest?.digest()?.joinToString("") { "%02x".format(it) }
        return DumpFacts(
            crc32 = "%08x".format(crc.value),
            sha256 = sha256,
            clean = (sha256 != null && pinned(sha256)) || DsCartridge.intact(header, total),
            encrypted = eu.emufii.app.ds.DsCatalog.secureAreaEncrypted(header),
            revision = if (headLength > REVISION) head[REVISION].toInt() and 0xFF else 0,
        )
    }

    private const val REVISION = 0x1E

    private fun stamp(rom: Rom) = "${rom.size}|${rom.addedAt}"

    private fun store(rom: Rom, read: DumpFacts) {
        val stamp = stamp(rom)
        facts[rom.uri.toString()] = stamp to read
        prefs?.edit {
            putString(rom.uri.toString(), listOf(stamp, read.crc32, read.sha256.orEmpty(), read.clean, read.encrypted, read.revision).joinToString("\t"))
        }
    }

    private fun decode(value: String): Pair<String, DumpFacts>? = runCatching {
        val f = value.split('\t')
        f[0] to DumpFacts(f[1], f[2].ifEmpty { null }, f[3].toBooleanStrict(), f[4].toBooleanStrict(), f[5].toInt())
    }.getOrNull()
}

/**
 * A DS cartridge image held to its own header, with no list of known dumps: header and logo CRC16, the secure area's
 * CRC16 while it is still encrypted, and a file neither shorter than what the header says is used nor larger than
 * its chip. A patch that leaves those alone is not seen.
 */
internal object DsCartridge {
    const val HEAD = 0x8000

    // CRC16 of the logo every licensed cartridge carries; the console refuses any other.
    private const val LOGO_CRC = 0xCF56

    fun intact(head: ByteArray, size: Long): Boolean {
        if (head.size < HEAD) return false
        if (crc16(head, 0, 0x15E) != u16(head, 0x15E)) return false
        if (u16(head, 0x15C) != LOGO_CRC || crc16(head, 0xC0, 0x15C) != LOGO_CRC) return false
        val chip = 0x20000L shl (head[0x14].toInt() and 0xFF).coerceAtMost(12)
        // A DSi-enhanced cartridge counts its DSi area apart, at 0x210.
        val used = if (head[0x12].toInt() and 2 != 0) maxOf(u32(head, 0x80), u32(head, 0x210)) else u32(head, 0x80)
        if (used < HEAD || size < used || size > chip) return false
        // Header 0x6C covers the area as the cartridge holds it: a decrypted one would need the console's key table.
        if (!eu.emufii.app.ds.DsCatalog.secureAreaEncrypted(head)) return true
        return crc16(head, u32(head, 0x20).toInt(), HEAD) == u16(head, 0x6C)
    }

    /** CRC-16 as the DS computes it: reflected 0x8005, seeded with 0xFFFF. */
    internal fun crc16(bytes: ByteArray, from: Int, until: Int): Int {
        var crc = 0xFFFF
        for (i in from until until) {
            crc = crc xor (bytes[i].toInt() and 0xFF)
            repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1 }
        }
        return crc
    }

    private fun u16(bytes: ByteArray, at: Int): Int = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)

    private fun u32(bytes: ByteArray, at: Int): Long = u16(bytes, at).toLong() or (u16(bytes, at + 2).toLong() shl 16)
}
