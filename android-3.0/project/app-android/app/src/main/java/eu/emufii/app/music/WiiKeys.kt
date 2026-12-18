package eu.emufii.app.music

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import eu.emufii.app.dolphin.DolphinTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.InputStream

/**
 * The Wii common key, which the music library does not carry: it comes from the player's own console. Dolphin reads a
 * BootMii `keys.bin` in the `Wii` folder of its user folder, which it publishes as a document provider,
 * `<package>.user`; the player grants that folder once. Without Dolphin, or without the file in it, the player picks a
 * `keys.bin` or an `otp.bin` and the key alone is kept, in the app's own storage. Without a key, Wii music stays off.
 */
internal object WiiKeys {
    private const val KEY_SIZE = 16

    /** A whole BootMii `keys.bin`; an `otp.bin` is no longer. */
    private const val MATERIAL_SIZE = 0x400
    private val keysPath = listOf("Wii", "keys.bin")
    private val _available = MutableStateFlow(false)
    val available = _available.asStateFlow()

    fun emulator(context: Context): String? = DolphinTarget.packages.firstOrNull { pkg ->
        runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess
    }

    /** Where the system picker opens: Dolphin's own folder, ready to be granted. */
    fun folder(context: Context): Uri? = emulator(context)?.let { DocumentsContract.buildRootUri("$it.user", "root") }

    fun asksFolder(context: Context): Boolean = asksFolder(emulator(context) != null, trees(context).isNotEmpty())

    fun validFolder(context: Context, folder: Uri): Boolean =
        folder in trees(context) && firstAccepted(listOf({ keysIn(context, folder) }), MusicNative::validatedWiiKeyOffset)

    private fun sources(context: Context) = buildList<() -> ByteArray?> {
        for (tree in runCatching { trees(context) }.getOrDefault(emptyList())) add { keysIn(context, tree) }
        add { kept(context).takeIf { it.length() == KEY_SIZE.toLong() }?.readBytes() }
    }

    fun read(context: Context): Boolean =
        firstAccepted(sources(context), MusicNative::setWiiKeys).also { _available.value = it }

    fun <T> withRetailKey(context: Context, use: (ByteArray) -> T): T? =
        withRetailKey(sources(context), MusicNative::validatedWiiKeyOffset, use)

    internal fun <T> withRetailKey(
        sources: List<() -> ByteArray?>,
        accept: (ByteArray) -> Int,
        use: (ByteArray) -> T,
    ): T? {
        for (source in sources) {
            val material = runCatching { source() }.getOrNull() ?: continue
            val key = try {
                keyAt(material, accept(material))
            } finally {
                material.fill(0)
            } ?: continue
            return try {
                use(key)
            } finally {
                key.fill(0)
            }
        }
        return null
    }

    /** A console dump also holds that console's private keys: of the file the player picked, only the common key is kept. */
    fun keep(context: Context, file: Uri): Boolean {
        val source = { context.contentResolver.openInputStream(file)?.use { it.head(MATERIAL_SIZE) } }
        return withRetailKey(listOf(source), MusicNative::setWiiKeys) { key ->
            runCatching { kept(context).apply { parentFile?.mkdirs() }.writeBytes(key) }.isSuccess
        } == true
    }

    /** Dolphin's folder is asked for first; once it is granted, or without Dolphin, the player picks a file. */
    internal fun asksFolder(installed: Boolean, granted: Boolean): Boolean = installed && !granted

    /** `Wii/keys.bin` under [root], where Dolphin's IOSC reads its own; [children] lists a folder as document id to name. */
    internal fun keysDocument(root: String, children: (String) -> List<Pair<String, String>>): String? =
        keysPath.fold<String, String?>(root) { parent, name ->
            parent?.let { children(it).firstOrNull { (_, display) -> display.equals(name, ignoreCase = true) }?.first }
        }

    /** [accept] is the music library, answering where the key sits or -1: a source it refuses leaves the next its turn. */
    internal fun firstAccepted(sources: List<() -> ByteArray?>, accept: (ByteArray) -> Int): Boolean =
        withRetailKey(sources, accept) { true } == true

    internal fun keyAt(material: ByteArray, offset: Int): ByteArray? =
        if (offset in 0..material.size - KEY_SIZE) material.copyOfRange(offset, offset + KEY_SIZE) else null

    private fun trees(context: Context): List<Uri> {
        val authorities = DolphinTarget.packages.map { "$it.user" }
        return context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission && it.uri.authority in authorities && DocumentsContract.isTreeUri(it.uri) }
            .sortedByDescending { it.persistedTime }
            .map { it.uri }
    }

    private fun keysIn(context: Context, tree: Uri): ByteArray? {
        val document = keysDocument(DocumentsContract.getTreeDocumentId(tree)) { children(context, tree, it) } ?: return null
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, document)
        return context.contentResolver.openInputStream(uri)?.use { it.head(MATERIAL_SIZE) }
    }

    private fun children(context: Context, tree: Uri, parent: String): List<Pair<String, String>> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return buildList {
            context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getString(1))
            }
        }
    }

    private fun kept(context: Context) = File(File(context.noBackupFilesDir, "music"), "wii.key")

    // InputStream.readNBytes only exists from Android 13.
    private fun InputStream.head(limit: Int): ByteArray {
        val bytes = ByteArray(limit)
        try {
            var filled = 0
            while (filled < limit) {
                val count = read(bytes, filled, limit - filled)
                if (count <= 0) break
                filled += count
            }
            return bytes.copyOf(filled)
        } finally {
            bytes.fill(0)
        }
    }
}
