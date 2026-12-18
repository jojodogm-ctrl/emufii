package eu.emufii.app.artwork

import eu.emufii.app.CataloguePolicy
import eu.emufii.app.library.Console
import eu.emufii.app.ui.screens.library.readShelfLots
import eu.emufii.app.ui.screens.library.shelfModel
import eu.emufii.app.ui.screens.library.wrapSpineShare
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

class BoxArtworkTest {
    private fun scans(console: Console, code: String): Map<String, List<PhysicalAsset>> {
        val directory = File(requireNotNull(System.getProperty("emufii.catalogue")))
        val platform = physicalConsole(console)
        val keys = physicalArtworkKeys(console, code, null).toSet()
        val matches = mutableListOf<GameArtEntry>()
        val json = File(directory, "$platform.json")
        readIndexedGames(File(directory, "$platform.idx").readBytes(), keys, {
            if (json.isFile) json.inputStream() else GZIPInputStream(File(directory, "$platform.json.gz").inputStream())
        }) { _, game -> matches += ArtDb.entry(game) }
        return matches.single().candidates
    }

    @Test fun retailWrapsMatchTheCartridgeOrDisc() {
        for ((console, code, region) in listOf(
            Triple(Console.DS, "NDS-AMCE-01", "US"),
            Triple(Console.THREE_DS, "CTR-P-AMKP", "EU"),
            Triple(Console.GAMECUBE, "GM4P01", "EU"),
            Triple(Console.WII, "RMCP01", "EU"),
            Triple(Console.PS2, "SLES-50539", "EU"),
            Triple(Console.PSP, "PSP-ULUS10567", "US"),
        )) {
            val lots = rankPhysicalLots(scans(console, code), code, region, language = "fr", sharpHeight = 900)
            val wrap = lots.first().getValue("full").first()
            assertEquals("box-full", wrap.type)
            val width = requireNotNull(wrap.width)
            val height = requireNotNull(wrap.height)
            val spine = width * wrapSpineShare(shelfModel(console), width, height)
            assertTrue(code, spine > 0 && (width - spine) / 2 > height / 2)
        }
    }

    @Test fun directScansCompleteTheSelectedCover() {
        val chosen = PhysicalAsset("content://images/1", "box-front")
        val direct = GameTdbArtwork.candidates(Console.THREE_DS, "CTR-P-AMKP", "Europe", "fr")
        val lot = addDirectSides(mapOf("front" to listOf(chosen)), direct)
        assertEquals(chosen, lot.getValue("front").single())
        assertEquals("https://art.gametdb.com/3ds/backHQ/FR/AMKP.jpg", lot.getValue("back").first().url)
        assertEquals("https://art.gametdb.com/3ds/coverfullHQ/FR/AMKP.jpg", lot.getValue("full").first().url)
    }

    @Test fun cachedTileGivesWayToTheSleeveButAPersonalCoverStays() = runBlocking {
        val sleeve = scans(Console.WII, "RMCP01").getValue("full").first().url
        val lots = listOf(mapOf("full" to listOf(sleeve)))
        var front: String? = null
        assertTrue(readShelfLots(lots, beforeRemote = { front = "cached tile" }) { lot, local ->
            if (!local) front = lot.getValue("full").single()
            !local
        })
        assertEquals(sleeve, front)

        val choice = "content://images/1"
        assertTrue(readShelfLots(lots, choice, beforeRemote = { error("Unexpected lookup") }) { lot, local ->
            assertTrue(local)
            assertEquals(choice, lot.getValue("front").single())
            assertEquals(sleeve, lot.getValue("full").single())
            true
        })
    }

    @Test fun releaseAllowsScanDownloadsAndKeepsManualRestrictions() {
        val policy = CataloguePolicy(release = true)
        for (host in listOf("art.gametdb.com", "images.launchbox-app.com", "thumbnails.libretro.com",
            "photos.imageevent.com", "psxdatacenter.com", "archive.org", "ia800001.us.archive.org")) {
            assertFalse(host, policy.blocked(host))
        }
        assertFalse(policy.blocked("raw.githubusercontent.com", "/xlenore/ps2-covers/main/covers/default/SLES-50539.jpg"))
        assertTrue(policy.blocked("raw.githubusercontent.com", "/xlenore/unrelated/file"))
        assertTrue(policy.blocked("www.videogamemanual.com"))
        assertTrue(policy.blocked("raw.githubusercontent.com", "/johaknigiu/manual"))
    }
}
