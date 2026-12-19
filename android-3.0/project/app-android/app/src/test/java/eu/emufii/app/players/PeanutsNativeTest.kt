package eu.emufii.app.players

import eu.emufii.app.library.Backend
import eu.emufii.app.library.Console
import org.junit.Assert.assertEquals
import org.junit.Test

class PeanutsNativeTest {
    @Test fun nupSharesTheSwitchLibrary() {
        assertEquals(Console.SWITCH, Console.forExtension("NUP"))
        assertEquals(Console.SWITCH, Console.forFolder("Switch", "nup"))
        assertEquals(Console.SWITCH, Console.forExtension("nsp"))
        assertEquals(Console.SWITCH, Console.forExtension("xci"))
        assertEquals(Backend.EDEN, Console.SWITCH.backend)
    }

    @Test fun opensTheSelectedDocumentInPeanutsNative() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3AGames/document/primary%3AGames%2FMy%20Game.nup"
        val player = requireNotNull(PlayerCatalog.player(Console.SWITCH, PlayerCatalog.PEANUTS))
        val launch = requireNotNull(PlayerLaunch.gameSpec(player, uri, null, null, "My Game.NUP", null))
        assertEquals("dev.nxnative.android.peanuts", launch.pkg)
        assertEquals("dev.nxnative.android.peanuts.Launch", launch.activity)
        assertEquals("android.intent.action.VIEW", launch.action)
        assertEquals(uri, launch.data)
        assertEquals(uri, launch.grant)
    }

    @Test fun conventionalDumpUsesInstalledPeanutsTitleOnly() {
        val player = requireNotNull(PlayerCatalog.player(Console.SWITCH, PlayerCatalog.PEANUTS))
        val title = "0100000000000000"
        val launch = requireNotNull(PlayerLaunch.gameSpec(player, "content://test", null, null, "Game.nsp", title))
        assertEquals(mapOf("title_id" to title), launch.strings)
        assertEquals(null, launch.data)
        assertEquals(null, launch.grant)
        assertEquals(null, PlayerLaunch.gameSpec(player, "content://test", null, null, "Game.xci", null))
    }
}
