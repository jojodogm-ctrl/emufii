package com.mpds.online

/** Host half of the guest-lobby personal-save round (RoomGuestLobby "save-request" /
 * "save-ready" / "save-readiness", then "prepare" with its "saveBinding").
 * Only cartridges whose players each bring their own progress ask for saves:
 * a Pokémon trade between two copies of one save is not a trade. Games already
 * published keep askPlayerSaves=false. Pure state: the session owns the wire. */
internal class RoomHostSaves(private val players:Int,private val generation:Long,private val romSha256:String) {
    private val ready=sortedSetOf<Int>()
    var hostSave:ByteArray?=null; private set

    init { require(players in 2..8 && generation in 1..1000000 && HASH.matches(romSha256)) }

    /** RoomLobbySavePolicy.binding fields, game "experimental" only (guestBoot cartridge). */
    val binding:Map<String,Any?> get()=mapOf("generation" to generation,"game" to "experimental","romSha256" to romSha256)
    fun request():Map<String,Any?> =mapOf("type" to "save-request")+binding
    fun readiness():Map<String,Any?> =mapOf("type" to "save-readiness")+binding+
        mapOf("readiness" to (1..players).map {mapOf("seat" to it,"ready" to (it in ready))})

    /** P1 chose its own save (null = play without one) before the round was requested. */
    fun selectHost(bytes:ByteArray?) {
        check(1 !in ready){"host-save-selected"}
        if(bytes!=null)RoomLobbySavePolicy.validateSize(bytes.size,"experimental")
        hostSave=bytes?.copyOf();ready.add(1)
    }
    /** A guest's "save-ready". Its bytes never reach the host: each console loads its own. */
    fun accept(seat:Int,message:Map<String,Any?>) {
        require(seat in 2..players && seat !in ready){"save-ready-seat"}
        require(message.keys==setOf("type","generation","game","romSha256") && message["type"]=="save-ready"){"save-ready-fields"}
        val g=message["generation"]
        require(g is Number && g.toDouble()==generation.toDouble() && message["game"]=="experimental" &&
            message["romSha256"]==romSha256){"save-binding"}
        ready.add(seat)
    }
    val complete get()=ready.size==players
    fun clear(){hostSave?.fill(0);hostSave=null}

    companion object {
        private val HASH=Regex("[0-9a-f]{64}")
        /** Same SHA256 as the registry's Pokémon entries: HeartGold IPKE, SoulSilver IPGE, Pearl APAE,
         * Platinum CPUE, Black IRBO, White IRAO, Black 2 IREO, White 2 IRDO. */
        val PERSONAL_SAVE_ROMS=setOf(
            "65f02a56842b75aa92d775d56d657a56fe3fa993550b04dc20704ab82d760105",
            "51d0f94a16af7d77c067b4cb7d821ba890a13203a2e2c76049623332c0582e20",
            "2dcc471033d1757ee572415f5773a77af67b350ad59e2aeb3fc28c1402c3a84c",
            "fbce4c4def0c7797f8dd238a3d7a5e48b4a7e3abd86890ac65f6321cef781bdb",
            "b9979189d299a0231d01c8885c0d054b706976ffc75427ca59d84e0ce1493034",
            "b288bb061fd646894f5059f55cd0a1efb13b4f0cfd3d9e06e9e42a5bd9431ac6",
            "2e6b2415354aa41471bc7617068dce059a59931bf5c4348a264f8043f297683a",
            "3e50aec3db401332175a5d2b5fe2a68ac1a05ec63995dba9d1506b1b51837446",
            // Advance Wars: Dual Strike (AWRE): each player keeps their own unlocked COs and maps.
            "834860dd973b04984f1ed9cfdfb7e5cb0a108dad4ee37902baffb60ab7621743") + RoomHlePolicy.MPDS_CARTRIDGES
        fun required(game:String,romSha256:String)=game=="experimental" && romSha256 in PERSONAL_SAVE_ROMS
    }
}
