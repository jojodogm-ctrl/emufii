package eu.emufii.app.ds

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Runtime architecture, independent of CompatRating and of per-game playability. */
enum class DsTier { GOLD, SILVER }

sealed interface DsHostChoice {
    data class Room(val players: Int, val guestBoot: String?) : DsHostChoice
    data object Emulator : DsHostChoice
}

data class DsRuntimeProfile internal constructor(
    val gameId: String,
    val title: String,
    val productCode: String?,
    val profileId: String,
    val romSha256: String,
    val canonicalRomSha256: String,
    val profileFingerprint: String,
    val runtimeVersion: String,
    val runtimeSha256: String,
    val players: List<Int>,
    val guestBoot: String = "cartridge",
    val sdkAdapter: String = "auto",
    val availableForLaunch: Boolean = true,
    val limitations: String = "",
    val romBytes:Long=0,
) {
    val maxPlayers: Int get() = players.max()
}

data class DsGameIdentity internal constructor(
    val sha256: String,
    val profiles: List<DsRuntimeProfile>,
    internal val silverAvailable: Boolean,
    /** A dump whose secure area is still encrypted: the SILVER engine has no DS BIOS to decrypt it (white screen). */
    val encryptedSecureArea: Boolean = false,
) {
    init {
        require(HASH.matches(sha256))
        require(profiles.all { it.romSha256 == sha256 })
    }
    val profile: DsRuntimeProfile? = profiles.firstOrNull { it.availableForLaunch || it.guestBoot != "download-play" }
    val tier: DsTier get() = if (profile != null) DsTier.GOLD else DsTier.SILVER
    // SILVER runs the unmodified game on N emulators per device: 2 to 4 players, only when the registry enables it.
    val allowedPlayers: List<Int> get() = profile?.takeIf { it.availableForLaunch }?.players
        ?: if (profile == null && silverAvailable && !encryptedSecureArea) listOf(2, 3, 4) else emptyList()
    val maxPlayers: Int get() = allowedPlayers.maxOrNull() ?: 0

    internal fun defaultHostChoice(
        hleOnly: Boolean,
        goldSupported: Boolean = eu.emufii.dshle.DsHleRuntime.supported,
        silverSupported: Boolean = eu.emufii.dsnemul.DsNemulRuntime.supported,
    ): DsHostChoice? {
        if (goldSupported) {
            val mode = profiles.firstOrNull { it.availableForLaunch }
            if (mode != null) return DsHostChoice.Room(mode.players.first(), mode.guestBoot)
        }
        if (hleOnly || profile?.availableForLaunch == true) return null
        if (profile == null && silverSupported) {
            allowedPlayers.firstOrNull()?.let { return DsHostChoice.Room(it, null) }
        }
        return DsHostChoice.Emulator
    }

    internal fun acceptsSilver(spec: DsSessionSpec, hleOnly: Boolean, test: Boolean): Boolean =
        spec.mode == DsTier.SILVER && spec.romSha256 == sha256 && silverAvailable && !encryptedSecureArea &&
            (if (profile == null) !hleOnly else test && profile.availableForLaunch)

    /** The test bench can compare both engines on the same cartridge. */
    fun original(): DsGameIdentity = if (profiles.isEmpty()) this else copy(profiles = emptyList())
}

