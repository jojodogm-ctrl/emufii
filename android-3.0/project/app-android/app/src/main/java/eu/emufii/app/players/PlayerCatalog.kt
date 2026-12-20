package eu.emufii.app.players

import eu.emufii.app.library.Console

/**
 * The emulators Emufii opens a game alone in, first to last in the order it prefers them when the player has chosen
 * none; a console Emufii plays itself keeps its own emulator ahead of them. Each launch contract is the emulator's own: read from its manifest.
 */
object PlayerCatalog {

    fun playersFor(console: Console): List<ExternalPlayer> = table[console].orEmpty()

    fun player(console: Console, id: String?): ExternalPlayer? = playersFor(console).firstOrNull { it.id == id }

    private const val IMAGINE = "com.imagine.BaseActivity"
    private const val ZIP = "application/zip"

    /** RetroArch's three builds, 64 bits first: the cores a console lists exist for it on a current device. */
    private val RA64 = "com.retroarch.aarch64" to "RetroArch 64"
    private val RA32 = "com.retroarch.ra32" to "RetroArch 32"
    private val RETROARCH = listOf(RA64, "com.retroarch" to "RetroArch", RA32)

    private fun retroarch(vararg cores: Pair<String, String>, builds: List<Pair<String, String>> = RETROARCH) = builds.flatMap { (pkg, build) ->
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
    private val pokeDaisy = ExternalPlayer("PokeDaisy", "com.pokedaisy.app", ".LaunchActivity", GamePass.ViewUri)
    private val linkBoy = ExternalPlayer("Linkboy", "com.pixelrespawn.linkboy", ".EmulatorActivity", GamePass.ViewUri)
    private val gbaDuo = ExternalPlayer("GBADuo", "com.khumam.gbaduo", ".library.LaunchActivity", GamePass.ViewUri)
    private val nesoid = ExternalPlayer("Nesoid", "com.androidemu.nes", ".EmulatorActivity", GamePass.ViewPath)
    private val mesenCE = "mesen2" to "MesenCE"
    private val gameBoy = pizzaBoyGb + skyEmu + gbcEmu + retroarch(
        "gambatte" to "Gambatte", "mgba" to "mGBA", "sameboy" to "SameBoy",
        "gearboy" to "Gearboy", "DoubleCherryGB" to "DoubleCherryGB", "tgbdual" to "TGB Dual", "mesen-s" to "Mesen-S", mesenCE,
    ) + listOf(
        linkBoy, gbaDuo, pokeDaisy,
        ExternalPlayer("My OldBoy!", "com.fastemulator.gbc", ".EmulatorActivity", GamePass.ViewUri),
        ExternalPlayer("My OldBoy! Free", "com.fastemulator.gbcfree", ".EmulatorActivity", GamePass.ViewPath),
    )
    private val segaCores = retroarch(
        "genesis_plus_gx" to "Genesis Plus GX", "picodrive" to "PicoDrive", "genesis_plus_gx_wide" to "Genesis Plus GX Wide",
    )
    private val masterSystemCores = segaCores + retroarch("smsplus" to "SMS Plus", "gearsystem" to "Gearsystem", mesenCE)

    private val pocketCores = retroarch("mednafen_ngp" to "Beetle NeoPop", "race" to "RACE")
    private val flycast = ExternalPlayer("Flycast", "com.flycast.emulator", ".MainActivity", GamePass.ViewUri)
    private val flycastDev = flycast.copy(name = "Flycast Dev (path)", pass = GamePass.ViewPath, variant = "dev")
    private val flycastCore = retroarch("flycast" to "Flycast")
    private val reicast = ExternalPlayer("Reicast", "com.reicast.emulator", ".MainActivity", GamePass.ViewPath)
    private val redream = ExternalPlayer("Redream", "io.recompiled.redream", ".MainActivity", GamePass.ViewUri)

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

    private fun dolphin(name: String, pkg: String, pass: GamePass = GamePass.ExtraUri) =
        ExternalPlayer(name, pkg, DOLPHIN, pass, extra = "AutoStartFile")

    private val dolphins = listOf(
        dolphin("Dolphin MMJR", "org.dolphinemu.mmjr"),
        dolphin("Dolphin MMJR3", "org.dolphinemu.mmjr3"),
        dolphin("Dolphin Handheld", "org.dolphinemu.handheld"),
        dolphin("PrimeHack", "org.shiiion.primehack"),
    ) + retroarch("dolphin" to "Dolphin") + listOf(
        dolphin("Dolphin (org.mm.jr)", "org.mm.jr", GamePass.ExtraPath),
        dolphin("Dolphin (org.mm.j)", "org.mm.j", GamePass.ExtraPath),
        dolphin("Dolphin Ishiiruka", "org.dolphin.ishiirukadark", GamePass.ExtraPath),
        ExternalPlayer("DolphinCS", "com.joeyos.dolphinemu", DOLPHIN, GamePass.ViewUri),
    )

    private fun droidDeck(name: String, pkg: String) =
        ExternalPlayer(name, pkg, "com.droiddeck.launcher.FrontEndActivity", GamePass.ViewUri, extensions = setOf("steam"))

    private fun gameHub(name: String, pkg: String, rc: Boolean = false) = ExternalPlayer(
        name, pkg, "com.xj.landscape.launcher.ui.gamedetail.GameDetailActivity", GamePass.GameHubId,
        action = if (rc) "emuready.gamehub.lite.LAUNCH_GAME" else "gamehub.lite.LAUNCH_GAME",
        flags = mapOf("autoStartGame" to true),
        extensions = if (rc) setOf("steam", "steamappid") else setOf("steam", "steamappid", "pcgame", "localappid", "localgameid"),
    )

    private fun winlator(name: String, pkg: String, activity: String = ".XServerDisplayActivity") =
        ExternalPlayer(name, pkg, activity, GamePass.ExtraPath, extra = "shortcut_path", action = null, extensions = setOf("desktop"))

    private val table: Map<Console, List<ExternalPlayer>> = mapOf(
        Console.NES to listOf(
            ExternalPlayer("NES.emu", "com.explusalpha.NesEmu", IMAGINE, GamePass.ViewUri, mime = ZIP),
        ) + retroarch("nestopia" to "Nestopia", "fceumm" to "FCEUmm", "mesen" to "Mesen", mesenCE, "bnes" to "bNES", "quicknes" to "QuickNES") + nesoid,
        Console.SNES to listOf(
            ExternalPlayer("Snes9x EX+", "com.explusalpha.Snes9xPlus", IMAGINE, GamePass.ViewUri, mime = ZIP),
        ) + retroarch(
            "snes9x" to "Snes9x", "bsnes" to "bsnes", "bsnes_hd_beta" to "bsnes HD Beta",
            "snes9x2010" to "Snes9x 2010", "snes9x2005_plus" to "Snes9x 2005 Plus", "snes9x2005" to "Snes9x 2005",
            "snes9x2002" to "Snes9x 2002", "mesen-s" to "Mesen-S", mesenCE,
            "bsnes2014_accuracy" to "bsnes 2014 Accuracy", "bsnes2014_performance" to "bsnes 2014 Performance",
            "bsnes2014_balanced" to "bsnes 2014 Balanced", "bsnes_mercury_accuracy" to "bsnes Mercury Accuracy",
            "bsnes_mercury_performance" to "bsnes Mercury Performance", "bsnes_mercury_balanced" to "bsnes Mercury Balanced",
            "bsnes_cplusplus98" to "bsnes C++98", "higan_sfc" to "higan SFC", "higan_sfc_balanced" to "higan SFC Balanced",
            "mednafen_snes" to "Beetle bsnes", "mednafen_supafaust" to "Beetle Supafaust",
        ) + ExternalPlayer("SUPER ZSNES", "com.zsnes.superzsnes", "com.unity3d.player.UnityPlayerActivity", GamePass.ViewUri, action = ExternalPlayer.ACTION_MAIN),
        Console.N64 to listOf(
            ExternalPlayer("Mupen64Plus FZ", "org.mupen64plusae.v3.fzurita", MUPEN, GamePass.ViewUri),
            ExternalPlayer("Mupen64Plus FZ Pro", "org.mupen64plusae.v3.fzurita.pro", MUPEN, GamePass.ViewUri),
            ExternalPlayer("Mupen64Plus Alpha", "org.mupen64plusae.v3.alpha", MUPEN, GamePass.ViewUri),
            ExternalPlayer("Gopher64", "io.github.gopher64.gopher64", ".SlintActivity", GamePass.ViewUri),
        ) + retroarch(
            "mupen64plus_next_gles3" to "Mupen64Plus-Next", "parallel_n64" to "ParaLLEl N64", "mupen64plus_next_gles2" to "Mupen64Plus-Next GLES2",
        ) + listOf(
            ExternalPlayer("Mupen64Plus-AE", "paulscode.android.mupen64plusae", ".MainActivity", GamePass.ViewPath),
            ExternalPlayer("Mupen64Plus (Joey)", "org.mupen64plusae.v3.alpha.debug", MUPEN, GamePass.ViewUri),
        ),
        Console.GAMECUBE to dolphins,
        Console.WII to dolphins,
        // The consoles Emufii drives: these forks open a game alone, none of them is driven for a session.
        Console.SWITCH to listOf(
            ExternalPlayer("Citron", "org.citron.citron_emu", ".activities.EmulationActivity", GamePass.ViewUri, action = NFC),
            ExternalPlayer("Eden Duo", "dev.igawa6.edenduo", YUZU, GamePass.ViewUri, action = NFC),
            ExternalPlayer("Eden Nightly (Legacy)", "dev.legacy.eden_emulator.nightly", YUZU, GamePass.ViewUri, action = NFC),
            ExternalPlayer("Kenji-NX", "org.kenjinx.android", ".MainActivity", GamePass.ExtraUri, extra = "bootPath", action = "org.kenjinx.android.LAUNCH_GAME"),
            ExternalPlayer("Sudachi", "org.sudachi.sudachi_emu", ".activities.EmulationActivity", GamePass.ViewUri, action = NFC),
            ExternalPlayer("Yuzu", "org.yuzu.yuzu_emu", ".activities.EmulationActivity", GamePass.ViewUri, action = NFC),
            ExternalPlayer("Skyline", "skyline.emu", "emu.skyline.EmulationActivity", GamePass.ViewUri),
            ExternalPlayer("Strato", "org.stratoemu.strato", ".EmulationActivity", GamePass.ViewUri),
            ExternalPlayer("Yuzu Early Access", "org.yuzu.yuzu_emu.ea", YUZU, GamePass.ViewUri, action = NFC),
            ExternalPlayer("Suyu", "dev.suyu.suyu_emu.relWithDebInfo", "dev.suyu.suyu_emu.activities.EmulationActivity", GamePass.ViewUri),
            ExternalPlayer("Benji-SC", "org.benjisc.android", "org.kenjinx.android.MainActivity", GamePass.ExtraUri, extra = "bootPath", action = "org.kenjinx.android.LAUNCH_GAME"),
            ExternalPlayer("Sudachi Early Access", "org.sudachi.sudachi_emu.ea", "org.sudachi.sudachi_emu.activities.EmulationActivity", GamePass.ViewUri, action = NFC),
            ExternalPlayer("Eden Duo Dev", "dev.igawa6.edenduo.dev", YUZU, GamePass.ViewUri, action = NFC),
            ExternalPlayer("Lemon", "dev.lemon.lemon_emulator", "dev.lemon.lemon_emu.activities.EmulationActivity", GamePass.ViewUri, action = NFC),
        ),
        Console.THREE_DS to listOf(
            ExternalPlayer("Borked 3DS", "io.github.borked3ds.android", ".activities.EmulationActivity", GamePass.ViewUri),
            ExternalPlayer("Mandarine", "io.github.mandarine3ds.mandarine", ".activities.EmulationActivity", GamePass.ViewUri),
            ExternalPlayer("Citra", "org.citra.citra_emu", CITRA, GamePass.ViewUri),
            ExternalPlayer("Thread3D", "org.thread3d.app", ".LaunchActivity", GamePass.ViewUri),
            ExternalPlayer("Citra Canary", "org.citra.citra_emu.canary", CITRA, GamePass.ViewUri),
            ExternalPlayer("Lemonade Alpha", "org.gamerytb.lemonade.canary", CITRA, GamePass.ViewUri),
            ExternalPlayer("Lime 3DS", "io.github.lime3ds.android", ".activities.EmulationActivity", GamePass.ViewUri, variant = "lime"),
            ExternalPlayer("Mandarine Neo", "io.github.ptyfyre.mandarine.neo", ".activities.EmulationActivity", GamePass.ViewUri),
            ExternalPlayer("Citra (AnTuTu)", "com.antutu.ABenchMark", "org.citra.emu.ui.EmulationActivity", GamePass.ExtraPath, extra = "GamePath"),
            ExternalPlayer("Citra (org.citra.emu)", "org.citra.emu", ".ui.EmulationActivity", GamePass.ExtraPath, extra = "GamePath"),
            ExternalPlayer("Citra (path)", "org.citra.citra_emu", ".ui.EmulationActivity", GamePass.ExtraPath, extra = "GamePath", variant = "path"),
            pokeDaisy,
        ) + retroarch("azahar" to "Azahar", builds = listOf(RA64)) +
            retroarch("citra2018" to "Citra 2018", "citra_canary" to "Citra Canary", "citra" to "Citra"),
        Console.DS to listOf(
            melon("melonDS Nightly", "me.magnum.melonds.nightly"),
            melon("WideMelon", "io.github.pruefsumme.widemelon"),
            melon("KH Melon Mix", "com.nireves333.melonmix"),
            ExternalPlayer("DraStic", "com.dsemu.drastic", ".DraSticActivity", GamePass.ViewUri, action = null),
            pizzaBoy("Pizza Boy Double Slice", "com.pizzaemulators.pbds"),
        ) + retroarch("melondsds" to "melonDS DS", "desmume" to "DeSmuME", "melonds" to "melonDS", "desmume2015" to "DeSmuME 2015") + listOf(
            ExternalPlayer("seedlessDS", "com.seedlessds.app", ".LaunchGame", GamePass.ExtraPath, extra = "rom_path", action = null),
            melon("melonDS Dev (Dual Screen)", "me.magnum.melonds.dev"),
            ExternalPlayer("NooDS", "com.hydra.noods", ".FileBrowser", GamePass.ExtraPath, extra = "LaunchPath", action = null),
            pokeDaisy,
        ),
        Console.PS2 to listOf(
            ExternalPlayer("ARMSX2 Nightly", "com.armsx2.nightly", "com.armsx2.MainActivity", GamePass.ViewUri),
            ExternalPlayer("AetherSX2", "xyz.aethersx2.android", ".EmulationActivity", GamePass.ExtraUri, extra = "bootPath", action = ExternalPlayer.ACTION_MAIN),
            aether("NetherSX2", "xyz.aethersx2.tturnip"),
            ExternalPlayer("ARMSX2 (Play Store)", "come.nanodata.armsx2", "com.armsx2.MainActivity", GamePass.ViewUri),
            ExternalPlayer("AetherSX2 Turnip", "xyz.aethersx2.custom", ".EmulationActivity", GamePass.ExtraUri, extra = "bootPath", action = ExternalPlayer.ACTION_MAIN),
        ) + retroarch("play" to "Play!"),
        Console.PSP to listOf(
            ExternalPlayer("PPSSPP Legacy", "org.ppsspp.ppsspplegacy", PPSSPP, GamePass.ViewUri, mime = OCTET),
            ExternalPlayer("PPSSPP Duo", "org.ppsspp.ppssppduo", PPSSPP, GamePass.ViewUri, mime = OCTET),
        ) + retroarch("ppsspp" to "PPSSPP"),
        Console.GB to gameBoy,
        Console.GBC to gameBoy,
        Console.GBA to listOf(
            pizzaBoy("Pizza Boy A Pro", "it.dbtecno.pizzaboygbapro"),
            pizzaBoy("Pizza Boy GBA", "it.dbtecno.pizzaboygba"),
            skyEmu,
            ExternalPlayer("GBA.emu", "com.explusalpha.GbaEmu", IMAGINE, GamePass.ViewUri, mime = ZIP),
        ) + retroarch(
            "mgba" to "mGBA", "vba_next" to "VBA Next", "gpsp" to "gpSP", "vbam" to "VBA-M",
            "mednafen_gba" to "Beetle GBA", "meteor" to "Meteor", mesenCE,
        ) + listOf(
            ExternalPlayer("My Boy!", "com.fastemulator.gba", ".EmulatorActivity", GamePass.ViewUri),
            ExternalPlayer("My Boy! Free", "com.fastemulator.gbafree", "com.fastemulator.gba.EmulatorActivity", GamePass.ViewPath),
            linkBoy, gbaDuo, pokeDaisy,
            ExternalPlayer("GBA DS", "io.github.kyannon.gbads", ".LauncherActivity", GamePass.ViewUri),
        ),
        Console.PS1 to listOf(
            ExternalPlayer(
                "DuckStation", "com.github.stenzek.duckstation", ".EmulationActivity", GamePass.ExtraUri, extra = "bootPath",
                flags = mapOf("resumeState" to false),
            ),
            ExternalPlayer("ePSXe", "com.epsxe.ePSXe", ".ePSXe", GamePass.ExtraPath, extra = "com.epsxe.ePSXe.isoName", action = ExternalPlayer.ACTION_MAIN),
        ) + retroarch(
            "swanstation" to "SwanStation", "pcsx_rearmed" to "PCSX ReARMed", "mednafen_psx_hw" to "Beetle PSX HW",
            "duckstation" to "DuckStation", "mednafen_psx" to "Beetle PSX",
        ) + listOf(
            ExternalPlayer("ARMSX1", "com.nanodata.armsx", "com.armsx2.Main", GamePass.ViewUri),
            ExternalPlayer("FPse", "com.emulator.fpse", ".Main", GamePass.ViewPath),
            ExternalPlayer("FPse64", "com.emulator.fpse64", ".Main", GamePass.ViewPath),
        ),
        Console.MASTER_SYSTEM to listOf(mdEmu, pizzaBoySega) + masterSystemCores,
        Console.MEGA_DRIVE to listOf(mdEmu, pizzaBoySega) + segaCores +
            ExternalPlayer("Gensoid", "com.androidemu.gens", ".EmulatorActivity", GamePass.ViewPath),
        Console.GAME_GEAR to listOf(pizzaBoySega) + masterSystemCores + listOf(
            ExternalPlayer("Gearoid", "com.androidemu.gg", ".EmulatorActivity", GamePass.ViewPath),
            ExternalPlayer("MasterGear", "com.fms.mg", "com.fms.emulib.MainActivity", GamePass.ViewUri),
        ),
        Console.SATURN to listOf(
            ExternalPlayer(
                "YabaSanshiro 2 Pro", "org.devmiyax.yabasanshioro2.pro", "org.uoyabause.android.Yabause", GamePass.ExtraUri,
                extra = "org.uoyabause.android.FileNameUri", action = ExternalPlayer.ACTION_MAIN,
            ),
            ExternalPlayer(
                "YabaSanshiro 2", "org.devmiyax.yabasanshioro2", "org.uoyabause.android.Yabause", GamePass.ExtraUri,
                extra = "org.uoyabause.android.FileNameUri",
            ),
        ) + retroarch("yabasanshiro" to "YabaSanshiro", "mednafen_saturn" to "Beetle Saturn", "ymir" to "Ymir", "yabause" to "Yabause") + listOf(
            ExternalPlayer("Saturn.emu", "com.explusalpha.SaturnEmu", IMAGINE, GamePass.ViewPath, action = null),
            ExternalPlayer("YabaSanshiro Pro", "org.uoyabause.android.pro", "org.uoyabause.android.Yabause", GamePass.ExtraPath, extra = "org.uoyabause.android.FileNameEx"),
            ExternalPlayer("YabaSanshiro", "org.uoyabause.android", ".Yabause", GamePass.ExtraPath, extra = "org.uoyabause.android.FileNameEx"),
        ),
        Console.DREAMCAST to listOf(flycast, redream) + flycastCore + listOf(flycastDev, reicast),
        Console.NEO_GEO to retroarch("fbneo" to "FinalBurn Neo", "geolith" to "Geolith", "fbalpha2012" to "FB Alpha 2012") +
            ExternalPlayer("NEO.emu", "com.explusalpha.NeoEmu", IMAGINE, GamePass.ViewPath, action = null, mime = ZIP),
        Console.FDS to listOf(
            ExternalPlayer("NES.emu", "com.explusalpha.NesEmu", IMAGINE, GamePass.ViewUri),
        ) + retroarch("nestopia" to "Nestopia", "fceumm" to "FCEUmm", "mesen" to "Mesen", mesenCE) + nesoid,
        Console.WII_U to listOf(
            ExternalPlayer("Cemu", "info.cemu.cemu", ".emulation.EmulationActivity", GamePass.ViewUri, action = null),
            ExternalPlayer("Cidemu", "dev.cidix.cidemu", "info.cemu.cemu.emulation.EmulationActivity", GamePass.ViewUri, action = null),
        ),
        Console.PS3 to listOf(
            ExternalPlayer("aPS3e", "aenu.aps3e", ".EmulatorActivity", GamePass.Ps3, extra = "iso_uri", action = "aenu.intent.action.APS3E"),
            ExternalPlayer("ARMSX3", "com.armsx3", "com.armsx2.MainActivity", GamePass.Ps3, extensions = setOf("iso")),
            ExternalPlayer("RPCSX", "net.rpcsx", ".MainActivity", GamePass.Ps3),
        ),
        Console.SEGA_CD to listOf(mdEmu) + segaCores,
        Console.SEGA_32X to listOf(mdEmu) + retroarch("picodrive" to "PicoDrive"),
        Console.NGP to pocketCores + ExternalPlayer("NGP.emu", "com.explusalpha.NgpEmu", IMAGINE, GamePass.ViewPath, action = null, mime = ZIP),
        Console.NGPC to pocketCores + ExternalPlayer("NGP.emu", "com.explusalpha.NgpEmu", IMAGINE, GamePass.ViewPath, action = null),
        Console.NEO_GEO_CD to retroarch("neocd" to "NeoCD", "fbneo" to "FinalBurn Neo"),
        Console.ARCADE to listOf(
            ExternalPlayer("MAME4droid 2024", "com.seleuco.mame4d2024", "com.seleuco.mame4droid.MAME4droid", GamePass.ViewUri),
            ExternalPlayer("MAME4droid", "com.seleuco.mame4droid", ".MAME4droid", GamePass.ViewUri),
        ) + retroarch(
            "fbneo" to "FinalBurn Neo", "mame2003_plus" to "MAME 2003-Plus", "mame2010" to "MAME 2010",
            "mame2003" to "MAME 2003", "mame2003_midway" to "MAME 2003 Midway", "mamearcade" to "MAME", "mame2000" to "MAME 2000",
            "fbalpha2012" to "FB Alpha 2012", "fbalpha2012_cps1" to "FB Alpha 2012 CPS1",
            "fbalpha2012_cps2" to "FB Alpha 2012 CPS2", "fbalpha2012_cps3" to "FB Alpha 2012 CPS3",
        ) + retroarch("fbalpha" to "FB Alpha", builds = listOf(RA32)) +
            ExternalPlayer("NEO.emu (CPS)", "com.explusalpha.neoemu", IMAGINE, GamePass.ViewPath, action = null, extensions = setOf("zip")),
        Console.NAOMI to listOf(flycast) + flycastCore + flycastDev,
        Console.ATOMISWAVE to listOf(flycast) + flycastCore + listOf(flycastDev, redream, reicast),
        Console.XBOX to listOf(
            ExternalPlayer("X1 BOX", "com.izzy2lost.x1box", ".LauncherActivity", GamePass.ExtraUri, extra = "AutoStartFile"),
            ExternalPlayer("hakuX", "com.rfandango.haku_x", ".LauncherActivity", GamePass.ViewUri, action = null),
        ),
        Console.PS_VITA to listOf(
            vita("Vita3K", "org.vita3k.emulator", ".Emulator"),
            vita("Vita3K Plus", "org.vita3kplus.emulator", "org.vita3k.emulator.Emulator"),
            vita("Vita3K ZX", "org.vita3k.emulator.ikhoeyZX", "org.vita3k.emulator.Emulator"),
        ),
        Console.DOS to retroarch("dosbox_pure" to "DOSBox Pure", "dosbox_core" to "DOSBox Core", "dosbox_svn" to "DOSBox SVN"),
        Console.SCUMMVM to listOf(
            // ScummVMActivity hands the data's scheme-specific part to the engine as its one argument.
            ExternalPlayer("ScummVM", "org.scummvm.scummvm", ".SplashActivity", GamePass.IdData, extra = "scummvm", action = ExternalPlayer.ACTION_MAIN),
        ) + retroarch("scummvm" to "ScummVM").map { it.copy(extensions = setOf("scummvm")) } +
            ExternalPlayer("ScummVM Debug", "org.scummvm.scummvm.debug", "org.scummvm.scummvm.SplashActivity", GamePass.IdData, extra = "scummvm", action = ExternalPlayer.ACTION_MAIN),
        Console.WINDOWS to listOf(
            // app/gamenative/utils/IntentLaunchManager.kt: `app_id` an int, `game_source` the store's name.
            ExternalPlayer("GameNative", "app.gamenative", ".MainActivity", GamePass.StoreId, extra = "app_id", action = "app.gamenative.LAUNCH_GAME", extensions = PlayerLaunch.stores.keys),
            gameHub("GameHub Lite", "gamehub.lite"),
            droidDeck("DroidDeck", "com.droiddeck.launcher"),
            droidDeck("DroidDeck (PUBG)", "com.tencent.ig"),
            droidDeck("DroidDeck (AnTuTu)", "com.antutu.benchmark.full"),
            droidDeck("DroidDeck (Ludashi)", "com.ludashi.benchmark"),
            gameHub("GameHub Lite RC", "emuready.gamehub.lite", rc = true),
            gameHub("GameHub Lite (AnTuTu)", "com.antutu.ABenchMark"),
            gameHub("GameHub Lite (PUBG)", "com.tencent.ig").copy(variant = "gamehub"),
            gameHub("GameHub Lite (Ludashi)", "com.ludashi.aibench"),
            winlator("Winlator CMod", "com.winlator.cmod"),
            winlator("Winlator CMod Proot", "com.cmodded.winlator", "com.winlator.XServerDisplayActivity"),
            winlator("Winlator CMod (Old)", "com.winlator"),
            ExternalPlayer("MiceWine", "com.micewine.emu", ".activities.MainActivity", GamePass.ExtraPath, extra = "exePath", action = null, extensions = setOf("lnk")),
            ExternalPlayer(
                "BannerHub", "banner.hub", "com.xiaoji.egggame.DeepLinkActivity", GamePass.GameHubId,
                action = "banner.hub.LAUNCH_GAME", flags = mapOf("autoStartGame" to true), extensions = setOf("localgameid"),
            ),
        ),
        Console.XBOX_360 to listOf(
            ExternalPlayer("Xendroid", "xendroid.compose", ".EmulatorHostActivity", GamePass.ExtraUri, extra = "game_uri"),
            ExternalPlayer("ax360e", "aenu.ax360e", ".EmulatorActivity", GamePass.ExtraUri, extra = "game_uri", action = "aenu.intent.action.AX360E"),
            ExternalPlayer("X360 Mobile", "emu.x360mobile.com", ".MainActivity", GamePass.ViewUri),
            ExternalPlayer("Xendroid+", "xendroid.compose.fork", "xendroid.compose.EmulatorHostActivity", GamePass.ExtraUri, extra = "game_uri", action = null),
            ExternalPlayer("X360 Mobile (Legacy)", "emu.x360.mobile", ".X360MobileGameLaunchActivity", GamePass.ViewUri, action = null),
            ExternalPlayer("ax360e Free", "aenu.ax360e.free", "aenu.ax360e.EmulatorActivity", GamePass.ExtraUri, extra = "game_uri", action = "aenu.intent.action.AX360E"),
        ),
    )
}
