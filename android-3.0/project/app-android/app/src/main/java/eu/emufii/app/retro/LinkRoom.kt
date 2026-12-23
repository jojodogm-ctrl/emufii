package eu.emufii.app.retro

import eu.emufii.app.compat.CompatDb
import eu.emufii.app.library.Console

internal enum class LinkSave(val generation: Int, val bytes: Int) {
    RBY(1, 32768), GS(2, 32768), CRYSTAL(2, 32768),
    RS(3, 131072), EMERALD(3, 131072), FRLG(3, 131072),
}

internal data class LinkGame(
    val id: String,
    val name: String,
    val save: LinkSave?,
    val french: Boolean,
    val wireless: Boolean,
    val single: Boolean,
    val multiPak: Boolean = true,
) {
    fun tradesWith(other: LinkGame): Boolean =
        save != null && save.generation == other.save?.generation && french == other.french
}

internal enum class LinkMode(val tag: String) {
    SINGLE("S"), WIRELESS("W"), TRADE("T"), WIRELESS_TRADE("R");

    val trade get() = this == TRADE || this == WIRELESS_TRADE
}

internal class LinkRoom private constructor(val mode: LinkMode, val host: LinkGame, val guest: LinkGame) {
    val id get() = "GL2:${mode.tag}:${host.id}:${guest.id}"

    fun title(game: String): String = when (mode) {
        LinkMode.SINGLE -> "$game · Single-Pak"
        LinkMode.WIRELESS -> "$game · Wireless"
        else -> {
            val cable = if (mode == LinkMode.TRADE) "Cable" else "Wireless"
            val language = if (host.french) "FR" else "EN"
            "${host.name} ↔ ${guest.name} · $language · $cable"
        }
    }

    companion object {
        fun choices(host: LinkGame, library: List<LinkGame>): List<LinkRoom> = buildList {
            if (host.single) add(LinkRoom(LinkMode.SINGLE, host, host))
            if (host.wireless) add(LinkRoom(LinkMode.WIRELESS, host, host))
            if (host.save != null) {
                for (other in (listOf(host) + library).distinctBy { it.id }.filter(host::tradesWith)) {
                    add(LinkRoom(LinkMode.TRADE, host, other))
                    if (host.wireless && other.wireless) add(LinkRoom(LinkMode.WIRELESS_TRADE, host, other))
                }
            }
        }

        fun guestId(code: String?, console: Console?, db: CompatDb): String? {
            if (console?.usesGameLink != true || db.supportsStandardLink(console, code)) return code
            return read(code, console, db)?.guest?.id
        }

        fun read(code: String?, console: Console?, db: CompatDb): LinkRoom? {
            if (code == null || console == null || !console.usesGameLink || code.length > 64) return null
            val parts = code.split(':')
            if (parts.size != 4 || parts.first() != "GL2") return null
            val host = db.linkGame(console, parts[2]) ?: return null
            val guest = db.linkGame(console, parts[3]) ?: return null
            return choices(host, listOf(guest)).firstOrNull { it.id == code }
        }
    }
}
