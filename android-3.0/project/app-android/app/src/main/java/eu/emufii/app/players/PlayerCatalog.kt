package eu.emufii.app.players

import eu.emufii.app.library.Console

/**
 * The emulators Emufii opens a game alone in, first to last in the order it prefers them when the player has chosen
 * none; a console Emufii plays itself keeps its own emulator ahead of them. Each launch contract is the emulator's own: read from its manifest.
 */
object PlayerCatalog {
    const val PEANUTS = "dev.nxnative.android.peanuts"

    fun playersFor(console: Console): List<ExternalPlayer> = table[console].orEmpty()

    fun player(console: Console, id: String?): ExternalPlayer? = playersFor(console).firstOrNull { it.id == id }

    private const val IMAGINE = "com.imagine.BaseActivity"
    private const val ZIP = "application/zip"

    /** RetroArch's three builds, 64 bits first: the cores a console lists exist for it on a current device. */
    private val RETROARCH = listOf(
        "com.retroarch.aarch64" to "RetroArch 64",
        "com.retroarch" to "RetroArch",
        "com.retroarch.ra32" to "RetroArch 32",
    )

    private fun retroarch(vararg cores: Pair<String, String>): List<ExternalPlayer> = RETROARCH.flatMap { (pkg, build) ->
        cores.map { (core, name) ->
            ExternalPlayer(
                name = "$build · $name", pkg = pkg, activity = "com.retroarch.browser.retroactivity.RetroActivityFuture",
                pass = GamePass.RetroArch, core = core,
            )
        }
    }

    private fun pizzaBoy(name: String, pkg: String) =
        ExternalPlayer(name, pkg, ".MainActivity", GamePass.ExtraUri, extra = "rom_uri")

    private val pizzaBoyGb = listOf(pizzaBoy("Pizza Boy C Pro", "it.dbtecno.pizzaboypro"), pizzaBoy("Pizza Boy C", "it.dbtecno.pizzaboy"))
    private val skyEmu = ExternalPlayer("SkyEmu", "com.sky.SkyEmu", ".EnhancedNativeActivity", GamePass.ViewUri)
    private val gbcEmu = ExternalPlayer("GBC.emu", "com.explusalpha.GbcEmu", IMAGINE, GamePass.ViewUri, mime = ZIP)
    private val mdEmu = ExternalPlayer("MD.emu", "com.explusalpha.MdEmu", IMAGINE, GamePass.ViewUri, mime = ZIP)
    private val pizzaBoySega = pizzaBoy("Pizza Boy SC Pro", "it.dbtecno.pizzaboyscpro")
    private val gameBoyCores = retroarch("gambatte" to "Gambatte", "mgba" to "mGBA", "sameboy" to "SameBoy")
    private val segaCores = retroarch("genesis_plus_gx" to "Genesis Plus GX", "picodrive" to "PicoDrive")

    private val pocketCores = retroarch("mednafen_ngp" to "Beetle NeoPop", "race" to "RACE")
    private val flycast = listOf(ExternalPlayer("Flycast", "com.flycast.emulator", ".MainActivity", GamePass.ViewUri)) + retroarch("flycast" to "Flycast")

    private const val NFC = "android.nfc.action.TECH_DISCOVERED"
    private const val YUZU = "org.yuzu.yuzu_emu.activities.EmulationActivity"
    private const val CITRA = "org.citra.citra_emu.activities.EmulationActivity"
    private const val MELON = "me.magnum.melonds.ui.emulator.EmulatorActivity"
    private const val AETHER = "xyz.aethersx2.android.EmulationActivity"
    private const val PPSSPP = "org.ppsspp.ppsspp.PpssppActivity"
    private const val OCTET = "application/octet-stream"

    private fun vita(name: String, pkg: String, activity: String) =
        ExternalPlayer(name, pkg, activity, GamePass.IdArgs, extra = "AppStartParameters", action = ExternalPlayer.ACTION_MAIN)

    private fun melon(name: String, pkg: String) = ExternalPlayer(name, pkg, MELON, GamePass.ExtraUri, extra = "uri", action = "$pkg.LAUNCH_ROM")

    private fun aether(name: String, pkg: String) =
        ExternalPlayer(name, pkg, AETHER, GamePass.ExtraUri, extra = "bootPath", action = ExternalPlayer.ACTION_MAIN)

