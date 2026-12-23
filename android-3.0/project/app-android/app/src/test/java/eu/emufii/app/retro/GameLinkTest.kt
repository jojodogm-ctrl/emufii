package eu.emufii.app.retro

import android.view.KeyEvent
import com.mpds.online.NativeBridge.Keys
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

    @Test fun onlyCartridgesWithAPlayableLinkModeGetTheBadge() {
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
        assertEquals(CompatRating.PERFECT, badge(Console.GB, "GB-337FCE11"))
        assertEquals(CompatRating.PERFECT, badge(Console.GBC, "GBC-878B2AA7"))
        assertEquals(CompatRating.PERFECT, badge(Console.GBA, "GBA-DD88761C"))
        assertNull(badge(Console.GBA, "GBA-500CA178"))
        assertNull(badge(Console.GBA, "GBA-0DD2F94D"))
        for (console in systems) {
            assertNull(badge(console, null))
            assertNull(badge(console, console.shortLabel + "-00000000"))
        }
    }

    @Test fun publishedEditionsKeepTheirSaveFormatsAndPartnerLanguages() {
        val db = CompatDb.EMPTY.withMultiplayerCartridges(
            File("src/main/assets/retro-multiplayer.json").readText()
        ).updatedBy(CompatDb.EMPTY)
        fun edition(console: Console, format: LinkSave, en: String, fr: String, radio: Boolean = false) {
            for ((revision, french) in listOf(en to false, fr to true)) {
                val id = "${console.shortLabel}-$revision"
                val game = requireNotNull(db.linkGame(console, id))
                assertEquals(format, game.save)
                assertEquals(french, game.french)
                assertEquals(radio, game.wireless)
                assertNull(LinkRoom.read("GL2:S:$id:$id", console, db))
                assertEquals(LinkMode.TRADE, LinkRoom.read("GL2:T:$id:$id", console, db)?.mode)
            }
        }
        edition(Console.GB, LinkSave.RBY, "9F7FDD53", "337FCE11")
        edition(Console.GB, LinkSave.RBY, "D6DA8A1A", "50E2FC1D")
        edition(Console.GB, LinkSave.RBY, "7D527D62", "D03426E9")
        edition(Console.GBC, LinkSave.GS, "6BDE3C3E", "37A70702")
        edition(Console.GBC, LinkSave.GS, "8AD48636", "E0C216EA")
        edition(Console.GBC, LinkSave.CRYSTAL, "EE6F5188", "878B2AA7")
        edition(Console.GBA, LinkSave.RS, "F0815EE7", "690FD310")
        edition(Console.GBA, LinkSave.RS, "554DEDC4", "3581A05F")
        edition(Console.GBA, LinkSave.EMERALD, "1F1C08FB", "A3FDCCB1", true)
        edition(Console.GBA, LinkSave.FRLG, "DD88761C", "5DC668F6", true)
        edition(Console.GBA, LinkSave.FRLG, "D69C96CC", "BA3285E3", true)
        assertNull(LinkRoom.read("GL2:T:GB-9F7FDD53:GB-50E2FC1D", Console.GB, db))
        assertNull(LinkRoom.read("GL2:R:GBA-F0815EE7:GBA-1F1C08FB", Console.GBA, db))
        assertEquals(LinkMode.WIRELESS_TRADE,
            LinkRoom.read("GL2:R:GBA-5DC668F6:GBA-BA3285E3", Console.GBA, db)?.mode)
        assertEquals(LinkMode.TRADE, LinkRoom.read("GL2:T:GBC-37A70702:GBC-878B2AA7", Console.GBC, db)?.mode)
    }

    @Test fun singlePakAndWirelessUseDedicatedModes() {
        val db = CompatDb.EMPTY.withMultiplayerCartridges(File("src/main/assets/retro-multiplayer.json").readText())
        fun mode(id: String) = LinkRoom.read("GL2:$id", Console.GBA, db)?.mode
        val singlePak = listOf(
            "ED316E37", "63F70FD8", "7EFEE7F7", "49DDA5E6",
            "1E4C6D6A", "FCFEF343", "40A48276", "A44BA79F", "E718D850",
            "BD5E9798", "781AAB58", "DBDC71E3", "B6C9F401",
        )
        for (id in singlePak) {
            assertEquals(LinkMode.SINGLE, mode("S:GBA-$id:GBA-$id"))
            assertNull(mode("S:GBA-$id:-"))
        }
        assertNull(mode("S:GBA-ED316E37:GBA-20025842"))
        assertEquals(LinkMode.WIRELESS, mode("W:GBA-0E12C3AD:GBA-0E12C3AD"))
        assertNull(mode("S:GBA-0E12C3AD:GBA-0E12C3AD"))
        assertNull(mode("W:GBA-ED316E37:GBA-ED316E37"))
        assertNull(mode("T:GBA-0E12C3AD:GBA-0E12C3AD"))
    }

    @Test fun singlePakOnlyGamesNeedALocalCopyButCannotStartInMultiPak() {
        val db = CompatDb.EMPTY.withMultiplayerCartridges(File("src/main/assets/retro-multiplayer.json").readText())
        val chess = "GBA-B6C9F401"
        val kart = "GBA-ED316E37"
        fun guest(code: String) = LinkRoom.guestId(code, Console.GBA, db)
        assertTrue(db.isMultiplayerCartridge(Console.GBA, chess))
        assertFalse(requireNotNull(db.linkGame(Console.GBA, chess)).multiPak)
        assertFalse(db.supportsStandardLink(Console.GBA, chess))
        assertNull(guest(chess))
        assertNull(guest("GL2:S:$chess:$kart"))
        assertEquals(chess, guest("GL2:S:$chess:$chess"))
        assertEquals(kart, guest(kart))
        assertEquals(kart, guest("GL2:S:$kart:$kart"))
        assertEquals("GBA-20025842", guest("GBA-20025842"))
        assertNull(guest("GBA-00000000"))
        assertEquals("GBA-BA3285E3", guest("GL2:T:GBA-5DC668F6:GBA-BA3285E3"))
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

    @Test fun touchControlsUseTheSamePadBitsAsTheGameBoyControllers() {
        val keys = listOf(Keys.A, Keys.B, Keys.SELECT, Keys.START, Keys.UP, Keys.DOWN, Keys.LEFT, Keys.RIGHT)
        val masks = listOf(256, 1, 4, 8, 16, 32, 64, 128)
        for (console in systems) {
            val system = requireNotNull(RetroSystem.of(console))
            assertEquals(masks, keys.map(system::touchMask))
            assertEquals(if (console == Console.GBA) 1024 else 0, system.touchMask(Keys.L))
            assertEquals(if (console == Console.GBA) 2048 else 0, system.touchMask(Keys.R))
            assertEquals(0, system.touchMask(Keys.X) or system.touchMask(Keys.Y))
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
