package com.mpds.online

object RoomHlePolicy {
    internal const val DQ9_SOURCE_LIFECYCLE_PROTOCOL = "dq9SourceLifecycleProtocol"
    internal const val ROF_SOURCE_LIFECYCLE_PROTOCOL = "rofSourceLifecycleProtocol"
    internal const val ROW_JOURNAL_PROTOCOL = "rowJournalProtocol"
    internal const val ROW_JOURNAL_LEAD = "rowJournalLead"
    internal val MPDS_CARTRIDGES = setOf(
        "28ce638914e3304eab95167cd17dc1ef893d226c18f9395683d5cbdf2e35ee2f",
        "9e4864f6061792059ec10d51ead20908d4b92f537dd1d1023f28a391af6c7a3b"
    )

    private const val NSMB_ROM = "dd2e519a9e46134e213e6e63dd2b478d9a258627769b777baddb2316dc21b81d"
    private const val TETRIS_ROM = "b35a78102fb5a5249ae4f3cf06ae9bc747a596833eeec14ce14a9aed82f99b08"
    private const val JUS_ROM = "a9c9bf89e6d99548b7c87e822b217c3fb74ef25186535b06193a6fb73d0d6d27"
    private const val SLAM_ROM = "ca4242d7f88a4b8c4c84e28adcebb3ff558e11863c31d3e83c848a4a230715dc"
    private const val SLAM_ROM_BYTES = 67_108_864L
    private const val ABMP_ROM = "e4dbab34fdaedbcfc17e10e6482528fb69ad79d1e12660860e7690d5bc60ef44"
    private const val ABMP_ROM_BYTES = 8_388_608L
    private const val CONTRA_ROM = "35c976c5e0037e4bc556a76311d8ac9c1b7eea8a29d5793235454bde2e2eeff8"
    private const val CONTRA_ROM_BYTES = 33_554_432L
    private const val DQ9_ROM = "f305494b1059b2bea0b253777f660018b4cc5e74c43ac422732de6bbe7a63b1f"
    private const val DQ9_ROM_BYTES = 268_435_456L
    private const val ROF_ROM = "0e27f7eb39026549d40e376379c86831e651ed7c4efba0dd9f0930012a787fbb"
    private const val ROF_ROM_BYTES = 134_217_728L
    private const val SLAM_ROW_JOURNAL_LEAD = 13 // Le banc à 300 ms tient la cadence avec cette avance dès le démarrage.
    private data class RowJournalProfile(val romBytes: Long, val leadAtTwo: Int, val leadAtFour: Int = 0)
    private val testRowJournalProfiles = mapOf(
        "4e5517197cbf60c9784279e646c3d778e1ce34977fec730e97554aef4c428d31" to RowJournalProfile(134_217_728L, 13),
        NSMB_ROM to RowJournalProfile(33_554_432L, leadAtTwo = 13, leadAtFour = 18),
        "1544595c57ac1e1d8ac6b38d50a5a78e5428b5a6b4e788c2ea31718c60d3d30e" to RowJournalProfile(16_777_216L, 13),
        TETRIS_ROM to RowJournalProfile(16_777_216L, if (BuildConfig.SDK_BLOCKS) 0 else 18)
    )
    internal val slamRowJournalEnabled: Boolean
        get() = BuildConfig.DS_MULTIPLAYER
    internal val rofSourceLifecycleEnabled: Boolean
        get() = BuildConfig.DEBUG && BuildConfig.TEST_HLE

    internal fun slamRowJournalLead(settings: RoomDirectory.Settings, enabled: Boolean = slamRowJournalEnabled): Int =
        if (enabled && settings.game == RoomDirectory.Game.EXPERIMENTAL &&
            isSlamCartridge(settings.romSha256, settings.romBytes, settings.players) &&
            settings.guestBoot == RoomDirectory.GuestBoot.CARTRIDGE && settings.sdkAdapter == "auto")
            SLAM_ROW_JOURNAL_LEAD else 0

