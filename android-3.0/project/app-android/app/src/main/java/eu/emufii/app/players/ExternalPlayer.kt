package eu.emufii.app.players

/** How an emulator is handed a game. */
enum class GamePass {
    /** `ACTION_VIEW` on the document. */
    ViewUri,

    ViewPath,

    /** The document's address as text in [ExternalPlayer.extra]. */
    ExtraUri,

    /** The file's path on the device in [ExternalPlayer.extra]: the emulator reads storage itself. */
    ExtraPath,

    Ps3,

    /** RetroArch's own extras, [ExternalPlayer.core] naming the libretro core. */
    RetroArch,

    /**
     * The game is installed inside the emulator and the file only names it: `-r` and the identifier the file holds,
     * as a list of words in [ExternalPlayer.extra].
     */
    IdArgs,

    /**
     * The file holds the game's number in a store: the number in [ExternalPlayer.extra], and the store, read off the
     * file's extension, in `game_source`.
     */
    StoreId,

    GameHubId,

    /** The file holds the name the game was added under in the emulator: sent as data, [ExternalPlayer.extra] its scheme. */
    IdData,
}

/**
 * An emulator the player installed, and the way a game is opened in it. [id] is what the pick stores: the package,
 * or `package#variant` for alternative launch modes and RetroArch cores.
 */
data class ExternalPlayer(
    val name: String,
    val pkg: String,
    val activity: String,
    val pass: GamePass,
    val extra: String? = null,
    /** Null for an emulator that takes the game with no action named. */
    val action: String? = ACTION_VIEW,
    val mime: String? = null,
    val core: String? = null,
    val flags: Map<String, Boolean> = emptyMap(),
    val variant: String? = null,
    val extensions: Set<String> = emptySet(),
) {
    val id: String = (core ?: variant)?.let { "$pkg#$it" } ?: pkg

    fun accepts(filename: String): Boolean =
        extensions.isEmpty() || filename.substringAfterLast('.', "").lowercase() in extensions

    /** A leading dot stands for the package, as in a manifest. */
    val activityClass: String get() = if (activity.startsWith(".")) pkg + activity else activity

    companion object {
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val ACTION_MAIN = "android.intent.action.MAIN"
    }
}

/** What the intent is made of, without Android: the contracts are pinned by `PlayerLaunchTest`. */
data class LaunchSpec(
    val pkg: String,
    val activity: String,
    val action: String?,
    val data: String?,
    val mime: String?,
    val strings: Map<String, String>,
    val ints: Map<String, Int>,
    val lists: Map<String, List<String>>,
    val flags: Map<String, Boolean>,
    /** The document the emulator must be allowed to read; null when it opens a path by itself. */
    val grant: String?,
    val streamPath: String?,
)

