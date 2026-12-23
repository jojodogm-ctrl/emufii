package eu.emufii.app.library

enum class Console(
    val label: String,
    val extensions: Set<String>,
    val backend: Backend,
    /** Extensions several consoles write (`zip`, `cue`, `chd`): the console's only inside a folder named for it. */
    val folderExtensions: Set<String> = emptySet(),
) {
    THREE_DS(
        label = "3DS",
        extensions = setOf("3ds", "cci", "cxi", "cia", "3dsx", "app"),
        backend = Backend.AZAHAR
    ),

    PSP(
        label = "PSP",
        extensions = setOf("iso", "cso", "pbp", "chd"),
        backend = Backend.PPSSPP
    ),

    DS(
        label = "DS",
        extensions = setOf("nds", "dsi", "ids", "srl"),
        backend = Backend.MELONDS
    ),

    SWITCH(
        label = "Switch",
        extensions = setOf("nsp", "xci"),
        backend = Backend.EDEN
    ),

    /** No `.iso`: one owner per extension, and it belongs to the PSP. */
    GAMECUBE(
        label = "GameCube",
        extensions = setOf("gcm"),
        backend = Backend.DOLPHIN
    ),

    WII(
        label = "Wii",
        extensions = setOf("rvz", "wia", "wbfs"),
        backend = Backend.DOLPHIN
    ),

    PS2(
        label = "PS2",
        extensions = emptySet(),
        backend = Backend.ARMSX2
    ),

    NES(
        label = "NES",
        extensions = setOf("nes"),
        backend = Backend.EMUFII
    ),

    SNES(
        label = "Super Nintendo",
        extensions = setOf("sfc", "smc"),
        backend = Backend.EMUFII
    ),

    N64(
        label = "Nintendo 64",
        extensions = setOf("z64", "n64", "v64"),
        backend = Backend.EMUFII
    ),

    MASTER_SYSTEM(
        label = "Master System",
        extensions = setOf("sms"),
        backend = Backend.EMUFII,
        folderExtensions = setOf("zip", "7z")
    ),

    MEGA_DRIVE(
        label = "Mega Drive",
        extensions = setOf("md", "gen", "smd"),
        backend = Backend.EMUFII,
        folderExtensions = setOf("zip", "7z", "bin")
    ),

    GB(
        label = "Game Boy",
        extensions = setOf("gb"),
        backend = Backend.EMUFII,
        folderExtensions = setOf("zip", "7z")
    ),

    GBC(
        label = "Game Boy Color",
        extensions = setOf("gbc"),
        backend = Backend.EMUFII,
        folderExtensions = setOf("zip", "7z")
    ),

    GBA(
        label = "Game Boy Advance",
        extensions = setOf("gba"),
        backend = Backend.EMUFII,
        folderExtensions = setOf("zip", "7z")
    ),

    // From here on, only solo play through an installed emulator.
    /** Every PlayStation format is another console's too: a disc is this one's by its folder alone. */
    PS1(
        label = "PlayStation",
        extensions = emptySet(),
        backend = Backend.NONE,
        folderExtensions = setOf("cue", "chd", "pbp", "m3u", "iso", "img", "ccd", "ecm")
    ),

    GAME_GEAR(
        label = "Game Gear",
        extensions = setOf("gg"),
        backend = Backend.NONE,
        folderExtensions = setOf("zip", "7z")
    ),

    SATURN(
        label = "Saturn",
        extensions = emptySet(),
        backend = Backend.NONE,
        folderExtensions = setOf("cue", "chd", "iso", "ccd", "mds", "m3u")
    ),

    DREAMCAST(
        label = "Dreamcast",
        extensions = setOf("gdi", "cdi"),
        backend = Backend.NONE,
        folderExtensions = setOf("chd", "cue", "m3u")
    ),

    NEO_GEO(
        label = "Neo Geo",
        extensions = setOf("neo"),
        backend = Backend.NONE,
        folderExtensions = setOf("zip", "7z")
    ),

    FDS(
        label = "Famicom Disk System",
        extensions = setOf("fds", "qd"),
        backend = Backend.NONE,
        folderExtensions = setOf("zip", "7z")
    ),

    WII_U(
        label = "Wii U",
        extensions = setOf("wua", "wux", "rpx"),
        backend = Backend.NONE
    ),

    PS3(
        label = "PlayStation 3",
        extensions = setOf("ps3folder"),
        backend = Backend.NONE,
        folderExtensions = setOf("iso")
    ),

    SEGA_CD(
        label = "Mega-CD",
        extensions = emptySet(),
        backend = Backend.NONE,
        folderExtensions = setOf("cue", "chd", "iso", "m3u")
    ),

    SEGA_32X(
        label = "32X",
        extensions = setOf("32x"),
        backend = Backend.NONE,
        folderExtensions = setOf("zip", "7z")
    ),

    NGP(
        label = "Neo Geo Pocket",
        extensions = setOf("ngp"),
        backend = Backend.NONE,
        folderExtensions = setOf("zip", "7z")
    ),

    NGPC(
        label = "Neo Geo Pocket Color",
        extensions = setOf("ngc"),
        backend = Backend.NONE,
        folderExtensions = setOf("zip", "7z")
    ),

    NEO_GEO_CD(
        label = "Neo Geo CD",
        extensions = emptySet(),
        backend = Backend.NONE,
        folderExtensions = setOf("cue", "chd", "iso")
    ),

    ARCADE(
        label = "Arcade",
        extensions = emptySet(),
        backend = Backend.NONE,
        folderExtensions = setOf("zip", "7z", "chd")
    ),

    NAOMI(
        label = "Naomi",
        extensions = emptySet(),
        backend = Backend.NONE,
        folderExtensions = setOf("zip", "7z", "chd", "lst", "dat")
    ),

    ATOMISWAVE(
        label = "Atomiswave",
        extensions = emptySet(),
        backend = Backend.NONE,
        folderExtensions = setOf("zip", "7z", "chd", "lst", "dat")
    ),

    XBOX(
        label = "Xbox",
        extensions = setOf("xiso"),
        backend = Backend.NONE,
        folderExtensions = setOf("iso")
    ),

    XBOX_360(
        label = "Xbox 360",
        extensions = setOf("zar", "xex"),
        backend = Backend.NONE,
        folderExtensions = setOf("iso")
    ),

    PS_VITA(
        label = "PS Vita",
        extensions = setOf("psvita"),
        backend = Backend.NONE,
        folderExtensions = setOf("dpt")
    ),

    DOS(
        label = "DOS",
        extensions = setOf("dosz"),
        backend = Backend.NONE,
        folderExtensions = setOf("zip", "exe", "bat", "com", "conf", "m3u")
    ),

    SCUMMVM(
        label = "ScummVM",
        extensions = setOf("scummvm"),
        backend = Backend.NONE,
        folderExtensions = setOf("dpt")
    ),

    WINDOWS(
        label = "Windows",
        extensions = setOf("steam", "steamappid", "epic", "gog", "amazon", "pcgame", "localappid", "localgameid"),
        backend = Backend.NONE,
        folderExtensions = setOf("desktop", "lnk")
    );

    val usesBlastEm: Boolean get() = this == MASTER_SYSTEM || this == MEGA_DRIVE
    val usesGameLink: Boolean get() = this == GB || this == GBC || this == GBA
    val twoPlayerRoom: Boolean get() = usesBlastEm || usesGameLink

    /** The console's first year on sale, in Japan where it came first: a game on it cannot be older. */
    val since: Int
        get() = when (this) {
            THREE_DS -> 2011
            PSP -> 2004
            DS -> 2004
            SWITCH -> 2017
            GAMECUBE -> 2001
            WII -> 2006
            PS2 -> 2000
            NES -> 1983
            SNES -> 1990
            N64 -> 1996
            GB -> 1989
            GBC -> 1998
            GBA -> 2001
            PS1 -> 1994
            MASTER_SYSTEM -> 1985
            MEGA_DRIVE -> 1988
            GAME_GEAR -> 1990
            SATURN -> 1994
            DREAMCAST -> 1998
            NEO_GEO -> 1990
            FDS -> 1986
            WII_U -> 2012
            PS3 -> 2006
            SEGA_CD -> 1991
            SEGA_32X -> 1994
            NGP -> 1998
            NGPC -> 1999
            NEO_GEO_CD -> 1994
            ARCADE -> 1978
            NAOMI -> 1998
            ATOMISWAVE -> 2003
            XBOX -> 2001
            XBOX_360 -> 2005
            PS_VITA -> 2011
            DOS -> 1981
            SCUMMVM -> 1987
            WINDOWS -> 1985
        }

    /** Sent to the coordinator, decides on a VPS room: never derive from [label]. */
    val wireName: String
        get() = when (this) {
            THREE_DS -> "3ds"
            PSP -> "psp"
            DS -> "ds"
            SWITCH -> "switch"
            GAMECUBE -> "gamecube"
            WII -> "wii"
            PS2 -> "ps2"
            NES -> "nes"
            SNES -> "snes"
            N64 -> "n64"
            GB -> "gb"
            GBC -> "gbc"
            GBA -> "gba"
            PS1 -> "psx"
            MASTER_SYSTEM -> "mastersystem"
            MEGA_DRIVE -> "megadrive"
            GAME_GEAR -> "gamegear"
            SATURN -> "saturn"
            DREAMCAST -> "dreamcast"
            NEO_GEO -> "neogeo"
            FDS -> "fds"
            WII_U -> "wiiu"
            PS3 -> "ps3"
            SEGA_CD -> "segacd"
            SEGA_32X -> "sega32x"
            NGP -> "ngp"
            NGPC -> "ngpc"
            NEO_GEO_CD -> "neogeocd"
            ARCADE -> "arcade"
            NAOMI -> "naomi"
            ATOMISWAVE -> "atomiswave"
            XBOX -> "xbox"
            XBOX_360 -> "xbox360"
            PS_VITA -> "psvita"
            DOS -> "dos"
            SCUMMVM -> "scummvm"
            WINDOWS -> "windows"
        }

    val shortLabel: String
        get() = when (this) {
            THREE_DS -> "3DS"
            PSP -> "PSP"
            DS -> "DS"
            SWITCH -> "Switch"
            GAMECUBE -> "GC"
            WII -> "Wii"
            PS2 -> "PS2"
            NES -> "NES"
            SNES -> "SNES"
            N64 -> "N64"
            GB -> "GB"
            GBC -> "GBC"
            GBA -> "GBA"
            PS1 -> "PS1"
            MASTER_SYSTEM -> "SMS"
            MEGA_DRIVE -> "MD"
            GAME_GEAR -> "GG"
            SATURN -> "Saturn"
            DREAMCAST -> "DC"
            NEO_GEO -> "Neo Geo"
            FDS -> "FDS"
            WII_U -> "Wii U"
            PS3 -> "PS3"
            SEGA_CD -> "Mega-CD"
            SEGA_32X -> "32X"
            NGP -> "NGP"
            NGPC -> "NGPC"
            NEO_GEO_CD -> "Neo Geo CD"
            ARCADE -> "Arcade"
            NAOMI -> "Naomi"
            ATOMISWAVE -> "Atomiswave"
            XBOX -> "Xbox"
            XBOX_360 -> "360"
            PS_VITA -> "Vita"
            DOS -> "DOS"
            SCUMMVM -> "ScummVM"
            WINDOWS -> "PC"
        }

    companion object {
        private val byExtension: Map<String, Console> =
            entries.flatMap { c -> c.extensions.map { it to c } }.toMap()

        fun forExtension(ext: String): Console? = byExtension[ext.lowercase()]

        private val byFolder: Map<String, Console> = mapOf(
            "ps2" to PS2,
            "playstation2" to PS2,
            "sonyps2" to PS2,
            "sonyplaystation2" to PS2,
            "psp" to PSP,
            "playstationportable" to PSP,
            "pspminis" to PSP,
            "nds" to DS,
            "ds" to DS,
            "nintendods" to DS,
            "dsi" to DS,
            "ndsi" to DS,
            "dsiware" to DS,
            "nintendodsi" to DS,
            "3ds" to THREE_DS,
            "n3ds" to THREE_DS,
            "nintendo3ds" to THREE_DS,
            "switch" to SWITCH,
            "nintendoswitch" to SWITCH,
            "wii" to WII,
            "nintendowii" to WII,
            "wiiware" to WII,
            "gc" to GAMECUBE,
            "ngc" to GAMECUBE,
            "gamecube" to GAMECUBE,
            "nintendogamecube" to GAMECUBE,
            "nes" to NES,
            "famicom" to NES,
            "nintendoentertainmentsystem" to NES,
            "snes" to SNES,
            "sfc" to SNES,
            "superfamicom" to SNES,
            "supernintendo" to SNES,
            "n64" to N64,
            "nintendo64" to N64,
            "gb" to GB,
            "gameboy" to GB,
            "nintendogameboy" to GB,
            "gbc" to GBC,
            "gameboycolor" to GBC,
            "nintendogameboycolor" to GBC,
            "gba" to GBA,
            "gameboyadvance" to GBA,
            "nintendogameboyadvance" to GBA,
            "psx" to PS1,
            "ps1" to PS1,
            "ps" to PS1,
            "playstation" to PS1,
            "playstation1" to PS1,
            "sonyplaystation" to PS1,
            "sms" to MASTER_SYSTEM,
            "mastersystem" to MASTER_SYSTEM,
            "segamastersystem" to MASTER_SYSTEM,
            "md" to MEGA_DRIVE,
            "megadrive" to MEGA_DRIVE,
            "genesis" to MEGA_DRIVE,
            "segagenesis" to MEGA_DRIVE,
            "segamegadrive" to MEGA_DRIVE,
            "gg" to GAME_GEAR,
            "gamegear" to GAME_GEAR,
            "segagamegear" to GAME_GEAR,
            "saturn" to SATURN,
            "segasaturn" to SATURN,
            "dc" to DREAMCAST,
            "dreamcast" to DREAMCAST,
            "segadreamcast" to DREAMCAST,
            "neogeo" to NEO_GEO,
            "snkneogeo" to NEO_GEO,
            "fds" to FDS,
            "famicomdisksystem" to FDS,
            "nintendofamicomdisksystem" to FDS,
            "wiiu" to WII_U,
            "nintendowiiu" to WII_U,
            "ps3" to PS3,
            "playstation3" to PS3,
            "sonyplaystation3" to PS3,
            "segacd" to SEGA_CD,
            "megacd" to SEGA_CD,
            "segamegacd" to SEGA_CD,
            "32x" to SEGA_32X,
            "sega32x" to SEGA_32X,
            "ngp" to NGP,
            "neogeopocket" to NGP,
            "snkneogeopocket" to NGP,
            "ngpc" to NGPC,
            "neogeopocketcolor" to NGPC,
            "snkneogeopocketcolor" to NGPC,
            "neogeocd" to NEO_GEO_CD,
            "snkneogeocd" to NEO_GEO_CD,
            "arcade" to ARCADE,
            "mame" to ARCADE,
            "fbneo" to ARCADE,
            "fba" to ARCADE,
            "cps1" to ARCADE,
            "cps2" to ARCADE,
            "cps3" to ARCADE,
            "naomi" to NAOMI,
            "seganaomi" to NAOMI,
            "atomiswave" to ATOMISWAVE,
            "sammyatomiswave" to ATOMISWAVE,
            "xbox" to XBOX,
            "microsoftxbox" to XBOX,
            "xbox360" to XBOX_360,
            "microsoftxbox360" to XBOX_360,
            "psvita" to PS_VITA,
            "vita" to PS_VITA,
            "playstationvita" to PS_VITA,
            "sonyplaystationvita" to PS_VITA,
            "dos" to DOS,
            "msdos" to DOS,
            "dosbox" to DOS,
            "scummvm" to SCUMMVM,
            "windows" to WINDOWS,
            "pc" to WINDOWS,
            "steam" to WINDOWS,
        )

        /** Extensions that name no console on their own: worth a look only inside a console's folder. */
        val folderExtensions: Set<String> = entries.flatMap { it.folderExtensions }.toSet()

        fun forFolder(name: String): Console? =
            byFolder[name.lowercase().filter { it.isLetterOrDigit() }]

        private val discs = setOf(PSP, PS2, GAMECUBE, WII)

        /** Only disc formats are shared between consoles: a `.sfc` in `n64/` is still a Super Nintendo game. */
        fun forFolder(name: String, extension: String): Console? {
            val folder = forFolder(name) ?: return null
            if (extension.lowercase() in folder.folderExtensions) return folder
            val byName = forExtension(extension) ?: return null
            return folder.takeIf { it == byName || (it in discs && byName in discs) }
        }
    }
}