    private fun testRowJournalLead(settings: RoomDirectory.Settings, enabled: Boolean): Int {
        if (!enabled || settings.game != RoomDirectory.Game.EXPERIMENTAL ||
            settings.guestBoot != RoomDirectory.GuestBoot.CARTRIDGE || settings.sdkAdapter != "auto") return 0
        return testRowJournalLead(settings.romSha256, settings.romBytes, settings.players)
    }

    private fun testRowJournalLead(sha: String?, bytes: Long?, players: Int): Int {
        if (players == 2 && DsLinkEditions.usesTradeJournal(sha, bytes)) return 24
        val profile = testRowJournalProfiles[sha] ?: return 0
        if (bytes != profile.romBytes) return 0
        return when (players) {
            2 -> profile.leadAtTwo
            4 -> profile.leadAtFour
            else -> 0
        }
    }

    internal fun allowsCartridgeRowJournal(
        lead: Int, sha: String, bytes: Long, players: Int,
        slamEnabled: Boolean = slamRowJournalEnabled,
        testEnabled: Boolean = BuildConfig.DS_MULTIPLAYER
    ): Boolean {
        if (lead !in 2..64) return false
        if (slamEnabled && isSlamCartridge(sha, bytes, players)) return true
        return testEnabled && lead == testRowJournalLead(sha, bytes, players)
    }

    internal fun rowJournalLead(
        settings: RoomDirectory.Settings,
        slamEnabled: Boolean = slamRowJournalEnabled,
        testEnabled: Boolean = BuildConfig.DS_MULTIPLAYER
    ): Int {
        val slam = slamRowJournalLead(settings, slamEnabled)
        return if (slam != 0) slam else testRowJournalLead(settings, testEnabled)
    }

    internal fun guestRowJournalLead(
        prepare: Map<String, Any?>,
        settings: RoomDirectory.Settings,
        slamEnabled: Boolean = slamRowJournalEnabled,
        testEnabled: Boolean = BuildConfig.DS_MULTIPLAYER
    ): Int {
        val exact = testRowJournalLead(settings, testEnabled)
        if (ROW_JOURNAL_LEAD !in prepare) {
            require(exact == 0)
            return 0
        }
        val lead = parseSlamRowJournalLead(prepare[ROW_JOURNAL_LEAD],
            exact != 0 || slamRowJournalLead(settings, slamEnabled) != 0)
        require(exact == 0 || lead == exact)
        return lead
    }

    internal fun isSlamCartridge(romSha256: String?, romBytes: Long?, players: Int): Boolean =
        romSha256 == SLAM_ROM && romBytes == SLAM_ROM_BYTES && players == 2

    fun isNsmbCartridge(romSha256: String): Boolean = romSha256 == NSMB_ROM

    internal fun isAbmpCartridge(romSha256: String?, romBytes: Long): Boolean =
        romSha256 == ABMP_ROM && romBytes == ABMP_ROM_BYTES

    /** Uses the verified inner invitation, whose room identity is shared by both seats. */
    internal fun abmpDownloadDigest(room: Map<String, Any?>): ByteArray? {
        if (room["game"] != "experimental" || room["guestBoot"] != "download-play" ||
            room["sdkAdapter"] != "sdk300-dev" || room["players"] != 2.0 ||
            room["romSha256"] != ABMP_ROM || room["romBytes"] != ABMP_ROM_BYTES.toDouble()) return null
        val id = RoomInvitation.string(room["room"])
        val epoch = RoomInvitation.string(room["epoch"])
        val set = RoomInvitation.string(room["setSha256"])
        return RoomInvitation.digest("emufii-abmp-download-v1\u0000$id\u0000$epoch\u0000$set".toByteArray(Charsets.UTF_8))
    }

    /** Local retirement for the qualified cartridge owner profiles. */
    internal fun localStopSupported(room: Map<String, Any?>): Boolean {
        if (room["game"] != "experimental" || room["guestBoot"] != "cartridge") return false
        val players = room["players"] as? Double ?: return false
        val seat = room["seat"] as? Double ?: return false
        if (seat !in 1.0..players || seat != seat.toInt().toDouble()) return false
        return when (room["sdkAdapter"]) {
            "jus-rf" -> (players == 2.0 || players == 4.0) && room["romBytes"] == 67_108_864.0 &&
                room["romSha256"] == "a9c9bf89e6d99548b7c87e822b217c3fb74ef25186535b06193a6fb73d0d6d27"
            "auto" -> players == 2.0 && room["romBytes"] == CONTRA_ROM_BYTES.toDouble() &&
                room["romSha256"] == CONTRA_ROM
            else -> false
        }
    }

