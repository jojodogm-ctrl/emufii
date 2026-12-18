package eu.emufii.app.psp

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.edit
import androidx.documentfile.provider.DocumentFile
import eu.emufii.app.library.psp.PspUmdReader
import eu.emufii.app.library.psp.ParamSfo
import java.io.File
import java.util.Properties

sealed interface PpssppConfigResult {
    data object Success : PpssppConfigResult
    data object NotConfigured : PpssppConfigResult
    data object PermissionMissing : PpssppConfigResult
    data object InvalidRoot : PpssppConfigResult
    data object UnknownDiscId : PpssppConfigResult
    data object ActiveOverrides : PpssppConfigResult
    data class Failure(val detail: String) : PpssppConfigResult
}

/** Edits PSP/SYSTEM/<DISC_ID>_ppsspp.ini through a SAF grant on PPSSPP's memory stick; PPSSPP loads it at boot. */
class PpssppConfigStore(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val backups = File(appContext.filesDir, BACKUP_DIR)

    fun rootUri(): Uri? = prefs.getString(KEY_ROOT, null)?.let(Uri::parse)

    fun rootLabel(): String? = rootUri()?.let { uri ->
        runCatching { DocumentsContract.getTreeDocumentId(uri) }
            .getOrNull()
            ?.substringAfter(':')
            ?.takeIf(String::isNotBlank)
            ?: uri.lastPathSegment
    }

    fun isReady(): Boolean {
        val uri = rootUri() ?: return false
        return hasPersistedWrite(uri) && resolveSystem(uri) != null
    }

    /** Call from an ACTION_OPEN_DOCUMENT_TREE result, while its grant is still attached. */
    fun configureRoot(uri: Uri): PpssppConfigResult {
        val previous = rootUri()
        if (previous != null && previous != uri && backupFiles().isNotEmpty()) {
            return PpssppConfigResult.ActiveOverrides
        }
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        return runCatching {
            resolver.takePersistableUriPermission(uri, flags)
            if (!hasPersistedWrite(uri)) return PpssppConfigResult.PermissionMissing
            if (resolveSystem(uri) == null) return PpssppConfigResult.InvalidRoot
            prefs.edit { putString(KEY_ROOT, uri.toString()) }
            PpssppConfigResult.Success
        }.getOrElse { PpssppConfigResult.Failure(it.message ?: it.javaClass.simpleName) }
    }

    fun applyPrivate(
        gameUri: Uri,
        productCode: String?,
        filename: String?,
        displayName: String?,
        hostedServer: String?,
    ): PpssppConfigResult = apply(gameUri, productCode, filename, displayName, managePortOffset = hostedServer != null) {
        if (hostedServer == null) PpssppIni.privateConfig(it) else PpssppIni.hostedConfig(it, hostedServer)
    }

    fun applyPublic(
        gameUri: Uri,
        productCode: String?,
        filename: String?,
        displayName: String?,
        host: String,
    ): PpssppConfigResult = apply(gameUri, productCode, filename, displayName) { PpssppIni.publicConfig(it, host) }

    private data class ProfileIds(val current: String?, val legacy: String?)

    fun profileId(gameUri: Uri, productCode: String?, filename: String?, displayName: String?): String? =
        profileIds(gameUri, productCode, filename, displayName).current

    private fun profileIds(gameUri: Uri, productCode: String?, filename: String?, displayName: String?): ProfileIds {
        val launchName = PpssppGameProfile.launchName(gameUri.toString())
        val imported = PpssppIni.resolveDiscId(productCode, filename, displayName)
        if (filename?.endsWith(".pbp", true) == true || launchName?.endsWith(".pbp", true) == true) {
            val sfo = PspUmdReader(appContext).pbpSfo(gameUri) ?: return ProfileIds(null, imported)
            val fields = ParamSfo.read(sfo, includeDiscTotal = true)
            // Older imports used the SFO's borrowed retail ID for their backup.
            val legacy = PpssppIni.resolveDiscId(fields["DISC_ID"], null, null) ?: imported
            return ProfileIds(PpssppGameProfile.pbpProfileId(fields, launchName), legacy)
        }
        return ProfileIds(imported, imported)
    }

    private fun apply(
        gameUri: Uri,
        productCode: String?,
        filename: String?,
        displayName: String?,
        managePortOffset: Boolean = false,
        edit: (String) -> String,
    ): PpssppConfigResult {
        val (id, legacy) = profileIds(gameUri, productCode, filename, displayName)
        if (id == null) return PpssppConfigResult.UnknownDiscId
        if (legacy != null && legacy != id) {
            val restored = restoreProfile(legacy)
            if (restored != PpssppConfigResult.Success) return restored
        }
        val uri = rootUri() ?: return PpssppConfigResult.NotConfigured
        if (!hasPersistedWrite(uri)) return PpssppConfigResult.PermissionMissing
        val system = resolveSystem(uri) ?: return PpssppConfigResult.InvalidRoot
        return runCatching {
            val backup = backupFile(id)
            if (backup.exists() && ("PortOffset" in readBackup(backup).snapshot.values) != managePortOffset) {
                // A new mode owns different keys. Restore the previous mode before taking its replacement snapshot.
                val restored = restoreProfile(id)
                if (restored != PpssppConfigResult.Success) return restored
            }
            val name = gameConfigName(id)
            var target = system.child(name)
            val existed = target != null
            val current = target?.let(::readText).orEmpty()
            if (!backup.exists()) {
                writeBackup(backup, uri, PpssppIni.snapshot(current, existed, managePortOffset))
            }
            if (target == null) {
                target = system.createFile("application/octet-stream", name)
                    ?: error("PPSSPP game config could not be created")
            }
            writeVerified(target, edit(current))
            PpssppConfigResult.Success
        }.getOrElse { PpssppConfigResult.Failure(it.message ?: it.javaClass.simpleName) }
    }

    fun restorePublic(
        gameUri: Uri,
        productCode: String?,
        filename: String?,
        displayName: String?,
    ): PpssppConfigResult {
        val (current, legacy) = profileIds(gameUri, productCode, filename, displayName)
        for (id in listOfNotNull(current, legacy).distinct()) {
            val restored = restoreProfile(id)
            if (restored != PpssppConfigResult.Success) return restored
        }
        return PpssppConfigResult.Success
    }

    private fun restoreProfile(id: String): PpssppConfigResult {
        val backup = backupFile(id)
        // Never put in private mode: nothing to restore, and no folder grant needed.
        if (!backup.exists()) return PpssppConfigResult.Success
        val uri = rootUri() ?: return PpssppConfigResult.NotConfigured
        if (!hasPersistedWrite(uri)) return PpssppConfigResult.PermissionMissing
        val system = resolveSystem(uri) ?: return PpssppConfigResult.InvalidRoot
        return runCatching {
            val saved = readBackup(backup)
            check(saved.rootUri == uri.toString()) { "PPSSPP memory stick changed" }
            val name = gameConfigName(id)
            var target = system.child(name)
            val current = target?.let(::readText).orEmpty()
            val restored = PpssppIni.restore(current, saved.snapshot)
            if (!saved.snapshot.fileExisted && PpssppIni.hasNoAssignments(restored)) {
                target?.let { check(it.delete()) { "PPSSPP game config could not be removed" } }
            } else {
                if (target == null) {
                    target = system.createFile("application/octet-stream", name)
                        ?: error("PPSSPP game config could not be restored")
                }
                writeVerified(target, restored)
            }
            check(backup.delete()) { "PPSSPP backup could not be retired" }
            PpssppConfigResult.Success
        }.getOrElse { PpssppConfigResult.Failure(it.message ?: it.javaClass.simpleName) }
    }

    private data class StoredBackup(
        val rootUri: String,
        val snapshot: PpssppNetworkSnapshot,
    )

    private fun resolveSystem(uri: Uri): DocumentFile? {
        val root = DocumentFile.fromTreeUri(appContext, uri)?.takeIf { it.isDirectory }
            ?: return null
        val psp = root.child("PSP")?.takeIf { it.isDirectory } ?: return null
        val system = psp.child("SYSTEM")?.takeIf { it.isDirectory } ?: return null
        val global = system.child("ppsspp.ini")?.takeIf { it.isFile } ?: return null
        // Stronger than DocumentFile's capability flags, which some providers overstate.
        runCatching { resolver.openInputStream(global.uri)?.use { it.read() } }.getOrNull()
            ?: return null
        return system
    }

    private fun hasPersistedWrite(uri: Uri): Boolean = resolver.persistedUriPermissions.any {
        it.uri == uri && it.isReadPermission && it.isWritePermission
    }

    private fun readText(file: DocumentFile): String = resolver.openInputStream(file.uri)
        ?.bufferedReader(Charsets.UTF_8)
        ?.use { it.readText() }
        ?: error("PPSSPP game config could not be read")

    private fun writeVerified(file: DocumentFile, text: String) {
        resolver.openOutputStream(file.uri, "wt")
            ?.bufferedWriter(Charsets.UTF_8)
            ?.use { writer ->
                writer.write(text)
                writer.flush()
            }
            ?: error("PPSSPP game config could not be written")
        check(readText(file) == text) { "PPSSPP game config verification failed" }
    }

    private fun writeBackup(file: File, root: Uri, snapshot: PpssppNetworkSnapshot) {
        backups.mkdirs()
        val properties = Properties().apply {
            setProperty(BACKUP_ROOT, root.toString())
            setProperty(BACKUP_EXISTED, snapshot.fileExisted.toString())
            snapshot.values.forEach { (key, value) ->
                setProperty("$key.present", value.present.toString())
                if (value.present) setProperty("$key.value", value.value)
            }
        }
        val temporary = File(backups, ".${file.name}.tmp")
        temporary.outputStream().use { properties.store(it, null) }
        check(temporary.renameTo(file)) { "PPSSPP backup could not be published" }
    }

    private fun readBackup(file: File): StoredBackup {
        val properties = Properties().apply { file.inputStream().use(::load) }
        val keys = if (properties.containsKey("PortOffset.present")) PRIVATE_NETWORK.keys + "PortOffset" else PRIVATE_NETWORK.keys
        val values = keys.associateWith { key ->
            val present = properties.getProperty("$key.present")?.toBooleanStrictOrNull() ?: false
            PpssppIniValue(present, properties.getProperty("$key.value").orEmpty())
        }
        return StoredBackup(
            rootUri = properties.getProperty(BACKUP_ROOT) ?: error("PPSSPP backup has no root"),
            snapshot = PpssppNetworkSnapshot(
                fileExisted = properties.getProperty(BACKUP_EXISTED)?.toBooleanStrictOrNull() ?: false,
                values = values,
            ),
        )
    }

    private fun backupFile(id: String): File = File(backups, "$id.properties")
    private fun backupFiles(): List<File> = backups.listFiles { file ->
        file.isFile && file.extension == "properties"
    }?.toList().orEmpty()

    private fun gameConfigName(id: String) = "${id}_ppsspp.ini"

    private fun DocumentFile.child(name: String): DocumentFile? =
        listFiles().firstOrNull { it.name.equals(name, ignoreCase = true) }

    private companion object {
        const val PREFS = "emufii_ppsspp"
        const val KEY_ROOT = "memory_stick_root"
        const val BACKUP_DIR = "ppsspp-network-backups"
        const val BACKUP_ROOT = "rootUri"
        const val BACKUP_EXISTED = "fileExisted"
    }
}
