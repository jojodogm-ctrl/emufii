package eu.emufii.app.players

import eu.emufii.app.library.Backend
import eu.emufii.app.library.Console
import eu.emufii.app.library.EmulatorPick
import eu.emufii.app.library.EmulatorVariant
import eu.emufii.app.library.emulatorPackages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLaunchTest {
    private val uri = "content://com.android.externalstorage.documents/document/primary%3AGames%2FGame.3ds"
    private val path = "/storage/emulated/0/Games/Disc 1.iso"

    private fun player(console: Console, key: String) = requireNotNull(PlayerCatalog.player(console, key)) { "$console $key" }

    @Test fun everySoloChoiceHasItsOwnKeyAndStaysOutOfSessions() {
        assertEquals(37, Console.entries.size)
        for (console in Console.entries) {
            val players = PlayerCatalog.playersFor(console)
            assertTrue(console.name, players.isNotEmpty())
            assertEquals(console.name, players.size, players.distinctBy { it.id }.size)
            for (p in players) {
                assertEquals(p.pkg, EmulatorPick.resolve(console, p.id, solo = true) { error(p.name) })
                if (console.backend == Backend.NONE) continue
                assertFalse(p.name, p.id in console.emulatorPackages)
                assertNull(p.name, EmulatorPick.resolve(console, p.id, solo = false) { p.id })
                val driven = console.emulatorPackages.firstOrNull()
                assertEquals(p.name, driven, EmulatorPick.resolve(console, p.id, solo = false) { driven })
            }
        }
    }

    @Test fun sharedPackagesKeepDistinctLaunchTargets() {
        val citra = player(Console.THREE_DS, "org.citra.citra_emu")
        val alternate = player(Console.THREE_DS, "org.citra.citra_emu#path")
        assertEquals(citra.pkg, alternate.pkg)
        assertEquals("org.citra.citra_emu.ui.EmulationActivity", alternate.activityClass)
        assertEquals(uri, PlayerLaunch.spec(citra, uri, path)?.data)
        assertEquals(path, PlayerLaunch.spec(alternate, uri, path)?.strings?.get("GamePath"))
        val lime = player(Console.THREE_DS, "io.github.lime3ds.android#lime")
        assertEquals("io.github.lime3ds.android.activities.EmulationActivity", lime.activityClass)
        assertNull(EmulatorPick.resolve(Console.THREE_DS, lime.id, solo = false) { null })
        assertEquals("com.droiddeck.launcher.FrontEndActivity", player(Console.WINDOWS, "com.tencent.ig").activityClass)
        assertEquals("gamehub.lite.LAUNCH_GAME", player(Console.WINDOWS, "com.tencent.ig#gamehub").action)
    }

    @Test fun thread3dOpensTheGameDocumentForSoloPlayOnly() {
        val player = requireNotNull(PlayerCatalog.player(Console.THREE_DS, "org.thread3d.app"))
        assertEquals("Thread3D", player.name)
        assertFalse(player.pkg in Console.THREE_DS.emulatorPackages)

        val launch = requireNotNull(PlayerLaunch.spec(player, uri, path = null))
        assertEquals("org.thread3d.app.LaunchActivity", launch.activity)
        assertEquals("android.intent.action.VIEW", launch.action)
        assertEquals(uri, launch.data)
        assertEquals(uri, launch.grant)
    }

    @Test fun rawPathsAreNeverReplacedWithDocumentUris() {
        val flycast = player(Console.NAOMI, "com.flycast.emulator#dev")
        assertNull(PlayerLaunch.spec(flycast, uri, null))
        val launch = requireNotNull(PlayerLaunch.spec(flycast, uri, path))
        assertEquals(path, launch.data)
        assertNull(launch.grant)
        val old = player(Console.WII, "org.mm.jr")
        val modern = player(Console.GAMECUBE, "org.dolphinemu.mmjr")
        assertEquals(path, PlayerLaunch.spec(old, uri, path)?.strings?.get("AutoStartFile"))
        assertEquals(uri, PlayerLaunch.spec(modern, uri, path)?.strings?.get("AutoStartFile"))
        assertNull(PlayerLaunch.spec(player(Console.DS, "com.hydra.noods"), uri, path)?.action)
    }

    @Test fun retroArchUsesTheRightBuildAndLibrary() {
        val azahar = player(Console.THREE_DS, "com.retroarch.aarch64#azahar")
        assertEquals("/data/data/com.retroarch.aarch64/cores/azahar_libretro.so", PlayerLaunch.spec(azahar, uri, path)?.strings?.get("LIBRETRO"))
        assertNull(PlayerCatalog.player(Console.THREE_DS, "com.retroarch.ra32#azahar"))
        assertNull(PlayerCatalog.player(Console.ARCADE, "com.retroarch.aarch64#fbalpha"))
        val alpha = player(Console.ARCADE, "com.retroarch.ra32#fbalpha")
        assertEquals("/data/data/com.retroarch.ra32/cores/fbalpha_libretro_android.so", PlayerLaunch.spec(alpha, uri, path)?.strings?.get("LIBRETRO"))
        assertEquals("DoubleCherryGB", player(Console.GBC, "com.retroarch#DoubleCherryGB").core)
    }

    @Test fun ps3FilesAndFolderShortcutsUseDifferentExtras() {
        val rpcsx = player(Console.PS3, "net.rpcsx")
        val iso = requireNotNull(PlayerLaunch.spec(rpcsx, uri, path, filename = "Game.iso"))
        assertEquals(path, iso.streamPath)
        assertNull(iso.grant)
        val name = "Game.ps3folder"
        val id = PlayerLaunch.shortcutId(rpcsx, name, "[ps3folder] /storage/SD Card/My Game")
        val folder = requireNotNull(PlayerLaunch.spec(rpcsx, uri, null, id, name))
        assertNull(folder.streamPath)
        assertEquals("/storage/SD Card/My Game", folder.strings["game_dir"])
        assertNull(PlayerLaunch.spec(player(Console.PS3, "com.armsx3"), uri, path, id, name))
        assertEquals(uri, PlayerLaunch.spec(player(Console.PS3, "aenu.aps3e"), uri, null, filename = "Game.iso")?.strings?.get("iso_uri"))
    }

    @Test fun windowsPicksFollowTheFileAndKeepValidOverrides() {
        fun options(filename: String) = PlayerCatalog.playersFor(Console.WINDOWS).filter { it.accepts(filename) }.map {
            EmulatorVariant(it.pkg, it.name, null, 0, it.id)
        }
        val desktop = options("Game.DESKTOP")
        assertEquals("com.winlator.cmod", EmulatorPick.soloKey(desktop, "gamehub.lite", "app.gamenative"))
        assertEquals("com.winlator", EmulatorPick.soloKey(desktop, "com.winlator", "com.winlator.cmod"))
        assertEquals("com.micewine.emu", options("Game.lnk").single().key)
        assertEquals(Console.WINDOWS, Console.forFolder("pc", "desktop"))
        assertNull(Console.forExtension("lnk"))
        val hub = player(Console.WINDOWS, "gamehub.lite")
        val id = PlayerLaunch.shortcutId(hub, "Game.steamappid", "[steamappid] 620")
        assertEquals("620", PlayerLaunch.spec(hub, uri, null, id, "Game.steamappid")?.strings?.get("steamAppId"))
        assertEquals("com.game", PlayerLaunch.spec(hub, uri, null, "com.game", "Game.localgameid")?.strings?.get("localGameId"))
        assertNull(PlayerLaunch.spec(hub, uri, null, "620", "Game.gog"))
    }

    @Test fun taggedShortcutsAreScopedToTheirConsole() {
        assertNull(Console.forExtension("dpt"))
        assertEquals(Console.PS_VITA, Console.forFolder("vita", "dpt"))
        assertEquals(Console.SCUMMVM, Console.forFolder("ScummVM", "dpt"))
        val vita = player(Console.PS_VITA, "org.vita3k.emulator.ikhoeyZX")
        val tag = PlayerLaunch.shortcutId(vita, "Game.dpt", "[vita_game_id] PCSE00120")
        assertEquals(listOf("-r", "PCSE00120"), PlayerLaunch.spec(vita, uri, null, tag)?.lists?.get("AppStartParameters"))
        val scumm = player(Console.SCUMMVM, "org.scummvm.scummvm.debug")
        assertNull(PlayerLaunch.shortcutId(scumm, "Game.dpt", "[vita_game_id] PCSE00120"))
        assertEquals("monkey2", PlayerLaunch.shortcutId(scumm, "Game.dpt", "[scummvm_id] monkey2"))
    }
}