    private const val MUPEN = "paulscode.android.mupen64plusae.SplashActivity"
    private const val DOLPHIN = "org.dolphinemu.dolphinemu.ui.main.MainActivity"

    private fun dolphin(name: String, pkg: String) = ExternalPlayer(name, pkg, DOLPHIN, GamePass.ExtraUri, extra = "AutoStartFile")

    private val dolphins = listOf(
        dolphin("Dolphin", "org.dolphinemu.dolphinemu"),
        dolphin("Dolphin MMJR", "org.dolphinemu.mmjr"),
        dolphin("Dolphin MMJR3", "org.dolphinemu.mmjr3"),
        dolphin("Dolphin Handheld", "org.dolphinemu.handheld"),
        dolphin("PrimeHack", "org.shiiion.primehack"),
    ) + retroarch("dolphin" to "Dolphin")

    private val table: Map<Console, List<ExternalPlayer>> = mapOf(
        Console.NES to listOf(
            ExternalPlayer("NES.emu", "com.explusalpha.NesEmu", IMAGINE, GamePass.ViewUri, mime = ZIP),
        ) + retroarch("nestopia" to "Nestopia", "fceumm" to "FCEUmm", "mesen" to "Mesen"),
        Console.SNES to listOf(
            ExternalPlayer("Snes9x EX+", "com.explusalpha.Snes9xPlus", IMAGINE, GamePass.ViewUri, mime = ZIP),
        ) + retroarch("snes9x" to "Snes9x", "bsnes" to "bsnes"),
        Console.N64 to listOf(
            ExternalPlayer("Mupen64Plus FZ", "org.mupen64plusae.v3.fzurita", MUPEN, GamePass.ViewUri),
            ExternalPlayer("Mupen64Plus FZ Pro", "org.mupen64plusae.v3.fzurita.pro", MUPEN, GamePass.ViewUri),
            ExternalPlayer("Mupen64Plus Alpha", "org.mupen64plusae.v3.alpha", MUPEN, GamePass.ViewUri),
            ExternalPlayer("Gopher64", "io.github.gopher64.gopher64", ".SlintActivity", GamePass.ViewUri),
        ) + retroarch("mupen64plus_next_gles3" to "Mupen64Plus-Next", "parallel_n64" to "ParaLLEl N64"),
        Console.GAMECUBE to dolphins,
        Console.WII to dolphins,
        // The consoles Emufii drives: these forks open a game alone, none of them is driven for a session.
        Console.SWITCH to listOf(
            ExternalPlayer("Peanuts Native", PEANUTS, ".Launch", GamePass.ViewUri),
            ExternalPlayer("Citron", "org.citron.citron_emu", ".activities.EmulationActivity", GamePass.ViewUri, action = NFC),
            ExternalPlayer("Eden Duo", "dev.igawa6.edenduo", YUZU, GamePass.ViewUri, action = NFC),
            ExternalPlayer("Eden Nightly (Legacy)", "dev.legacy.eden_emulator.nightly", YUZU, GamePass.ViewUri, action = NFC),
            ExternalPlayer("Kenji-NX", "org.kenjinx.android", ".MainActivity", GamePass.ExtraUri, extra = "bootPath", action = "org.kenjinx.android.LAUNCH_GAME"),
            ExternalPlayer("Sudachi", "org.sudachi.sudachi_emu", ".activities.EmulationActivity", GamePass.ViewUri, action = NFC),
            ExternalPlayer("Yuzu", "org.yuzu.yuzu_emu", ".activities.EmulationActivity", GamePass.ViewUri, action = NFC),
            ExternalPlayer("Skyline", "skyline.emu", "emu.skyline.EmulationActivity", GamePass.ViewUri),
            ExternalPlayer("Strato", "org.stratoemu.strato", ".EmulationActivity", GamePass.ViewUri),
        ),
        Console.THREE_DS to listOf(
            ExternalPlayer("Borked 3DS", "io.github.borked3ds.android", ".activities.EmulationActivity", GamePass.ViewUri),
            ExternalPlayer("Mandarine", "io.github.mandarine3ds.mandarine", ".activities.EmulationActivity", GamePass.ViewUri),
            ExternalPlayer("Citra", "org.citra.citra_emu", CITRA, GamePass.ViewUri),
            ExternalPlayer("Thread3D", "org.thread3d.app", ".LaunchActivity", GamePass.ViewUri),
        ),
        Console.DS to listOf(
            melon("melonDS Nightly", "me.magnum.melonds.nightly"),
            melon("WideMelon", "io.github.pruefsumme.widemelon"),
            melon("KH Melon Mix", "com.nireves333.melonmix"),
            ExternalPlayer("DraStic", "com.dsemu.drastic", ".DraSticActivity", GamePass.ViewUri, action = null),
            pizzaBoy("Pizza Boy Double Slice", "com.pizzaemulators.pbds"),
        ) + retroarch("melondsds" to "melonDS DS", "desmume" to "DeSmuME"),
        Console.PS2 to listOf(
            ExternalPlayer("ARMSX2 Nightly", "com.armsx2.nightly", "com.armsx2.MainActivity", GamePass.ViewUri),
            ExternalPlayer("AetherSX2", "xyz.aethersx2.android", ".EmulationActivity", GamePass.ExtraUri, extra = "bootPath", action = ExternalPlayer.ACTION_MAIN),
            aether("NetherSX2", "xyz.aethersx2.tturnip"),
        ),
        Console.PSP to listOf(
            ExternalPlayer("PPSSPP Legacy", "org.ppsspp.ppsspplegacy", PPSSPP, GamePass.ViewUri, mime = OCTET),
            ExternalPlayer("PPSSPP Duo", "org.ppsspp.ppssppduo", PPSSPP, GamePass.ViewUri, mime = OCTET),
        ) + retroarch("ppsspp" to "PPSSPP"),
        Console.GB to pizzaBoyGb + skyEmu + gbcEmu + gameBoyCores,
        Console.GBC to pizzaBoyGb + skyEmu + gbcEmu + gameBoyCores,
        Console.GBA to listOf(
            pizzaBoy("Pizza Boy A Pro", "it.dbtecno.pizzaboygbapro"),
            pizzaBoy("Pizza Boy GBA", "it.dbtecno.pizzaboygba"),
            skyEmu,
            ExternalPlayer("GBA.emu", "com.explusalpha.GbaEmu", IMAGINE, GamePass.ViewUri, mime = ZIP),
        ) + retroarch("mgba" to "mGBA", "vba_next" to "VBA Next", "gpsp" to "gpSP"),
        Console.PS1 to listOf(
            ExternalPlayer(
                "DuckStation", "com.github.stenzek.duckstation", ".EmulationActivity", GamePass.ExtraUri, extra = "bootPath",
                flags = mapOf("resumeState" to false),
            ),
            ExternalPlayer("ePSXe", "com.epsxe.ePSXe", ".ePSXe", GamePass.ExtraPath, extra = "com.epsxe.ePSXe.isoName", action = ExternalPlayer.ACTION_MAIN),
        ) + retroarch("swanstation" to "SwanStation", "pcsx_rearmed" to "PCSX ReARMed", "mednafen_psx_hw" to "Beetle PSX HW"),
        Console.MASTER_SYSTEM to listOf(mdEmu, pizzaBoySega) + segaCores,
        Console.MEGA_DRIVE to listOf(mdEmu, pizzaBoySega) + segaCores,
        Console.GAME_GEAR to listOf(pizzaBoySega) + segaCores,
        Console.SATURN to listOf(
            ExternalPlayer(
                "YabaSanshiro 2 Pro", "org.devmiyax.yabasanshioro2.pro", "org.uoyabause.android.Yabause", GamePass.ExtraUri,
                extra = "org.uoyabause.android.FileNameUri", action = ExternalPlayer.ACTION_MAIN,
            ),
            ExternalPlayer(
                "YabaSanshiro 2", "org.devmiyax.yabasanshioro2", "org.uoyabause.android.Yabause", GamePass.ExtraUri,
                extra = "org.uoyabause.android.FileNameUri",
            ),
        ) + retroarch("yabasanshiro" to "YabaSanshiro", "mednafen_saturn" to "Beetle Saturn"),
        Console.DREAMCAST to listOf(
            ExternalPlayer("Flycast", "com.flycast.emulator", ".MainActivity", GamePass.ViewUri),
            ExternalPlayer("Redream", "io.recompiled.redream", ".MainActivity", GamePass.ViewUri),
        ) + retroarch("flycast" to "Flycast"),
        Console.NEO_GEO to retroarch("fbneo" to "FinalBurn Neo", "geolith" to "Geolith"),
        Console.FDS to listOf(
            ExternalPlayer("NES.emu", "com.explusalpha.NesEmu", IMAGINE, GamePass.ViewUri),
        ) + retroarch("nestopia" to "Nestopia", "fceumm" to "FCEUmm", "mesen" to "Mesen"),
        Console.WII_U to listOf(
            ExternalPlayer("Cemu", "info.cemu.cemu", ".emulation.EmulationActivity", GamePass.ViewUri, action = null),
        ),
        Console.PS3 to listOf(
            ExternalPlayer("aPS3e", "aenu.aps3e", ".EmulatorActivity", GamePass.ExtraUri, extra = "iso_uri", action = "aenu.intent.action.APS3E"),
        ),
        Console.SEGA_CD to listOf(mdEmu) + segaCores,
        Console.SEGA_32X to listOf(mdEmu) + retroarch("picodrive" to "PicoDrive"),
        Console.NGP to pocketCores,
        Console.NGPC to pocketCores,
        Console.NEO_GEO_CD to retroarch("neocd" to "NeoCD", "fbneo" to "FinalBurn Neo"),
        Console.ARCADE to listOf(
            ExternalPlayer("MAME4droid 2024", "com.seleuco.mame4d2024", "com.seleuco.mame4droid.MAME4droid", GamePass.ViewUri),
            ExternalPlayer("MAME4droid", "com.seleuco.mame4droid", ".MAME4droid", GamePass.ViewUri),
        ) + retroarch("fbneo" to "FinalBurn Neo", "mame2003_plus" to "MAME 2003-Plus", "mame2010" to "MAME 2010"),
        Console.NAOMI to flycast,
        Console.ATOMISWAVE to flycast,
        Console.XBOX to listOf(
            ExternalPlayer("X1 BOX", "com.izzy2lost.x1box", ".LauncherActivity", GamePass.ExtraUri, extra = "AutoStartFile"),
        ),
        Console.PS_VITA to listOf(
            vita("Vita3K", "org.vita3k.emulator", ".Emulator"),
            vita("Vita3K Plus", "org.vita3kplus.emulator", "org.vita3k.emulator.Emulator"),
        ),
        Console.DOS to retroarch("dosbox_pure" to "DOSBox Pure", "dosbox_core" to "DOSBox Core", "dosbox_svn" to "DOSBox SVN"),
        Console.SCUMMVM to listOf(
            // ScummVMActivity hands the data's scheme-specific part to the engine as its one argument.
            ExternalPlayer("ScummVM", "org.scummvm.scummvm", ".SplashActivity", GamePass.IdData, extra = "scummvm", action = ExternalPlayer.ACTION_MAIN),
        ) + retroarch("scummvm" to "ScummVM"),
        Console.WINDOWS to listOf(
            // app/gamenative/utils/IntentLaunchManager.kt: `app_id` an int, `game_source` the store's name.
            ExternalPlayer("GameNative", "app.gamenative", ".MainActivity", GamePass.StoreId, extra = "app_id", action = "app.gamenative.LAUNCH_GAME"),
            ExternalPlayer(
                "GameHub Lite", "gamehub.lite", "com.xj.landscape.launcher.ui.gamedetail.GameDetailActivity", GamePass.SteamId,
                extra = "steamAppId", action = "gamehub.lite.LAUNCH_GAME", flags = mapOf("autoStartGame" to true),
            ),
        ),
        Console.XBOX_360 to listOf(
            ExternalPlayer("Xendroid", "xendroid.compose", ".EmulatorHostActivity", GamePass.ExtraUri, extra = "game_uri"),
            ExternalPlayer("ax360e", "aenu.ax360e", ".EmulatorActivity", GamePass.ExtraUri, extra = "game_uri", action = "aenu.intent.action.AX360E"),
            ExternalPlayer("X360 Mobile", "emu.x360mobile.com", ".MainActivity", GamePass.ViewUri),
        ),
    )
}