    internal fun sdkBlocks(game: String?, boot: String?, romSha256: String?, players: Int, rowJournal: Boolean): Boolean =
        !rowJournal && game == "experimental" && boot == "cartridge" &&
            (romSha256 == SLAM_ROM || (romSha256 == NSMB_ROM && players == 2))

    internal fun cartridgeSharingLead(room: Map<String, Any?>, players: Int, rowJournal: Boolean): Int {
        if (rowJournal || room["players"] != players.toDouble() || room["game"] != "experimental" ||
            room["guestBoot"] != "cartridge") return 0
        val adapter = room["sdkAdapter"]
        val bytes = room["romBytes"]
        if (adapter == "auto" && bytes == 67_108_864.0 && room["romSha256"] == JUS_ROM && players in 2..4) return 26
        if (players != 2) return 0
        return when {
            adapter == "mph-dev" && bytes == 67_108_864.0 &&
                room["romSha256"] == "faac3ac98be17375b90916a3c12b5a9b8c220165fbb485cf179033f90839f97e" -> 12
            adapter == "auto" && bytes == 16_777_216.0 && room["romSha256"] == TETRIS_ROM -> 22
            adapter == "auto" && bytes == 67_108_864.0 &&
                room["romSha256"] == "7e92d86c8d9b7eaa1cf23bbcc11d52f1307fb9cea9f014b48cfe0fc9abb26f9c" -> 22
            else -> 0
        }
    }

    internal fun parseSlamRowJournalLead(value: Any?, allowed: Boolean): Int {
        require(allowed)
        return RoomInvitation.number(value, 2, 64).toInt()
    }

    private val adapters=listOf("auto","sdk300-dev","sm64-dev","sdk400-dev","sdk320-dev","sdk402-dev","jus-rf","mph-dev")
    fun adapterId(value:String):Int=adapters.indexOf(value).also {require(it>=0)}
    fun nativeMp(value:String)=value in setOf("sm64-dev","sdk320-dev","sdk400-dev","sdk402-dev")
    internal enum class ControlTransport(val maximumBody: Int) {
        ORDINARY(1024), COORDINATED_RF(2048), NATIVE_MP(32768), DQ9_TWO(32768), ROF_TWO(32768)
    }

    private fun controlTransport(adapter: String): ControlTransport = when {
        nativeMp(adapter) -> ControlTransport.NATIVE_MP
        adapter == "jus-rf" -> ControlTransport.COORDINATED_RF
        else -> ControlTransport.ORDINARY
    }

    fun maxControl(value:String)=controlTransport(value).maximumBody

    /** Uses the verified inner invitation. An absent legacy adapter means auto. */
    internal fun controlTransport(room: Map<String, Any?>): ControlTransport =
        controlTransport(room, rofSourceLifecycleEnabled)

    internal fun controlTransport(room: Map<String, Any?>, rofEnabled: Boolean): ControlTransport {
        if (rofEnabled && room["game"] == "experimental" && room["guestBoot"] == "cartridge" &&
            room["sdkAdapter"] == "sdk320-dev" && room["romSha256"] == ROF_ROM &&
            room["romBytes"] == ROF_ROM_BYTES.toDouble() && room["players"] == 2.0 &&
            (room["seat"] == 1.0 || room["seat"] == 2.0)) return ControlTransport.ROF_TWO
        if ((room["sdkAdapter"] == "auto" || !room.containsKey("sdkAdapter")) &&
            room["game"] == "experimental" && room["guestBoot"] == "cartridge" &&
            room["romSha256"] == DQ9_ROM && room["romBytes"] == DQ9_ROM_BYTES.toDouble() &&
            room["players"] == 2.0 && (room["seat"] == 1.0 || room["seat"] == 2.0)) {
            return ControlTransport.DQ9_TWO
        }
        return controlTransport(room["sdkAdapter"] as? String ?: "auto")
    }

