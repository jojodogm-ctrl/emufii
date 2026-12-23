package eu.emufii.app.library

import android.net.Uri
import java.io.File

internal const val PSP_HOMEBREW_PREFIX = "PSP-HB-"

// Game Link adds an online cartridge ID to games whose local settings and artwork have always used their names.
internal fun Console.libraryProductCode(code: String?): String? = if (usesGameLink) null else code

data class Rom(
    val uri: Uri,
    val filename: String,
    val displayName: String,
    val console: Console,
    val titleIdHex: String? = null,
    val productCode: String? = null,
    val iconFile: File? = null,
    val accentArgb: Int? = null,
    val ps2ElfCrc: String? = null,
    val addedAt: Long = 0L,
    val emufiiEdition: Boolean = false,
    val sourceDisplayName: String? = null,
    val size: Long = 0L,
    /** A DS file its own header does not vouch for (damaged, cut short, homebrew): its name and its settings are its own. */
    val ownName: Boolean = false,
    /** Every dump of this game the library holds, this one included, on the entry that stands for them. */
    val versions: List<Rom> = emptyList(),
    /** The group's first dump's key: favourite, name and order stay put whichever version is chosen. */
    val groupPreferenceKey: String? = null,
    val dsGoldMedal: Boolean = false,
) {
    private val pspHomebrew: Boolean get() = console == Console.PSP && productCode?.startsWith(PSP_HOMEBREW_PREFIX) == true
    val sessionId: String? get() = if (pspHomebrew) titleIdHex else titleIdHex ?: productCode
    internal val sessionTitles by lazy {
        sessionTitleKeys(displayName, filename, sourceDisplayName.takeUnless { ownName })
    }
    val metadataKey: String? get() = if (pspHomebrew) productCode else titleIdHex ?: console.libraryProductCode(productCode)
    internal val sortName = displayName.lowercase()
    val libraryKey: String = if (emufiiEdition) "$uri#emufii-edition" else uri.toString()
    val preferenceKey: String get() = groupPreferenceKey
        ?: ((if (ownName) "file:$filename" else metadataKey ?: filename) + if (emufiiEdition) ":emufii-edition" else "")
    val artworkTitle: String get() = sourceDisplayName ?: displayName
    internal val artworkTitles by lazy {
        if (ownName) listOf(artworkTitle) else listOf(artworkTitle, displayNameFromFilename(filename)).distinct()
    }

    /** The dumps this entry can play: itself alone, or every version of its game. */
    val dumps: List<Rom> get() = versions.ifEmpty { listOf(this) }

    fun holds(key: String?): Boolean = libraryKey == key || versions.any { it.libraryKey == key }
}

internal fun sessionTitleKeys(displayName: String, filename: String, sourceTitle: String?): Set<String> =
    listOfNotNull(displayName, filename.substringBeforeLast('.', filename), sourceTitle).mapTo(mutableSetOf(), ::dumpTitleKey)