/** Public coordinator descriptor. It contains no endpoint, key, ticket, or invitation URL. */
data class DsSessionSpec internal constructor(
    val mode: DsTier,
    val protocol: String,
    val gameId: String,
    val runtimeVersion: String,
    val romSha256: String,
    val players: Int,
    val instanceCount: Int,
    val profileId: String? = null,
    val profileFingerprint: String? = null,
    val sdkAdapter:String?=null,
    val guestBoot:String?=null,
    val romBytes:Long?=null,
) {
    val tier: DsTier get() = mode
    val transport: String get() = if (mode == DsTier.GOLD) "ds-hle" else "ds-local"

    /** The value of the coordinator request's `ds` field. */
    fun toJson(): JSONObject = JSONObject().apply {
        put("mode", mode.name.lowercase())
        put("protocol", protocol); put("gameId", gameId); put("runtimeVersion", runtimeVersion)
        put("romSha256", romSha256); put("players", players); put("instanceCount", instanceCount)
        profileId?.let { put("profileId", it) }
        profileFingerprint?.let { put("profileFingerprint", it) }
        sdkAdapter?.let {put("sdkAdapter",it)}
        guestBoot?.let {put("guestBoot",it)}
        romBytes?.let {put("romBytes",it)}
    }
    fun toRequestJson(): JSONObject = JSONObject().put("transport", transport).put("ds", toJson())

    companion object {
        const val PROTOCOL = "emufii-ds-session-v1"
        private val required = setOf("mode", "protocol", "runtimeVersion", "players", "gameId", "romSha256", "instanceCount")

        /** Structural parser for network responses; local catalog validation is required before launch. */
        fun parse(transport: String, json: JSONObject): DsSessionSpec? = runCatching {
            val mode = when (transport) {
                "ds-hle" -> DsTier.GOLD
                "ds-local" -> DsTier.SILVER
                else -> return null
            }
            val profileFields = if (mode == DsTier.GOLD) setOf("profileId", "profileFingerprint") else emptySet()
            val optionalPolicy=if(mode==DsTier.GOLD)setOf("sdkAdapter","guestBoot","romBytes")else emptySet()
            require(json.fields().containsAll(required+profileFields)&&json.fields().all {it in required+profileFields+optionalPolicy})
            val adapter=if(json.has("sdkAdapter"))json.string("sdkAdapter")else null
            val boot=if(json.has("guestBoot"))json.string("guestBoot")else null
            val romBytes=if(json.has("romBytes"))json.integer("romBytes").toLong().also {require(it in 512..536870912)}else null
            require(json.string("mode") == mode.name.lowercase() && json.string("protocol") == PROTOCOL)
            val players = json.integer("players").also { require(it in 2..8) }
            val instances = json.integer("instanceCount")
            require(if (mode == DsTier.GOLD) instances == 1 else players <= 4 && instances == players)
            DsSessionSpec(mode, PROTOCOL, json.identifier("gameId"), json.identifier("runtimeVersion"),
                json.hash("romSha256"), players, instances,
                if (mode == DsTier.GOLD) json.identifier("profileId") else null,
                if (mode == DsTier.GOLD) json.hash("profileFingerprint") else null,adapter,boot,romBytes).also {
                require(com.mpds.online.RoomHlePolicy.valid(adapter?:"auto",boot?:"cartridge",players))
            }
        }.getOrNull()

        fun parse(descriptor: JSONObject): DsSessionSpec? =
            (descriptor.opt("ds") as? JSONObject)?.let { ds ->
                (descriptor.opt("transport") as? String)?.let { parse(it, ds) }
            }
    }
}

object DsCatalog {
    const val TEST_ORIGIN = "https://coord-test-194-163-153-229.sslip.io"
    val enabled: Boolean get() = eu.emufii.dshle.DsHleRuntime.multiplayerEnabled && supportsChannel(
        eu.emufii.app.BuildConfig.BUILD_TYPE, eu.emufii.app.BuildConfig.COORDINATOR_BASE_URL,
        eu.emufii.dshle.DsHleRuntime.testEnvironment)

    internal fun supportsChannel(build: String, origin: String, test: Boolean) = when (build) {
        "release" -> !test && origin == "https://coord.emufii.xyz"
        "debug", "preview" -> test && origin == TEST_ORIGIN
        else -> false
    }
    private const val SILVER_RUNTIME = "android-nemul-16e8287b2e4908e9"
    private const val SILVER_SHA = "16e8287b2e4908e99f7dbb673a483cf391a07097687427baffe3f81e51a2e9cc"
    private const val GOLD_RUNTIME = "android-hle-95c0a501d9557b8a"
    private const val GOLD_SHA = "95c0a501d9557b8ac2d95a2142e33a757abe6d4d286c20b71973036d2d431337"
    @Volatile private var loaded: Registry? = null
    private val hashes = ConcurrentHashMap<FileStamp, String>()
    private const val MAX_ROM_BYTES = 512L * 1024 * 1024

