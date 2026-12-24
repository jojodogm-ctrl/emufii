package eu.emufii.app.ui.screens.library

import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.chosenSpine
import eu.emufii.app.artwork.groupArtworkKeys
import eu.emufii.app.library.Console
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SpineDesignTest {
    // Every glyph as wide as a heavy capital: a real font's line is never longer.
    private val measure = { text: String, size: Float -> text.length * size * 0.7f }

    @Test fun thePlayersSpineComesFirstThenTheReleasesThenAMadeOne() {
        val asked = mutableListOf<String>()
        fun pick(own: String?, printed: String?, made: String?) = resolveSpine(
            own = { asked += "own"; own },
            printed = { asked += "printed"; printed },
            made = { asked += "made"; made },
        )
        val own = requireNotNull(pick("picture", "scan", "drawing"))
        assertEquals(SpineSource.Own, own.source)
        assertEquals("picture", own.image)
        assertEquals(listOf("own"), asked)

        asked.clear()
        val printed = requireNotNull(pick(null, "scan", "drawing"))
        assertEquals(SpineSource.Printed, printed.source)
        assertEquals("scan", printed.image)
        assertEquals(listOf("own", "printed"), asked)
    }

    @Test fun aSpineThatCannotBeReadGivesWayToTheNext() {
        fun unreadable(): String? = null
        val made = requireNotNull(resolveSpine(own = ::unreadable, printed = ::unreadable, made = { "drawing" }))
        assertEquals(SpineSource.Made, made.source)
        assertEquals("drawing", made.image)
        assertNull(resolveSpine(own = ::unreadable, printed = ::unreadable, made = ::unreadable))
    }

    @Test fun eachCaseHasTheBaseOfItsRealOnes() {
        for (console in listOf(Console.GAMECUBE, Console.PS2, Console.PSP)) {
            assertEquals(console.name, SpineBase.Black, spineBase(shelfModel(console)))
        }
        for (console in listOf(Console.WII, Console.DS, Console.THREE_DS)) {
            assertEquals(console.name, SpineBase.White, spineBase(shelfModel(console)))
        }
        for (console in Console.entries.filter(::isCardboardCase) + Console.SWITCH) {
            assertEquals(console.name, SpineBase.Cover, spineBase(shelfModel(console)))
        }
    }

    @Test fun theBaseTakesTheCoversColourOnlyWhereTheRealCaseDoes() {
        val blue = 0x3F7FD0
        val red = 0xD03F3F
        assertEquals(spineInks(SpineBase.Black, blue).paper, spineInks(SpineBase.Black, red).paper)
        assertEquals(spineInks(SpineBase.White, blue).paper, spineInks(SpineBase.White, null).paper)
        assertEquals(0xFF3F7FD0.toInt(), spineInks(SpineBase.Cover, blue).paper)
        assertEquals(0xFF3F7FD0.toInt(), spineInks(SpineBase.Black, blue).band)
        assertNotEquals(spineInks(SpineBase.Cover, blue).paper, spineInks(SpineBase.Cover, blue).band)
    }

    @Test fun titleAndNameStayLegibleOnEveryBaseAndCover() {
        val steps = 0..255 step 51
        val tones = listOf<Int?>(null) + steps.flatMap { r -> steps.flatMap { g -> steps.map { b -> (r shl 16) or (g shl 8) or b } } }
        for (base in SpineBase.entries) for (tone in tones) {
            val inks = spineInks(base, tone)
            assertTrue("$base $tone", contrast(inks.title, inks.paper) >= 4.5f)
            assertTrue("$base $tone", contrast(inks.label, inks.band) >= 4.5f)
        }
    }

    @Test fun aLongTitleShrinksThenIsCut() {
        val short = fitSpineText("Lantern Tide", 40f, 23f, 800f, measure)
        assertEquals(SpineText("Lantern Tide", 40f), short)

        val long = "Lantern Tide: The Copper Orchard"
        val shrunk = fitSpineText(long, 40f, 23f, 800f, measure)
        assertEquals(long, shrunk.text)
        assertTrue(shrunk.size < 40f && shrunk.size >= 23f)
        assertTrue(measure(shrunk.text, shrunk.size) <= 800f)

        val cut = fitSpineText("$long and the Seven Glass Tides of Varn", 40f, 23f, 800f, measure)
        assertEquals(23f, cut.size)
        assertTrue(cut.text.endsWith("…") && long.startsWith(cut.text.dropLast(1).take(20)))
        assertFalse(cut.text.dropLast(1).endsWith(" "))
        assertTrue(measure(cut.text, cut.size) <= 800f)
        assertTrue(measure(cut.text + "x", cut.size) > 800f)
    }

    @Test fun everyConsolesNameAndALongTitleFitItsSpine() {
        val title = "The Clockmaker of Varn and the Seven Glass Tides: Complete Edition"
        for (console in Console.entries) {
            val name = console.label.uppercase()
            val width = spineWidth(shelfModel(console), 1024)
            val layout = spineLayout(width, 1024, name, title, measure)
            assertEquals(console.name, name, layout.label.text)
            assertTrue(console.name, measure(name, layout.label.size) <= if (layout.across) width.toFloat() else layout.band)
            assertTrue(console.name, layout.band < 1024 / 4f)
            assertTrue(console.name, layout.title.text.length > 12)
            assertTrue(console.name, layout.titleStart > layout.band)
            assertTrue(console.name, layout.titleStart + measure(layout.title.text, layout.title.size) < 1024f)
        }
        assertFalse(spineLayout(spineWidth("gamecube", 1024), 1024, "GAMECUBE", title, measure).across)
        assertTrue(spineLayout(spineWidth("snes", 1024), 1024, "SUPER NINTENDO", title, measure).across)
    }

    @Test fun aShortTitleIsSetAsLargeAsItsSpineIsBroad() {
        fun set(console: Console) = spineLayout(spineWidth(shelfModel(console), 1024), 1024, console.label.uppercase(), "Lantern Tide", measure)
        for (console in Console.entries) {
            val layout = set(console)
            assertEquals(console.name, "Lantern Tide", layout.title.text)
            // A line of the app's font stands 1.2 times its size high.
            assertTrue(console.name, layout.title.size * 1.2f < spineWidth(shelfModel(console), 1024))
            assertTrue(console.name, layout.label.size <= layout.title.size)
        }
        assertTrue(set(Console.SNES).title.size > set(Console.GAMECUBE).title.size)
        assertTrue(set(Console.GAMECUBE).title.size > set(Console.SWITCH).title.size)
    }

    @Test fun aMadeSpineIsMadeAgainForAnotherNameCoverOrBoxAndNothingElse() {
        fun key(model: String = "gamecube", title: String = "Lantern Tide", tone: Int? = 0xFF3F7FD0.toInt(), height: Int = 1024) =
            SpineDesign(model, "GAMECUBE", title, tone, height).key
        assertEquals(key(), key())
        assertEquals(key(), key(tone = 0x3F7FD0))
        // The same on every launch: a hash that moved would make each spine again.
        assertEquals("4916961b21b0bc06a446ae5c4cd13a7ea74355a20bfcb3fa44ed1015fdb31780", key(tone = null))
        assertNotEquals(key(), key(title = "Lantern Tides"))
        assertNotEquals(key(), key(tone = 0xFFD03F3F.toInt()))
        assertNotEquals(key(), key(tone = null))
        assertNotEquals(key(), key(model = "wii"))
        assertNotEquals(key(), key(height = 512))
    }

    @Test fun aMadeSpineHasTheShapeOfAScannedOne() {
        for (console in Console.entries) {
            val model = shelfModel(console)
            val design = SpineDesign(model, console.label, "Lantern Tide", null, 1024)
            assertEquals(console.name, spineWidth(model, 1024), design.width)
            assertTrue(console.name, spineShaped(design.width, design.height))
        }
        assertTrue(spineShaped(1000, 72))
        assertFalse(spineShaped(600, 1000))
    }

    @Test fun aPictureOfAnyShapeIsCutToTheSpineAndAScanKeepsItsLength() {
        for ((width, height) in listOf(4000 to 3000, 3000 to 4000, 800 to 800, 40 to 600, 600 to 40)) {
            val fit = spineFit(width, height, 72, 1024, cover = true)
            assertEquals(width > height, fit.turned)
            val across = minOf(width, height) * fit.scale
            val along = maxOf(width, height) * fit.scale
            assertTrue("$width x $height", across > 71.99f && along > 1023.99f)
            assertTrue("$width x $height", abs(across - 72f) < 0.01f || abs(along - 1024f) < 0.01f)
        }
        val scan = spineFit(2000, 150, 72, 1024, cover = false)
        assertTrue(scan.turned)
        assertEquals(1024f, 2000 * scan.scale, 0.01f)
    }

    @Test fun aGroupKeepsItsSpineWhicheverDumpStandsForIt() {
        val europe = "ADAP"
        val america = "ADAE"
        val stored = groupArtworkKeys(europe, listOf(america, europe)).associate { ArtworkStore.SPINE_PREFIX + it to "file:///art/spine" }
        assertEquals(listOf(america, europe), groupArtworkKeys(america, listOf(america, europe)))
        assertEquals("file:///art/spine", chosenSpine(groupArtworkKeys(america, listOf(america, europe)), stored::get))
        assertEquals("file:///art/spine", chosenSpine(groupArtworkKeys(america, emptyList()), stored::get))

        val before = mapOf(ArtworkStore.SPINE_PREFIX + europe to "file:///art/older")
        assertNull(chosenSpine(groupArtworkKeys(america, emptyList()), before::get))
        assertEquals("file:///art/older", chosenSpine(groupArtworkKeys(america, listOf(america, europe)), before::get))
    }
}