    internal fun dq9LifecycleOwnerScope(players:Int, seat:Int, romSha:String, romBytes:Long):Boolean =
        players == 2 && seat in 1..2 && romSha == DQ9_ROM && romBytes == DQ9_ROM_BYTES

    internal fun guestDq9SourceLifecycle(prepare:Map<String,Any?>, room:Map<String,Any?>):Boolean {
        if (!prepare.containsKey(DQ9_SOURCE_LIFECYCLE_PROTOCOL)) return false
        require(prepare[DQ9_SOURCE_LIFECYCLE_PROTOCOL] == 1.0 && prepare["startBarrier"] == 1.0 &&
            room["seat"] == 2.0 && controlTransport(room) == ControlTransport.DQ9_TWO &&
            !prepare.containsKey("authorityCheckpoints") && !prepare.containsKey(ROW_JOURNAL_LEAD)) {
            "guest-dq9-lifecycle-scope"
        }
        return true
    }

    internal fun hostDq9SourceLifecycle(enabled:Boolean, rooms:List<Map<String,Any?>>):Boolean {
        if (!enabled) return false
        require(rooms.size == 2 && rooms[0]["seat"] == 1.0 && rooms[1]["seat"] == 2.0 &&
            rooms.all { controlTransport(it) == ControlTransport.DQ9_TWO }) { "host-dq9-lifecycle-scope" }
        return true
    }

    internal fun offersRofSourceLifecycle(settings: RoomDirectory.Settings, enabled: Boolean = rofSourceLifecycleEnabled): Boolean =
        enabled && settings.game == RoomDirectory.Game.EXPERIMENTAL && settings.guestBoot == RoomDirectory.GuestBoot.CARTRIDGE &&
            settings.sdkAdapter == "sdk320-dev" && settings.players == 2 &&
            settings.romSha256 == ROF_ROM && settings.romBytes == ROF_ROM_BYTES

    internal fun rofLifecycleOwnerScope(players: Int, seat: Int, romSha: String, romBytes: Long): Boolean =
        players == 2 && seat in 1..2 && romSha == ROF_ROM && romBytes == ROF_ROM_BYTES

    internal fun guestRofSourceLifecycle(prepare: Map<String, Any?>, room: Map<String, Any?>,
        enabled: Boolean = rofSourceLifecycleEnabled): Boolean {
        val expected = controlTransport(room, enabled) == ControlTransport.ROF_TWO
        if (!expected && !prepare.containsKey(ROF_SOURCE_LIFECYCLE_PROTOCOL)) return false
        require(expected && room["seat"] == 2.0 && prepare[ROF_SOURCE_LIFECYCLE_PROTOCOL] == 1.0 &&
            prepare["startBarrier"] == 1.0 && !prepare.containsKey("authorityCheckpoints") &&
            !prepare.containsKey(ROW_JOURNAL_LEAD) && !prepare.containsKey(DQ9_SOURCE_LIFECYCLE_PROTOCOL)) {
            "guest-rof-lifecycle-scope"
        }
        return true
    }

    internal fun hostRofSourceLifecycle(rooms: List<Map<String, Any?>>,
        enabled: Boolean = rofSourceLifecycleEnabled): Boolean {
        if (rooms.none { controlTransport(it, enabled) == ControlTransport.ROF_TWO }) return false
        require(rooms.size == 2 && rooms[0]["seat"] == 1.0 && rooms[1]["seat"] == 2.0 &&
            rooms.all { controlTransport(it, enabled) == ControlTransport.ROF_TWO }) { "host-rof-lifecycle-scope" }
        return true
    }

    fun valid(adapter:String,boot:String,players:Int):Boolean {
        if(adapter !in adapters||boot !in setOf("cartridge","download-play")||players !in 2..8)return false
        return when(adapter) {
            "sdk400-dev","sdk402-dev" -> players==2 && (adapter=="sdk402-dev"||boot=="cartridge")
            "sdk320-dev" -> players in 2..4 && boot=="cartridge"
            "mph-dev","jus-rf" -> players in 2..4 && boot=="cartridge"
            "sm64-dev" -> players in 2..4 && boot=="download-play"
            else -> true
        }
    }
}