    internal data class Registry(
        val profiles: Map<String, Map<String, DsRuntimeProfile>>,
        val silverAvailable: Boolean,
        val release: Boolean = false,
    ) {
        private val byGame = profiles.values.flatMap { it.values }.groupBy { it.productCode?.take(3) }

        fun forGame(productCode: String?): List<DsRuntimeProfile> =
            dsGameCode(productCode)?.let { byGame[it.take(3)] }.orEmpty()

        fun hasGoldMedal(productCode: String?, ownName: Boolean, sha256: String?): Boolean =
            profiles[sha256]?.values?.any { it.availableForLaunch }
                ?: (!ownName && forGame(productCode).any { it.availableForLaunch })

        fun allowsSilver(sha256: String): Boolean =
            silverAvailable && (!release || profiles[sha256].orEmpty().values.none { it.availableForLaunch })

        fun find(spec: DsSessionSpec): DsRuntimeProfile? =
            profiles[spec.romSha256]?.get(spec.guestBoot ?: "cartridge")
    }
    internal data class FileStamp(val path: String, val fileKey: String, val size: Long, val modifiedNanos: Long)

    internal fun offersNsmbBeta(identity: DsGameIdentity): Boolean {
        val profile = identity.profile ?: return false
        return com.mpds.online.RoomHlePolicy.isNsmbCartridge(identity.sha256) &&
            profile.availableForLaunch && profile.gameId == "experimental" && profile.productCode == "A2DP" &&
            profile.romBytes == 33_554_432L && profile.sdkAdapter == "auto" && profile.guestBoot == "cartridge" &&
            profile.players == listOf(2, 4)
    }

