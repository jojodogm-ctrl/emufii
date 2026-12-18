package com.mpds.online

import com.mpds.online.RoomInvitation.Companion.check
import com.mpds.online.RoomInvitation.Companion.digest
import com.mpds.online.RoomInvitation.Companion.game
import com.mpds.online.RoomInvitation.Companion.hex
import com.mpds.online.RoomInvitation.Companion.number
import com.mpds.online.RoomInvitation.Companion.obj

/** Exact admission metadata policy from the web identity modules. */
internal object RoomInvitationIdentity {
    private const val EXP_PROFILE = "experimental-sdk-room-v2"

    fun validate(r: Map<String, Any?>, selected: RoomDirectory.Snapshot) {
        val game = game(selected); val players = selected.settings.players
        check(game in listOf("mkds", "dkr", "experimental") && r["mkdsMenu"] != true, "invitation-profile")
        val rom: Any?; val bytes: Long; val set: Any?
        if (game == "experimental") {
            val settings = selected.settings
            val boot = if (settings.guestBoot == RoomDirectory.GuestBoot.CARTRIDGE) "cartridge" else "download-play"
            check(r["profile"] == EXP_PROFILE && r["sdkPipeline"] == "experimental-wm-freedownload-v2" &&
                number(r["romBytes"]) == settings.romBytes && r["guestBoot"] == boot &&
                (r["sdkAdapter"] ?: "auto")==settings.sdkAdapter && RoomHlePolicy.valid(settings.sdkAdapter,boot,players), "invitation-profile")
            rom = settings.romSha256; bytes = settings.romBytes!!
            val suffix=if(settings.sdkAdapter=="auto")"" else "${settings.sdkAdapter}\n"
            set = hex(digest(("$EXP_PROFILE\n$rom\n$bytes\n$players\n$boot\n"+suffix).toByteArray()))
        } else {
            val pin = obj(RoomInvitationPins.games[game])
            rom = pin["rom"]; bytes = number(pin["bytes"])
            check(r["profile"] == pin["profile"] && r["sdkPipeline"] == pin["pipeline"], "invitation-profile")
            set = if (game == "mkds") obj(pin["cold"])[players.toString()] else pin["set"]
        }
        check(r["romSha256"] == rom && r["setSha256"] == set && r["snapshotSha256"] == "" &&
            r["savedAid"] == -1.0, "invitation-identity")
        check(r["transferRomSha256"] == rom && number(r["transferRomBytes"]) == bytes, "invitation-assets")
    }
}