enum class Backend {
    AZAHAR,

    EDEN,

    PPSSPP,

    MELONDS,

    /** ENet/UDP 2626, not 24872. */
    DOLPHIN,

    ARMSX2,

    /** Built into the app: libretro core and lockstep engine, no external emulator. */
    EMUFII,

    NONE;

    val hasNetplay: Boolean get() =
        this == AZAHAR || this == EDEN || this == DOLPHIN || this == ARMSX2

    val defaultNetplayPort: Int
        get() = when (this) {
            DOLPHIN -> eu.emufii.app.dolphin.DolphinTarget.DEFAULT_PORT
            // ARMSX2 does no port negotiation: both ends must use this port.
            ARMSX2 -> eu.emufii.app.ps2.Ps2Target.DEFAULT_PORT
            MELONDS -> eu.emufii.app.wfc.MelonDsPackage.NETPLAY_PORT
            EMUFII -> eu.emufii.app.retro.RetroSystem.LOCKSTEP_PORT
            else -> eu.emufii.app.netplay.NetplayUi.DEFAULT_PORT
        }

    val emulatorName: String get() = when (this) {
        AZAHAR -> "Azahar"
        EDEN -> "Eden"
        PPSSPP -> "PPSSPP"
        MELONDS -> "melonDS"
        DOLPHIN -> "Dolphin"
        ARMSX2 -> "ARMSX2"
        EMUFII -> "Emufii"
        NONE -> ""
    }
}
