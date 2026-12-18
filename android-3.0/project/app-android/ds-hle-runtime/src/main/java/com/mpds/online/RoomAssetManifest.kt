package com.mpds.online

/** Derive the cartridge identity exclusively from the authenticated invitation.
 * These are metadata checks; each console must hash its own file before use.
 */
internal object RoomAssetManifest {
    data class Entry(val kind: String, val bytes: Long, val sha256: String) {
        fun metadata(reuse: Boolean = false): ByteArray {
            require(kind == "rom" && bytes > 0 && RoomInvitation.hash(sha256))
            return ("{\"kind\":\"$kind\",\"bytes\":$bytes,\"sha256\":\"$sha256\"" +
                (if (reuse) ",\"reuse\":true}" else "}")).toByteArray(Charsets.UTF_8)
        }
    }
    fun partnerCartridge(room: Map<String, Any?>, host: Entry): Entry? {
        if (host.kind != "rom" || room["game"] != "experimental" || room["guestBoot"] != "cartridge" ||
            (room["sdkAdapter"] ?: "auto") != "auto" ||
            room["players"] != 2.0 || room["seat"] != 2.0 || room["romSha256"] != host.sha256 ||
            room["transferRomSha256"] != host.sha256 || room["romBytes"] != host.bytes.toDouble() ||
            room["transferRomBytes"] != host.bytes.toDouble()) return null
        return DsLinkEditions.partner(host.sha256, host.bytes)?.let { Entry("rom", it.bytes, it.sha256) }
    }

    fun requestedLocalEntry(room: Map<String, Any?>, host: Entry, request: ByteArray): Entry? {
        if (host.kind != "rom") return null
        if (request.contentEquals(host.metadata(true))) return host
        return partnerCartridge(room, host)?.takeIf { request.contentEquals(it.metadata(true)) }
    }

    fun entries(admission: RoomInvitation.Admission, host: Boolean = false): List<Entry> {
        check(admission.isCurrent()) { "asset-cancelled" }
        val r = admission.room
        require(r["shareAssets"] == true && RoomInvitation.number(r["seat"]) in
            (if(host)1L else 2L)..RoomInvitation.number(r["players"]))
        val game = r["game"] as? String ?: "mpds"
        require(game in listOf("mkds", "dkr", "experimental") && r["mkdsMenu"] != true) { "asset-own-cartridge-only" }
        val romHash = r["transferRomSha256"] as? String
        require(RoomInvitation.hash(romHash))
        val romBytes = RoomInvitation.number(r["transferRomBytes"], 1, 536870912)
        val maxRom = if (game == "experimental") 536870912L else 67108864L
        require(romBytes <= maxRom)
        return listOf(Entry("rom", romBytes, romHash!!))
    }
}
