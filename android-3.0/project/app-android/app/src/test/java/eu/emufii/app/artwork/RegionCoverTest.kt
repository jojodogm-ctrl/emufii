package eu.emufii.app.artwork

import eu.emufii.app.library.Console
import eu.emufii.app.library.RomTagReader
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RegionCoverTest {
    private fun asset(provider: String, region: String, code: String? = null, type: String = "box-front", height: Int? = null, languages: List<String> = emptyList()) =
        PhysicalAsset("https://example.test/$provider/$type/$region", type, region = region, height = height, width = height,
            productCodes = listOfNotNull(code), languages = languages, source = JSONObject().put("provider", provider).put("id", provider + region))

    private fun region(name: String) = RomTagReader.read(Console.GBA, null, null, name).region

    @Test fun shortRegionTagsAreRead() {
        assertEquals("France", region("Fire Emblem (FR).gba"))
        assertEquals("Europe", region("Banjo-Kazooie - Grunty's Revenge (E).gba"))
        assertEquals("USA", region("Game (U) [!].gba"))
    }

    @Test fun languageListsAndDumpFlagsAreNoRegion() {
        assertNull(region("Game (Fr,De).gba"))
        assertNull(region("Game (Fr).gba"))
        assertNull(region("Game [f].gba"))
        assertEquals("USA", region("Game (USA) (FR).gba"))
        assertEquals("Europe", region("Game (Europe) (En,Fr,De).gba"))
    }

    @Test fun frenchGbaDumpWearsTheEuropeanBox() {
        val fronts = mapOf("front" to listOf("Japan", "North America", "Europe").map { asset("launchbox", it) })
        val rom = region("Golden Sun - L'Age Perdu (FR).gba")
        assertEquals("Europe", rankPhysicalLots(fronts, null, rom, language = "fr", country = "FR").first().getValue("front").first().region)
    }

    /** The first picture an app that walks front then full would print, with GameTDB's missing French scan. */
    @Test fun deadFrenchFrontDoesNotPrintTheAmericanWrap() {
        val candidates = mapOf(
            "front" to listOf(asset("gametdb", "FR", "ASMP"), asset("gametdb", "UK", "ASMP"),
                asset("libretro", "EU", "ASMP", height = 465, languages = listOf("en", "fr", "de", "es", "it")), asset("libretro", "US", "ASME", height = 458)),
            "full" to listOf(asset("vgsc", "US", type = "box-full", height = 1370, languages = listOf("en"))),
        )
        val lot = rankPhysicalLots(candidates, "ASMP", "Europe", language = "fr", country = "FR", sharpHeight = 600).first()
        assertEquals("FR", lot.getValue("front").first().region)
        val printed = (lot.getValue("front") + lot["full"].orEmpty()).first { it.region != "FR" }
        assertEquals("UK", printed.region)
        assertEquals("US", lot.getValue("full").first().region)
    }
}
