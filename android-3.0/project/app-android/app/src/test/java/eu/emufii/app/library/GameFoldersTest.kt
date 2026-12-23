package eu.emufii.app.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameFoldersTest {
    private val classics = GameFolder("a1b2c3d4", "My classics", listOf("zelda", "mario", "kirby"), front = "mario")

    @Test fun foldersComeBackAsTheyWereStored() {
        val folders = listOf(classics, GameFolder("0f0f0f0f", "Été \"2026\", à finir"), GameFolder("77aa77aa", "Solo", listOf("file:a,b.nds")))
        assertEquals(folders, GameFolders.decode(GameFolders.encode(folders)))
        assertEquals(emptyList<GameFolder>(), GameFolders.decode(null))
        assertEquals(emptyList<GameFolder>(), GameFolders.decode("not json"))
    }

    @Test fun aDamagedFolderCostsItselfOnly() {
        val stored = """[
            {"id":"a1b2c3d4","name":"  Kept  ","games":["x","x","","y"],"front":"gone"},
            {"id":"a1b2c3d4","name":"Same id"},
            {"id":"With Space","name":"Bad id"},
            {"id":"0f0f0f0f","name":"   "},
            42,
            {"id":"77aa77aa","name":"No games"}
        ]"""
        assertEquals(
            listOf(GameFolder("a1b2c3d4", "Kept", listOf("x", "y")), GameFolder("77aa77aa", "No games")),
            GameFolders.decode(stored),
        )
    }

    @Test fun aGameIsHeldOnceAndLeavesWithItsPlaceInFront() {
        assertEquals(classics, classics.with("zelda"))
        assertEquals(listOf("zelda", "mario", "kirby", "metroid"), classics.with("metroid").games)
        assertEquals(GameFolder("a1b2c3d4", "My classics", listOf("zelda", "kirby")), classics.without("mario"))
        assertEquals("mario", classics.without("kirby").front)
    }

    @Test fun onlyAGameOfTheFolderStandsInFront() {
        assertEquals("kirby", classics.fronting("kirby").front)
        assertNull(classics.fronting("metroid").front)
        assertNull(classics.fronting(null).front)
    }

    @Test fun aGamesSecondDumpTakesItsPlaceBesideIt() {
        val adopted = classics.adopting("mario", "mario-eu")
        assertEquals(listOf("zelda", "mario", "mario-eu", "kirby"), adopted.games)
        assertEquals("mario-eu", adopted.front)
        assertEquals("mario", classics.adopting("zelda", "zelda-eu").front)
        assertEquals(classics, classics.adopting("metroid", "metroid-eu"))
        assertEquals(classics, classics.adopting("mario", "kirby"))
    }

    @Test fun aNameIsTrimmedAndCutToItsLength() {
        assertEquals("Mes RPG", GameFolders.cleanName("  Mes RPG "))
        assertNull(GameFolders.cleanName("   "))
        assertEquals(GameFolders.NAME_MAX, GameFolders.cleanName("x".repeat(90))!!.length)
    }
}
