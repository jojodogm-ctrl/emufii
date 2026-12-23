package eu.emufii.app.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import eu.emufii.app.library.psp.PspUmdReader
import eu.emufii.app.ds.DsCatalog
import eu.emufii.app.library.switchfs.SwitchReader
import eu.emufii.app.retro.RetroSystem
import eu.emufii.app.retro.LinkCartridge
import eu.emufii.app.retro.SegaCartridge
import androidx.core.content.edit
import java.io.IOException
import org.json.JSONObject

private const val TAG = "RomsRepository"
private const val PREFS = "emufii_library"
private const val KEY_FOLDER_URI = "roms_folder_uri"

/** Separate key: migrating [KEY_FOLDER_URI] would empty older builds' libraries. */
private const val KEY_FOLDER_URI_2 = "roms_folder_uri_2"
private const val KEY_GAME_FILES = "rom_files"

private const val MAX_DEPTH = 6

private const val MAX_FILES = 5000

class RomsRepository private constructor(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val headerReader = RomHeaderReader(context)
    private val discImages = DiscImageReader(context)
    private val smdhReader = SmdhReader(context)
    private val romNames = RomNames(context)
    private val hiddenRoms = HiddenRoms(context)
    private val ndsReader = NdsBannerReader(context)
    private val switchReader = SwitchReader(context)
    private val pspReader = PspUmdReader(context)
    private val pspRoms = HashMap<Candidate, Rom>()

    private val iconCache = IconCache(context)

    init {
        NewGames.init(context)
        DumpCheck.init(context)
    }

    fun savedFolderUri(): Uri? = prefs.getString(KEY_FOLDER_URI, null)?.let(Uri::parse)

    fun secondFolderUri(): Uri? = prefs.getString(KEY_FOLDER_URI_2, null)?.let(Uri::parse)

    private fun folderUris(): List<Uri> = listOfNotNull(savedFolderUri(), secondFolderUri())

    private val legacyFiles by lazy {
        context.getSharedPreferences("library_shortcuts", Context.MODE_PRIVATE).all.values.filterIsInstance<String>()
            .mapNotNull { json -> runCatching { JSONObject(json).optString("document") }.getOrNull()?.takeIf { it.startsWith("content://") } }
            .toSet()
    }

    private fun gameFiles(): Set<String> = prefs.getStringSet(KEY_GAME_FILES, null) ?: legacyFiles

    fun hasSources(): Boolean = folderUris().isNotEmpty() || gameFiles().isNotEmpty()

    fun savedFolderLabel(): String? = label(savedFolderUri())

    fun secondFolderLabel(): String? = label(secondFolderUri())

    private fun label(uri: Uri?): String? {
        if (uri == null) return null
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        return docId?.substringAfter(':')?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment
    }

    fun setFolder(uri: Uri) = setFolder(KEY_FOLDER_URI, uri)

    fun setSecondFolder(uri: Uri): Boolean {
        if (uri == savedFolderUri()) return false
        return setFolder(KEY_FOLDER_URI_2, uri)
    }

    private fun setFolder(key: String, uri: Uri): Boolean {
        val resolver = context.contentResolver
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        try {
            resolver.takePersistableUriPermission(uri, read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (_: SecurityException) {
            try {
                resolver.takePersistableUriPermission(uri, read)
            } catch (e: SecurityException) {
                Log.w(TAG, "Could not retain read access to the selected folder", e)
                return false
            }
        }
        val previous = prefs.getString(key, null)?.let(Uri::parse)
        prefs.edit { putString(key, uri.toString()) }
        if (previous != null && previous !in folderUris()) release(previous)
        cachedRoms = null
        NewGames.rebase()
        return true
    }

    fun clear() {
        val kept = secondFolderUri()
        savedFolderUri()?.takeIf { it != kept }?.let(::release)
        prefs.edit { remove(KEY_FOLDER_URI) }
        cachedRoms = null
    }

    fun clearSecondFolder() {
        val kept = savedFolderUri()
        secondFolderUri()?.takeIf { it != kept }?.let(::release)
        prefs.edit { remove(KEY_FOLDER_URI_2) }
        cachedRoms = null
    }

    private fun release(uri: Uri) {
        if (gameFiles().any { treeOf(Uri.parse(it)) == uri }) return
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        runCatching { context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    companion object {
        // Largest SNES carts are 6 MB; this keeps a stray big .smc from being read whole into memory.
        internal const val MAX_RETRO_ROM_BYTES = 16L shl 20
        internal const val MAX_N64_ROM_BYTES = 128L shl 20

        @Volatile
        private var cachedRoms: List<Rom>? = null

        @Volatile
        private var listed: Set<String>? = null
        private val scanLock = Any()

        @Volatile
        private var instance: RomsRepository? = null

        fun get(context: Context): RomsRepository =
            instance ?: synchronized(this) {
                instance ?: RomsRepository(context.applicationContext).also { instance = it }
            }
    }

    fun cachedOrScan(): List<Rom> = scan()

    internal fun addFile(uri: Uri): Rom? = synchronized(scanLock) {
        require(uri.scheme == "content")
        if (cachedRoms == null || scannedLanguage != TitleLanguage.tag) scan()
        val key = documentKey(uri)
        val known = cachedRoms.orEmpty().firstOrNull { documentKey(it.uri) == key }
        val stamps = listed.orEmpty().toMutableSet()
        context.contentResolver.openInputStream(uri)?.use { } ?: throw IOException("Cannot read the selected game")
        val rom = known ?: pickedFile(uri, stamps)?.toRom() ?: return null
        retainFile(uri)
        if (known == null) publish(cachedRoms.orEmpty() + rom, stamps)
        val entry = named(listOf(rom), includeHidden = true).single()
        if (hiddenRoms.isHidden(entry)) hiddenRoms.restore(entry)
        entry
    }

    private fun retainFile(uri: Uri) {
        val resolver = context.contentResolver
        val files = gameFiles()
        val tree = treeOf(uri)
        val previous = files.map(Uri::parse).firstOrNull { documentKey(it) == documentKey(uri) }
        val grants = resolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }
        if (previous != null && previous in grants && tree != null) return
        val acquire = uri !in grants && tree !in grants
        if (acquire) resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            if (previous != uri) {
                val updated = files - listOfNotNull(previous?.toString()) + uri.toString()
                check(prefs.edit().putStringSet(KEY_GAME_FILES, updated).commit())
            }
        } catch (e: Exception) {
            if (acquire) runCatching { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            throw e
        }
    }

    fun scan(force: Boolean = false, onUnreadableFolder: () -> Unit = {}): List<Rom> = synchronized(scanLock) {
        TitleLanguage.apply(context)
        if (!force && scannedLanguage == TitleLanguage.tag) cachedRoms?.let { return named(it) }
        return doScan(onUnreadableFolder)
    }

    private var scannedLanguage: String? = null

    private fun doScan(onUnreadableFolder: () -> Unit): List<Rom> {
        val folders = folderUris()
        val files = mutableSetOf<String>()
        val found = folders.flatMap { uri ->
            runCatching { walk(uri, files, onUnreadableFolder = onUnreadableFolder) }
                .onFailure {
                    Log.w(TAG, "scan failed for $uri", it)
                    onUnreadableFolder()
                }
                .getOrDefault(emptyList())
        }.toMutableList()
        for (file in gameFiles()) {
            runCatching { pickedFile(Uri.parse(file), files) }.getOrNull()?.let(found::add)
        }

        Log.i(TAG, "walked ${found.size} candidate file(s) in ${folders.size} folder(s), titles in ${TitleLanguage.tag}")

        val roms = found.distinctBy { documentKey(it.uri) }.mapNotNull { it.toRom() }
        publish(roms, files)
        return named(roms)
    }

    private fun publish(roms: List<Rom>, files: Set<String>) {
        listed = files
        cachedRoms = roms
        scannedLanguage = TitleLanguage.tag
        NewGames.note(roms)
        DumpCheck.check(context, roms)
    }

    /**
     * True when the folders no longer hold the files the last scan listed. Names and sizes only: no archive is
     * opened and no disc read, so it is cheap enough to run on every return to the app.
     */
    fun changedOnDisk(): Boolean {
        val before = listed ?: return false
        val now = mutableSetOf<String>()
        for (uri in folderUris()) {
            runCatching { walk(uri, now, light = true) }.onFailure { return false }
        }
        for (file in gameFiles()) runCatching { pickedFile(Uri.parse(file), now, light = true) }
        return now != before
    }

    fun editionSources(): List<Rom> = named(cachedRoms.orEmpty(), includeHidden = true)

    private fun named(roms: List<Rom>, includeHidden: Boolean = false): List<Rom> {
        val titles = GameTitles.cached(context)
        return roms.map(::identifyDs)
            .filter { includeHidden || !hiddenRoms.isHidden(it) }
            .map { if (it.ownName) it else GameTitles.apply(titles, it) }
            .map(romNames::apply)
            .sortedWith(compareBy({ it.console.ordinal }, { it.displayName.lowercase() }))
    }

    private fun identifyDs(rom: Rom): Rom {
        if (rom.console != Console.DS) return rom
        val facts = DumpCheck.of(rom)
        val own = facts?.clean == false
        val medal = DsCatalog.hasGoldMedal(context, rom.productCode, own, facts?.sha256)
        return when {
            own -> rom.copy(displayName = ownTitleFromFilename(rom.filename), sourceDisplayName = rom.displayName,
                ownName = true, dsGoldMedal = medal)
            medal -> rom.copy(dsGoldMedal = true)
            else -> rom
        }
    }

    private data class Candidate(
        val uri: Uri,
        val name: String,
        val console: Console,
        val addedAt: Long,
        val size: Long,
    )

    private fun documentKey(uri: Uri): Uri = runCatching {
        DocumentsContract.buildDocumentUri(requireNotNull(uri.authority), DocumentsContract.getDocumentId(uri))
    }.getOrDefault(uri)

    private fun treeOf(uri: Uri): Uri? = if (DocumentsContract.isTreeUri(uri))
        DocumentsContract.buildTreeDocumentUri(requireNotNull(uri.authority), DocumentsContract.getTreeDocumentId(uri)) else null

    private fun pickedFile(uri: Uri, files: MutableSet<String>, light: Boolean = false): Candidate? {
        val parent = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
            ?.substringAfter(':')?.substringBeforeLast('/', "")?.substringAfterLast('/').orEmpty()
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_MIME_TYPE)
        return context.contentResolver.query(uri, columns, null, null, null)?.use { row ->
            if (!row.moveToFirst()) return null
            fun string(column: String) = row.getColumnIndex(column).takeIf { it >= 0 }?.let(row::getString)
            fun number(column: String) = row.getColumnIndex(column).takeIf { it >= 0 && !row.isNull(it) }?.let(row::getLong) ?: 0L
            if (string(DocumentsContract.Document.COLUMN_MIME_TYPE) == DocumentsContract.Document.MIME_TYPE_DIR) return null
            val name = string(DocumentsContract.Document.COLUMN_DISPLAY_NAME) ?: return null
            candidate(uri, name, parent, number(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                number(DocumentsContract.Document.COLUMN_SIZE), files, light)
        }
    }

    private fun candidate(uri: Uri, name: String, folder: String, modified: Long, size: Long,
        files: MutableSet<String>, light: Boolean): Candidate? {
        val ext = name.substringAfterLast('.', "").lowercase()
        val inFolder = Console.forFolder(folder, ext)
        val byName = Console.forExtension(ext)
        if (ext != NdsArchive.EXTENSION && byName == null && inFolder == null) return null
        files += "${documentKey(uri)}:$size:$modified"
        if (light) return null
        val console = when {
            inFolder != null && ext in inFolder.folderExtensions -> inFolder
            ext == NdsArchive.EXTENSION -> if (holdsDsRom(uri)) Console.DS else return null
            inFolder != null -> inFolder
            ext in DiscImage.AMBIGUOUS_EXTENSIONS -> discImages.identify(uri) ?: return null
            ext in DiscImage.SNIFFED_EXTENSIONS -> discImages.identify(uri) ?: byName
            else -> byName
        } ?: return null
        return Candidate(uri, name, console, modified, size)
    }

    private fun walk(
        treeUri: Uri,
        files: MutableSet<String>,
        light: Boolean = false,
        onUnreadableFolder: () -> Unit = {},
    ): List<Candidate> {
        val resolver = context.contentResolver
        val out = mutableListOf<Candidate>()
        val queue = ArrayDeque<Triple<String, Int, String>>()
        val seen = mutableSetOf<String>()

        queue += Triple(DocumentsContract.getTreeDocumentId(treeUri), 0, "")

        while (queue.isNotEmpty() && out.size < MAX_FILES) {
            val (parentId, depth, folderName) = queue.removeFirst()
            if (!seen.add(parentId)) continue

            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                // Only source for "recently added"; providers expose no creation date.
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_SIZE,
            )

            // Some providers throw on entries they have since lost access to.
            val cursor = runCatching { resolver.query(childrenUri, projection, null, null, null) }
                .onFailure { Log.w(TAG, "cannot list $parentId", it) }
                .getOrNull()
            if (cursor == null) {
                onUnreadableFolder()
                continue
            }

            cursor.use {
                while (it.moveToNext() && out.size < MAX_FILES) {
                    val docId = it.getString(0) ?: continue
                    val name = it.getString(1) ?: continue
                    val mime = it.getString(2)

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (depth + 1 <= MAX_DEPTH && !name.startsWith(".")) {
                            queue += Triple(docId, depth + 1, name)
                        }
                        continue
                    }

                    val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    val modified = if (it.isNull(3)) 0L else it.getLong(3)
                    val size = if (it.isNull(4)) 0L else it.getLong(4)
                    candidate(uri, name, folderName, modified, size, files, light)?.let(out::add)
                }
            }
        }

        if (out.size >= MAX_FILES) {
            Log.w(TAG, "stopped at $MAX_FILES files, library larger than expected")
        }
        return out
    }

    private fun holdsDsRom(uri: Uri): Boolean = runCatching {
        context.contentResolver.openInputStream(uri)?.use { NdsArchive.openRom(it) != null }
    }.onFailure { Log.w(TAG, "cannot read archive $uri", it) }.getOrNull() ?: false

    private fun Candidate.toRom(): Rom? = readRom()?.copy(addedAt = addedAt, size = size)

    private fun Candidate.readRom(): Rom? {
        if (console == Console.DS) return toDsRom()
        if (console == Console.SWITCH) return toSwitchRom()

        if (console == Console.PSP) return toPspRom()

        if (console == Console.GAMECUBE || console == Console.WII || console == Console.PS2) {
            return toDiscRom()
        }

        if (RetroSystem.of(console) != null) return toRetroRom()

        // Played in an emulator of the player's: nothing of the file is read, its name is its title.
        if (console.backend == Backend.NONE) {
            return Rom(uri = uri, filename = name, displayName = displayNameFromFilename(name), console = console)
        }

        if (console != Console.THREE_DS) return null

        // CIA has no magic: only the extension says what it is.
        val ext = name.substringAfterLast('.', "").lowercase()
        val header = headerReader.read(uri, cia = ext == "cia")
        // ".app" and ".3dsx" are also plain files of other kinds, and unsorted folders hold
        // them next to the games: without a 3DS signature they are not 3DS titles.
        if (ext == "app" && header == null) return null
        if (ext == "3dsx" && !startsWith3dsx(uri)) return null
        val smdh = header?.let { readSmdhWithCache(uri, it) }
        val iconFile = header?.let { h -> iconCache.fileFor(h.titleIdHex).takeIf { it.exists() } }

        return Rom(
            uri = uri,
            filename = name,
            displayName = smdh?.title ?: displayNameFromFilename(name),
            console = console,
            titleIdHex = header?.titleIdHex,
            productCode = header?.productCode,
            iconFile = iconFile,
            accentArgb = header?.let { iconCache.readAccent(it.titleIdHex) }
        )
    }

    private fun startsWith3dsx(uri: android.net.Uri): Boolean = runCatching {
        context.contentResolver.openInputStream(uri)!!.use { input ->
            val magic = ByteArray(4)
            input.read(magic) == 4 && String(magic, Charsets.US_ASCII) == "3DSX"
        }
    }.getOrDefault(false)

    private fun Candidate.toPspRom(): Rom? {
        pspRoms[this]?.let { return it }
        val fallback = Rom(
            uri = uri,
            filename = name,
            displayName = displayNameFromFilename(name),
            console = console
        )

        val data = pspReader.read(uri)
        val ambiguous = name.substringAfterLast('.', "").lowercase() in DiscImage.AMBIGUOUS_EXTENSIONS
        if (ambiguous && !data.recognised) return null
        val key = when {
            data.homebrew -> PSP_HOMEBREW_PREFIX + java.util.UUID.nameUUIDFromBytes(uri.toString().toByteArray())
            data.discId != null -> "PSP-${data.discId}"
            else -> "PSP-F%08x".format(name.lowercase().hashCode())
        }
        if (data.icon == null && data.title == null && data.discId == null) return fallback

        data.icon?.let { bitmap ->
            iconCache.writeIcon(key, bitmap)
            IconAccent.fromBitmap(bitmap)?.let { iconCache.writeAccent(key, it) }
        }
        data.title?.let { iconCache.writeTitle(key, it) }

        return fallback.copy(
            displayName = data.title ?: fallback.displayName,
            iconFile = iconCache.fileFor(key).takeIf { it.exists() },
            productCode = key,
            titleIdHex = if (data.homebrew) data.discId?.uppercase(java.util.Locale.ROOT) else null,
            accentArgb = iconCache.readAccent(key)
        ).also { pspRoms[this] = it }
    }

    private fun Candidate.toDsRom(): Rom {
        val fallback = Rom(
            uri = uri,
            filename = name,
            displayName = displayNameFromFilename(name),
            console = console
        )

        val key = ndsKeyCache[uri.toString()]
        if (key != null) {
            val icon = iconCache.fileFor(key).takeIf { it.exists() }
            val title = iconCache.readTitle(key)
            if (icon != null && title != null) {
                return fallback.copy(
                    displayName = title,
                    iconFile = icon,
                    productCode = key,
                    accentArgb = iconCache.readAccent(key)
                )
            }
        }

        val data = if (NdsArchive.isArchive(name)) ndsReader.readArchived(uri) else ndsReader.read(uri)
        val cacheKey = data.cacheKey ?: return fallback
        ndsKeyCache[uri.toString()] = cacheKey

        data.icon?.let { bitmap ->
            iconCache.writeIcon(cacheKey, bitmap)
            IconAccent.fromBitmap(bitmap)?.let { iconCache.writeAccent(cacheKey, it) }
        }
        data.title?.let { iconCache.writeTitle(cacheKey, it) }

        return fallback.copy(
            displayName = data.title ?: fallback.displayName,
            iconFile = iconCache.fileFor(cacheKey).takeIf { it.exists() },
            productCode = cacheKey,
            accentArgb = iconCache.readAccent(cacheKey)
        )
    }

    /** The engine's ROM CRC is the identity: guests find the host's game by it, whatever the file is called. */
    private fun Candidate.toRetroRom(): Rom? {
        val limit = if (console == Console.N64) MAX_N64_ROM_BYTES else MAX_RETRO_ROM_BYTES
        if (!console.usesBlastEm && !console.usesGameLink && size > limit) return null
        val productCode = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                when {
                    console.usesGameLink -> LinkCartridge.read(input, console, name, context.cacheDir)
                    console.usesBlastEm -> SegaCartridge.read(input, console, name, context.cacheDir)
                        ?.let { RetroSystem.productCode(console, it) }
                    console == Console.N64 -> RetroSystem.n64ProductCode(input, limit)
                    else -> RetroSystem.productCode(console, input.readBytes())
                }
            }
        }
            .onFailure { Log.w(TAG, "cannot read $uri", it) }.getOrNull()
        if (productCode == null && !console.usesBlastEm && !console.usesGameLink) return null
        return Rom(
            uri = uri,
            filename = name,
            displayName = displayNameFromFilename(name),
            console = console,
            productCode = productCode
        )
    }

    private fun Candidate.toDiscRom(): Rom {
        val fallback = Rom(
            uri = uri,
            filename = name,
            displayName = displayNameFromFilename(name),
            console = console
        )
        val info = discImages.read(uri, addedAt, size) ?: return fallback
        return fallback.copy(
            console = info.console,
            productCode = info.gameId,
            ps2ElfCrc = info.ps2Identity?.elfCrc,
        )
    }

    private fun Candidate.toSwitchRom(): Rom {
        val fallback = Rom(
            uri = uri,
            filename = name,
            displayName = displayNameFromFilename(name),
            console = console
        )

        val cachedId = ndsKeyCache[uri.toString()]
        if (cachedId != null) {
            val icon = iconCache.fileFor(cachedId).takeIf { it.exists() }
            val title = iconCache.readTitle(cachedId)
            if (icon != null && title != null) {
                return fallback.copy(
                    displayName = title,
                    iconFile = icon,
                    titleIdHex = cachedId,
                    accentArgb = iconCache.readAccent(cachedId)
                )
            }
        }

        val key = switchReader.titleId(uri)
            ?: eu.emufii.app.library.switchfs.SwitchReader.titleIdFromName(name)
            ?: return fallback
        ndsKeyCache[uri.toString()] = key

        return fallback.copy(
            titleIdHex = key,
            iconFile = iconCache.fileFor(key).takeIf { it.exists() },
            accentArgb = iconCache.readAccent(key)
        )
    }

    private val ndsKeyCache = HashMap<String, String>()

    private fun readSmdhWithCache(uri: Uri, header: RomHeader): SmdhData {
        val cachedIcon = iconCache.fileFor(header.titleIdHex)
        val cachedTitle = iconCache.readTitle(header.titleIdHex)
        if (cachedIcon.exists() && cachedTitle != null) {
            return SmdhData(icon = null, title = cachedTitle)
        }
        val fresh = smdhReader.read(uri, header)
        if (fresh.icon != null) {
            iconCache.writeIcon(header.titleIdHex, fresh.icon)
            IconAccent.fromBitmap(fresh.icon)?.let { iconCache.writeAccent(header.titleIdHex, it) }
        }
        if (fresh.title != null) iconCache.writeTitle(header.titleIdHex, fresh.title)
        return fresh
    }
}