    /** SHA256 over the actual cartridge bytes. Cancellation propagates to the caller. */
    suspend fun assess(context: Context, uri: Uri): DsGameIdentity = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val catalog = get(context)
        // Arbitrary content providers do not promise reliable inode/change metadata.
        // They are always streamed again; URI text, filename and product code never select GOLD.
        val before = fileStamp(uri)
        val cached = before?.let { hashes[it] }
        val hash = if (cached != null) cached else {
            val result = context.contentResolver.openInputStream(uri)?.use { input ->
                hashStream(input) { currentCoroutineContext().ensureActive() }
            } ?: throw IOException("Impossible de lire la ROM DS.")
            val after = fileStamp(uri)
            if (before != null && before == after) {
                hashes.keys.removeIf { it.path == before.path && it != before }
                hashes[before] = result
            }
            result
        }
        currentCoroutineContext().ensureActive()
        val head = context.contentResolver.openInputStream(uri)?.use { readHead(it) }
            ?: throw IOException("Impossible de lire la ROM DS.")
        identity(hash, catalog, secureAreaEncrypted(head))
    }

    /**
     * The library's own read of this cartridge ([eu.emufii.app.library.DumpCheck]), or null before it: what the card
     * offers and which version a room picks. Never what a launch trusts: that one reads the bytes again.
     */
    fun hinted(context: Context, rom: eu.emufii.app.library.Rom): DsGameIdentity? {
        if (rom.console != eu.emufii.app.library.Console.DS) return null
        val facts = eu.emufii.app.library.DumpCheck.of(rom) ?: return null
        return identity(facts.sha256 ?: return null, get(context), facts.encrypted)
    }

    /** The launchable profiles made for this game, any region or copy: `NDS-A8TP-01` and `A8TE` are one game. */
    fun gameProfiles(context: Context, productCode: String?): List<DsRuntimeProfile> =
        get(context).forGame(productCode).filter { it.availableForLaunch }

    internal fun hasGoldMedal(context: Context, productCode: String?, ownName: Boolean, sha256: String?): Boolean =
        get(context).hasGoldMedal(productCode, ownName, sha256)

    /** A cartridge the packaged catalogue names byte for byte. */
    fun pinned(context: Context, sha256: String): Boolean = sha256 in get(context).profiles

    fun choose(identity: DsGameIdentity, players: Int, guestBoot: String? = null): DsSessionSpec {
        val profile = if (guestBoot == null) identity.profile else
            requireNotNull(identity.profiles.find { it.guestBoot == guestBoot }) { "Mode DS indisponible." }
        val counts = if (profile == null) identity.allowedPlayers else profile.players.takeIf { profile.availableForLaunch }
        require(counts != null && players in counts) { "Nombre de joueurs incompatible avec ce profil DS." }
        return if (profile != null) DsSessionSpec(DsTier.GOLD, DsSessionSpec.PROTOCOL, profile.gameId,
            profile.runtimeVersion, identity.sha256, players, 1, profile.profileId, profile.profileFingerprint,profile.sdkAdapter,profile.guestBoot,profile.romBytes.takeIf {it>0})
        else {
            require(identity.silverAvailable)
            DsSessionSpec(DsTier.SILVER, DsSessionSpec.PROTOCOL, "nds-${identity.sha256.take(16)}",
                SILVER_RUNTIME, identity.sha256, players, players)
        }
    }

    fun validate(context: Context, spec: DsSessionSpec): Boolean = valid(spec, get(context))
    fun profile(context: Context, spec: DsSessionSpec): DsRuntimeProfile? =
        get(context).let { registry -> registry.find(spec)?.takeIf { valid(spec, registry) } }
    /** Useful after assess() has loaded the immutable packaged catalog. */
    fun validate(spec: DsSessionSpec): Boolean = loaded?.let { valid(spec, it) } ?: false
    fun parseSession(transport: String, json: JSONObject, context: Context): DsSessionSpec? =
        DsSessionSpec.parse(transport, json)?.takeIf { validate(context, it) }
    fun parseSession(descriptor: JSONObject, context: Context): DsSessionSpec? =
        DsSessionSpec.parse(descriptor)?.takeIf { validate(context, it) }

    private fun get(context: Context): Registry = loaded ?: synchronized(this) {
        loaded ?: context.assets.open("ds-runtime-profiles.json").bufferedReader(Charsets.UTF_8).use {
            parseRegistry(JSONObject(it.readText()), eu.emufii.app.BuildConfig.BUILD_TYPE == "release")
        }.also { loaded = it }
    }

    internal fun identity(sha256: String, registry: Registry, encrypted: Boolean = false): DsGameIdentity {
        require(HASH.matches(sha256))
        val modes = registry.profiles[sha256].orEmpty().values
            .sortedWith(compareBy({ !it.availableForLaunch }, { it.guestBoot != "cartridge" }))
        return DsGameIdentity(sha256, modes, registry.allowsSilver(sha256), encrypted)
    }

    private const val SECURE_AREA = 0x4000
    private val DECRYPTED_MARK = byteArrayOf(0xFF.toByte(), 0xDE.toByte(), 0xFF.toByte(), 0xE7.toByte(),
        0xFF.toByte(), 0xDE.toByte(), 0xFF.toByte(), 0xE7.toByte())

    internal fun readHead(input: InputStream): ByteArray {
        val head = ByteArray(SECURE_AREA + DECRYPTED_MARK.size)
        var read = 0
        while (read < head.size) { val n = input.read(head, read, head.size - read); if (n < 0) break; read += n }
        return head.copyOf(read)
    }

    /** A retail cartridge whose ARM9 code starts in the secure area (0x4000..0x7FFF) carries, once decrypted,
     * 0xE7FFDEFF twice at 0x4000. Without it the area is still encrypted, which only a DS BIOS key table can undo:
     * none is shipped, so such a dump cannot boot on the SILVER engine. Homebrew (ARM9 elsewhere) is never flagged. */
    internal fun secureAreaEncrypted(head: ByteArray): Boolean {
        if (head.size < SECURE_AREA + DECRYPTED_MARK.size) return false
        val arm9 = (head[0x20].toLong() and 255) or ((head[0x21].toLong() and 255) shl 8) or
            ((head[0x22].toLong() and 255) shl 16) or ((head[0x23].toLong() and 255) shl 24)
        if (arm9 !in SECURE_AREA.toLong() until 0x8000L) return false
        return !head.copyOfRange(SECURE_AREA, SECURE_AREA + DECRYPTED_MARK.size).contentEquals(DECRYPTED_MARK)
    }

    internal fun valid(spec: DsSessionSpec, registry: Registry): Boolean {
        if (DsSessionSpec.parse(spec.transport, spec.toJson()) != spec) return false
        if (spec.mode == DsTier.SILVER) return registry.allowsSilver(spec.romSha256) &&
            spec.gameId == "nds-${spec.romSha256.take(16)}" &&
            spec.runtimeVersion == SILVER_RUNTIME && spec.players in 2..4 &&
            spec.instanceCount == spec.players
        val p = registry.find(spec) ?: return false
        return p.availableForLaunch && p.gameId == spec.gameId && p.runtimeVersion == spec.runtimeVersion &&
            p.profileId == spec.profileId && p.profileFingerprint == spec.profileFingerprint &&
            spec.players in p.players && spec.instanceCount == 1 && (spec.sdkAdapter?:"auto")==p.sdkAdapter &&
            (spec.guestBoot?:"cartridge")==p.guestBoot && (spec.romBytes?:0)==p.romBytes
    }

    internal fun parseRegistry(json: JSONObject, release: Boolean = false): Registry {
        require(json.fields() == setOf("schema", "protocol", "profiles", "silver"))
        require(json.integer("schema") == 1 && json.string("protocol") == DsSessionSpec.PROTOCOL)
        val entries = json.getJSONArray("profiles")
        val profiles = mutableMapOf<String, MutableMap<String, DsRuntimeProfile>>()
        for (index in 0 until entries.length()) {
            val p = entries.getJSONObject(index)
            val allowed = setOf("gameId", "title", "productCode", "profileId", "pipeline", "romSha256",
                "canonicalRomSha256", "profileFingerprint", "players", "runtimeVersion", "runtimeSha256",
                "guestBoot", "sdkAdapter", "availableForLaunch", "limitations", "betaOnly", "romBytes",
                "pipelineByPlayers")
            require(p.fields().all { it in allowed })
            if (release && p.opt("availableForLaunch") != false) {
                require(p.opt("availableForLaunch") == true && p.opt("betaOnly") == false &&
                    p.opt("guestBoot") == "cartridge") { "Unsupported DS release profile" }
            }
            val list = p.getJSONArray("players")
            val counts = (0 until list.length()).map { list.get(it).integerValue() }
            require(counts.isNotEmpty() && counts.all { it in 2..8 } && counts.distinct().size == counts.size)
            require(p.string("runtimeVersion") == GOLD_RUNTIME && p.hash("runtimeSha256") == GOLD_SHA)
            val profile = DsRuntimeProfile(p.identifier("gameId"), p.opt("title") as? String ?: p.identifier("gameId"),
                p.opt("productCode") as? String, p.identifier("profileId"), p.hash("romSha256"),
                p.hash("canonicalRomSha256"), p.hash("profileFingerprint"), p.string("runtimeVersion"),
                p.hash("runtimeSha256"), counts.sorted(),
                p.optString("guestBoot", "cartridge"), p.optString("sdkAdapter", "auto"),
                if(p.has("availableForLaunch"))p.getBoolean("availableForLaunch")else true,
                when(val limits=p.opt("limitations")) {
                    is org.json.JSONArray -> (0 until limits.length()).map {limits.getString(it)}.joinToString("\n")
                    is String -> limits
                    null, org.json.JSONObject.NULL -> ""
                    else -> error("Invalid HLE limitations")
                },if(p.has("romBytes"))p.integer("romBytes").toLong().also {require(it in 512..536870912)}else 0)
            require(counts.all { com.mpds.online.RoomHlePolicy.valid(profile.sdkAdapter, profile.guestBoot, it) })
            val modes = profiles.getOrPut(profile.romSha256) { mutableMapOf() }
            require(modes.put(profile.guestBoot, profile) == null) { "Mode ambigu pour ce SHA DS." }
        }
        val silver = json.getJSONObject("silver")
        require(silver.fields() == setOf("available", "maxPlayers", "runtimeVersion", "runtimeSha256", "protocol", "wireProtocol"))
        val available = silver.get("available") as? Boolean ?: error("Invalid SILVER availability")
        require(silver.integer("maxPlayers") == 4 && silver.string("protocol") == DsSessionSpec.PROTOCOL &&
            silver.string("wireProtocol") == eu.emufii.dsnemul.NemulRoundRequest.WIRE_PROTOCOL &&
            silver.string("runtimeVersion") == SILVER_RUNTIME &&
            silver.hash("runtimeSha256") == SILVER_SHA)
        return Registry(profiles.mapValues { it.value.toMap() }, available, release)
    }

    /** Pure reader shared with tests. The check runs before every potentially blocking read. */
    internal suspend fun hashStream(input: InputStream, check: suspend () -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(128 * 1024)
        var total = 0L
        while (true) {
            check()
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > MAX_ROM_BYTES) throw IOException("ROM DS trop volumineuse.")
            if (count > 0) digest.update(buffer, 0, count)
        }
        check()
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun fileStamp(uri: Uri): FileStamp? = runCatching {
        if (uri.scheme != "file" || !uri.authority.isNullOrEmpty()) return null
        val file = File(uri.path ?: return null)
        localFileStamp(file)
    }.getOrNull()

    internal fun localFileStamp(file: File): FileStamp? = runCatching {
        val attrs = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if (!attrs.isRegularFile || attrs.isSymbolicLink || attrs.size() < 0 || attrs.size() > MAX_ROM_BYTES) return null
        val key = attrs.fileKey()?.toString() ?: return null
        val modified = attrs.lastModifiedTime().to(TimeUnit.NANOSECONDS)
        if (modified <= 0) return null
        FileStamp(file.canonicalPath, key, attrs.size(), modified)
    }.getOrNull()
}

private val HASH = Regex("[0-9a-f]{64}")
private val ID = Regex("[A-Za-z0-9_.:-]{1,128}")
private val DS_GAME_CODE = Regex("(?:NDS-([A-Z0-9]{4})-[A-Z0-9]{2}|([A-Z0-9]{4}))")

internal fun dsGameCode(productCode: String?): String? {
    val code = productCode?.trim()?.uppercase() ?: return null
    val match = DS_GAME_CODE.matchEntire(code) ?: return null
    return match.groups[1]?.value ?: match.groups[2]?.value
}

private fun JSONObject.fields(): Set<String> = keys().asSequence().toSet()
private fun JSONObject.string(key: String): String = (get(key) as? String) ?: error("Invalid $key")
private fun JSONObject.hash(key: String): String = string(key).also { require(HASH.matches(it)) }
private fun JSONObject.identifier(key: String): String = string(key).also { require(ID.matches(it)) }
private fun JSONObject.integer(key: String): Int = get(key).integerValue()
private fun Any.integerValue(): Int {
    require(this is Number)
    val number = toDouble()
    require(number.isFinite() && number >= Int.MIN_VALUE && number <= Int.MAX_VALUE && number == toInt().toDouble())
    return toInt()
}
