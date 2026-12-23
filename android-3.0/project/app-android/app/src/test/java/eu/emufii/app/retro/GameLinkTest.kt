package eu.emufii.app.retro

import android.view.KeyEvent
import eu.emufii.app.compat.CompatDb
import eu.emufii.app.compat.CompatRating
import eu.emufii.app.library.Console
import eu.emufii.app.library.DumpGroups
import eu.emufii.app.library.EmulatorChoices
import eu.emufii.app.library.EmulatorVariant
import eu.emufii.app.library.HostCopy
import eu.emufii.app.library.JoinCopy
import eu.emufii.app.library.libraryProductCode
import eu.emufii.app.network.Member
import eu.emufii.app.ui.screens.library.emufiiOnlineRating
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GameLinkTest {
    @get:Rule val cache = TemporaryFolder()
    private val systems = listOf(Console.GB, Console.GBC, Console.GBA)

    @Test fun onlyCartridgesWithAPlayableCableModeGetTheBadge() {
        val db = CompatDb.EMPTY.withMultiplayerCartridges(
            File("src/main/assets/retro-multiplayer.json").readText()
        ).updatedBy(CompatDb.EMPTY)
        fun badge(console: Console, code: String?) =
            emufiiOnlineRating(console, null, hasDsProfile = false, db = db, productCode = code)

        assertEquals(CompatRating.PERFECT, badge(Console.GB, "GB-46DF91AD"))
        assertEquals(CompatRating.PERFECT, badge(Console.GB, "GB-717FF9F7"))
        assertEquals(CompatRating.PERFECT, badge(Console.GB, "GB-8583B38C"))
        assertEquals(CompatRating.PERFECT, badge(Console.GBC, "GBC-8583B38C"))
        assertEquals(CompatRating.PERFECT, badge(Console.GBC, "GBC-69989152"))
        assertEquals(CompatRating.PERFECT, badge(Console.GBC, "GBC-8206B1CE"))
        assertEquals(CompatRating.PERFECT, badge(Console.GBA, "GBA-20025842"))
        assertEquals(CompatRating.PERFECT, badge(Console.GBA, "GBA-0E12C3AD"))
        assertEquals(CompatRating.PERFECT, badge(Console.GBA, "GBA-ED316E37"))
        assertEquals(CompatRating.PERFECT, badge(Console.GBA, "GBA-639E9D3B"))
        assertNull(db.ratingFor(listOf("GBA-20025842")))
        assertNull(badge(Console.GB, "GB-90776841"))
        assertNull(badge(Console.GB, "GBC-69989152"))
        assertNull(badge(Console.GBC, "GBC-878B2AA7"))
        assertNull(badge(Console.GBA, "GBA-DD88761C"))
        assertNull(badge(Console.GBA, "GBA-500CA178"))
        assertNull(badge(Console.GBA, "GBA-0DD2F94D"))
        for (console in systems) {
            assertNull(badge(console, null))
            assertNull(badge(console, console.shortLabel + "-00000000"))
        }
    }

    @Test fun aLinkRoomHasTwoSeatsAndSeparateInputs() {
        val members = (1..3).map { Member("p$it", "Player $it", 0, host = it == 1) }
        for (console in systems) {
            assertEquals(console, Console.forFolder(console.wireName))
            assertEquals(2, RetroSeats.maxPlayers(console))
            assertNull(RetroSeats.of(console, members.take(1), "p1", true))
            assertEquals(RetroSeats(1, 2), RetroSeats.of(console, members.take(2), "p1", true))
            assertEquals(RetroSeats(2, 2), RetroSeats.of(console, members.take(2), "p2", false))
            assertNull(RetroSeats.of(console, members.take(2), "p3", false))
            assertNull(RetroSeats.of(console, members, "p1", true))
            val system = requireNotNull(RetroSystem.of(console))
            assertEquals(console.wireName, system.inputMap)
            assertEquals(8, system.bitOf(KeyEvent.KEYCODE_BUTTON_A))
            assertEquals(0, system.bitOf(KeyEvent.KEYCODE_BUTTON_B))
            assertEquals(3, system.bitOf(KeyEvent.KEYCODE_BUTTON_START))
            assertEquals(2, system.bitOf(KeyEvent.KEYCODE_BUTTON_SELECT))
            assertEquals(if (console == Console.GBA) 10 else -1, system.bitOf(KeyEvent.KEYCODE_BUTTON_L1))
            assertEquals(if (console == Console.GBA) 11 else -1, system.bitOf(KeyEvent.KEYCODE_BUTTON_R1))
        }
    }

    @Test fun addingAnOnlineIdLeavesExistingLibraryKeysAndDuplicatesAlone() {
        for (console in systems) {
            val id = RetroSystem.productCode(console, 0x12345678L)
            assertNull(console.libraryProductCode(id))
            assertNull(DumpGroups.key(console, id, null, false))
        }
        assertEquals("NES-12345678", Console.NES.libraryProductCode("NES-12345678"))
        assertEquals("NES:NES-12345678", DumpGroups.key(Console.NES, "NES-12345678", null, false))
    }

    @Test fun soloLaunchAndOverridesKeepUsingExternalEmulators() {
        val link = EmulatorVariant("emufii", "Emufii", null, 2L, online = true)
        val solo = EmulatorVariant("external", "External", null, 1L)
        for (console in systems) {
            val choices = EmulatorChoices(console, listOf(link, solo), link.key, null)
            assertEquals(listOf(solo), choices.soloVariants)
            assertEquals(solo, choices.soloFor(link.key))
            assertEquals(link, choices.multiplayer)
            assertNull(EmulatorChoices(console, listOf(link), null, null).solo)
        }
        assertFalse(Console.NES.usesGameLink)
        assertEquals(link, EmulatorChoices(Console.NES, listOf(link), null, null).solo)
    }

    @Test fun aMatchingTitleNeverSubstitutesForTheHostsRevision() {
        val local = "GBA-20025842"
        fun candidates(requested: String?, asked: Boolean) = JoinCopy.candidates(
            listOf(local), HostCopy(requested, "Mario Kart", console = Console.GBA),
            isAsked = { asked }, console = { Console.GBA }, matchesId = { rom, id -> rom == id },
            family = { null }, group = { null }, matchesTitle = { _, _ -> true }, chosen = { true },
        )
        for (asked in listOf(true, false)) {
            assertTrue(candidates(null, asked).isEmpty())
            assertTrue(candidates("GBA-ED316E37", asked).isEmpty())
            assertEquals(listOf(local), candidates(local, asked))
        }
    }

    @Test fun theScannedBytesAreTheBytesLoadedFromRawZipAndSevenZip() {
        val raw = ByteArray(131072) { (it * 17 + it / 1024).toByte() }
        val scratch = cache.newFolder()
        val image = cache.newFile().apply { writeBytes(raw) }
        for (system in systems) {
            val entry = "rom/game." + system.extensions.first().uppercase()
            val zip = ByteArrayOutputStream().also { bytes ->
                ZipOutputStream(bytes).use {
                    it.putNextEntry(ZipEntry("README.txt"))
                    it.write(1)
                    it.putNextEntry(ZipEntry(entry))
                    it.write(raw)
                }
            }
            val seven = cache.newFile()
            SevenZOutputFile(seven).use {
                it.putArchiveEntry(it.createArchiveEntry(image, entry))
                it.write(raw)
                it.closeArchiveEntry()
            }
            val expected = RetroSystem.productCode(system, raw)
            for ((name, bytes) in listOf("renamed" to raw, "folder.ZIP" to zip.toByteArray(), "cart.7z" to seven.readBytes())) {
                val staged = ByteArrayOutputStream()
                assertEquals(expected, LinkCartridge.read(bytes.inputStream(), system, name, scratch))
                assertEquals(expected, LinkCartridge.read(bytes.inputStream(), system, name, scratch, staged))
                assertArrayEquals(raw, staged.toByteArray())
                assertTrue(scratch.listFiles()!!.isEmpty())
            }
        }
    }

    @Test fun invalidImagesDoNotLeaveFilesOrReturnAnIdentity() {
        val tiny = ByteArray(64)
        for (system in systems) {
            assertNull(LinkCartridge.read(tiny.inputStream(), system, "tiny", cache.root))
            assertNull(LinkCartridge.read(tiny.inputStream(), system, "bad.zip", cache.root))
        }
        val oversized = ByteArray(8 * 1024 * 1024 + 1)
        assertNull(LinkCartridge.read(oversized.inputStream(), Console.GB, "large.gb", cache.root))
        assertTrue(cache.root.listFiles()!!.isEmpty())
    }
}
