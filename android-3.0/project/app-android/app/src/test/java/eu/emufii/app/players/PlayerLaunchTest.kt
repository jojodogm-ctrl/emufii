package eu.emufii.app.players

import eu.emufii.app.library.Console
import eu.emufii.app.library.emulatorPackages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PlayerLaunchTest {
    @Test fun thread3dOpensTheGameDocumentForSoloPlayOnly() {
        val player = requireNotNull(PlayerCatalog.player(Console.THREE_DS, "org.thread3d.app"))
        assertEquals("Thread3D", player.name)
        assertFalse(player.pkg in Console.THREE_DS.emulatorPackages)

        val uri = "content://com.android.externalstorage.documents/document/primary%3AGames%2FGame.3ds"
        val launch = requireNotNull(PlayerLaunch.spec(player, uri, path = null))
        assertEquals("org.thread3d.app.LaunchActivity", launch.activity)
        assertEquals("android.intent.action.VIEW", launch.action)
        assertEquals(uri, launch.data)
        assertEquals(uri, launch.grant)
    }
}