object PlayerLaunch {
    /** Null when the emulator wants a path and the game has none (a document outside the device's own storage). */
    fun spec(player: ExternalPlayer, uri: String, path: String?, id: String? = null, filename: String = uri): LaunchSpec? {
        if (!player.accepts(filename)) return null
        val strings = LinkedHashMap<String, String>()
        val lists = LinkedHashMap<String, List<String>>()
        val ints = LinkedHashMap<String, Int>()
        var data: String? = null
        var grant: String? = uri
        var streamPath: String? = null
        when (player.pass) {
            GamePass.ViewUri -> data = uri
            GamePass.ViewPath -> {
                data = path ?: return null
                grant = null
            }
            GamePass.ExtraUri -> strings[player.extra ?: return null] = uri
            GamePass.ExtraPath -> {
                strings[player.extra ?: return null] = path ?: return null
                grant = null
            }
            GamePass.Ps3 -> when {
                filename.endsWith(".ps3folder", ignoreCase = true) -> {
                    strings["game_dir"] = id?.takeIf { it.isNotBlank() && ".." !in it.split('/') } ?: return null
                    grant = null
                }
                player.extra != null -> strings[player.extra] = uri
                else -> {
                    streamPath = path ?: return null
                    grant = null
                }
            }
            GamePass.IdArgs -> {
                lists[player.extra ?: return null] = listOf("-r", id?.uppercase()?.takeIf(VITA_ID::matches) ?: return null)
                grant = null
            }
            GamePass.StoreId -> {
                ints[player.extra ?: return null] = id?.toIntOrNull()?.takeIf { it > 0 } ?: return null
                strings["game_source"] = stores[filename.substringAfterLast('.').lowercase()] ?: return null
                grant = null
            }
            GamePass.GameHubId -> {
                when (filename.substringAfterLast('.').lowercase()) {
                    "steam", "steamappid" -> strings["steamAppId"] = id?.toIntOrNull()?.takeIf { it > 0 }?.toString() ?: return null
                    "pcgame", "localappid", "localgameid" -> strings["localGameId"] = id?.takeIf(TARGET::matches) ?: return null
                    else -> return null
                }
                grant = null
            }
            GamePass.IdData -> {
                data = (player.extra ?: return null) + ":" + (id?.takeIf(TARGET::matches) ?: return null)
                grant = null
            }
            GamePass.RetroArch -> {
                val core = player.core ?: return null
                strings["ROM"] = path ?: return null
                val library = if (core == "azahar") "azahar_libretro.so" else "${core}_libretro_android.so"
                strings["LIBRETRO"] = "/data/data/${player.pkg}/cores/$library"
                strings["CONFIGFILE"] = "/storage/emulated/0/Android/data/${player.pkg}/files/retroarch.cfg"
                strings["IME"] = "com.android.inputmethod.latin/.LatinIME"
                strings["DATADIR"] = "/data/data/${player.pkg}"
                strings["SDCARD"] = "/storage/emulated/0"
                strings["EXTERNAL"] = "/storage/emulated/0/Android/data/${player.pkg}/files"
                grant = null
            }
        }
        return LaunchSpec(
            pkg = player.pkg,
            activity = player.activityClass,
            action = if (player.pass == GamePass.RetroArch) ExternalPlayer.ACTION_MAIN else player.action,
            data = data,
            mime = player.mime.takeIf { data != null },
            strings = strings,
            ints = ints,
            lists = lists,
            flags = player.flags,
            grant = grant,
            streamPath = streamPath,
        )
    }

    /** The stores GameNative knows, by the extension of the file it writes for a game of theirs. */
    val stores = mapOf(
        "steam" to "STEAM", "steamappid" to "STEAM", "epic" to "EPIC", "gog" to "GOG", "amazon" to "AMAZON",
        "pcgame" to "CUSTOM_GAME", "localappid" to "CUSTOM_GAME", "localgameid" to "CUSTOM_GAME",
    )

    /** True for a player that is told an identifier read from the file rather than given the file. */
    fun wantsId(player: ExternalPlayer, filename: String): Boolean = when (player.pass) {
        GamePass.IdArgs, GamePass.StoreId, GamePass.GameHubId, GamePass.IdData -> true
        GamePass.Ps3 -> filename.endsWith(".ps3folder", ignoreCase = true)
        else -> false
    }

    fun shortcutId(player: ExternalPlayer, filename: String, text: String): String? {
        val tag = when (val ext = filename.substringAfterLast('.').lowercase()) {
            "dpt" -> if (player.pass == GamePass.IdArgs) "vita_game_id" else "scummvm_id"
            "steam" -> "steamappid"
            "pcgame" -> "localgameid"
            else -> ext
        }
        val lines = text.removePrefix("\uFEFF").lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
        val first = lines.firstOrNull() ?: return null
        if (!first.startsWith('[')) return if (tag == "ps3folder") first else first.takeWhile { !it.isWhitespace() }
        return lines.firstOrNull { it.startsWith("[$tag]", ignoreCase = true) }
            ?.substringAfter(']')?.trim()?.takeIf { it.isNotEmpty() }
    }

    private val TARGET = Regex("[A-Za-z0-9_.\\-]+")

    /** A Vita title: four letters and five digits, `PCSB00123`. */
    val VITA_ID = Regex("[A-Z]{4}[0-9]{5}")

    /**
     * The path behind a document of the system's storage provider, whose id is `volume:relative/path`: `primary` is
     * the device's own storage, anything else a card under `/storage`.
     */
    fun pathOf(authority: String?, documentId: String?): String? {
        if (authority != "com.android.externalstorage.documents" || documentId == null) return null
        val volume = documentId.substringBefore(':', "")
        val relative = documentId.substringAfter(':', "")
        if (volume.isEmpty() || relative.isEmpty() || relative.split('/').any { it == ".." }) return null
        return if (volume == "primary") "/storage/emulated/0/$relative" else "/storage/$volume/$relative"
    }
}
