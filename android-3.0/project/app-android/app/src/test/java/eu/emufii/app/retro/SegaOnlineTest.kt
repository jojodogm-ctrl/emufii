package eu.emufii.app.retro

import android.view.KeyEvent
import eu.emufii.app.compat.CompatDb
import eu.emufii.app.compat.CompatRating
import eu.emufii.app.library.Console
import eu.emufii.app.network.Member
import eu.emufii.app.ui.screens.library.emufiiOnlineRating
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SegaOnlineTest {
    @get:Rule val cache = TemporaryFolder()

    @Test fun onlyKnownTwoControllerCartridgesGetTheBadge() {
        val db = CompatDb.EMPTY.withMultiplayerCartridges(
            File("src/main/assets/retro-multiplayer.json").readText()
        ).updatedBy(CompatDb.EMPTY)
        fun badge(console: Console, code: String?) =
            emufiiOnlineRating(console, null, hasDsProfile = false, db = db, productCode = code)

        assertEquals(CompatRating.PERFECT, badge(Console.MASTER_SYSTEM, "SMS-A55D89F3")) // Double Dragon
        assertEquals(CompatRating.PERFECT, badge(Console.MASTER_SYSTEM, "SMS-73705C02")) // Wonder Boy
        assertEquals(CompatRating.PERFECT, badge(Console.MEGA_DRIVE, "MD-E01FA526")) // Streets of Rage 2
        assertEquals(CompatRating.PERFECT, badge(Console.MEGA_DRIVE, "MD-24AB4C3A")) // Sonic 2
        assertNull(badge(Console.MASTER_SYSTEM, "SMS-5B3B922C")) // Sonic 2
        assertNull(badge(Console.MEGA_DRIVE, "MD-F9394E97")) // Sonic
        assertNull(badge(Console.MASTER_SYSTEM, "MD-24AB4C3A"))
        assertNull(badge(Console.MEGA_DRIVE, "MD-00000000"))
        assertNull(badge(Console.MASTER_SYSTEM, null))
    }

    @Test fun bothPeersRequireExactlyTwoPlayersForSega() {
        val members = (1..4).map { Member("p$it", "Player $it", 0, host = it == 1) }
        for (console in listOf(Console.MASTER_SYSTEM, Console.MEGA_DRIVE)) {
            assertEquals(console, Console.forFolder(console.wireName))
            assertEquals(2, RetroSeats.maxPlayers(console))
            assertNull(RetroSeats.of(console, members.take(1), "p1", true))
            assertEquals(RetroSeats(1, 2), RetroSeats.of(console, members.take(2), "p1", true))
            assertEquals(RetroSeats(2, 2), RetroSeats.of(console, members.take(2), "p2", false))
            assertNull(RetroSeats.of(console, members.take(2), "p3", false))
            assertNull(RetroSeats.of(console, members.take(3), "p1", true))
            assertNull(RetroSeats.of(console, members.take(3), "p2", false))
        }
        for (console in listOf(Console.NES, Console.SNES, Console.N64)) {
            assertEquals(RetroSeats(4, 4), RetroSeats.of(console, members, "p4", false))
        }
    }

    @Test fun bothPortsUseTheSameControllerLayout() {
        val sms = requireNotNull(RetroSystem.of(Console.MASTER_SYSTEM))
        val md = requireNotNull(RetroSystem.of(Console.MEGA_DRIVE))
        assertEquals(8, sms.bitOf(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(11, sms.bitOf(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(3, md.bitOf(KeyEvent.KEYCODE_BUTTON_START))
        for (system in listOf(sms, md)) {
            assertTrue("blastem_io_1=gamepad6.1" in system.options(2))
            assertTrue("blastem_io_2=gamepad6.2" in system.options(2))
        }
    }

    @Test fun zippedInterleavedAndRawCartridgesShareOneIdentity() {
        val raw = ByteArray(32768) { (it * 7 + it / 16384).toByte() }
        val smd = ByteArray(raw.size + 512)
        smd[0] = 2
        smd[1] = 3
        smd[8] = 0xaa.toByte()
        smd[9] = 0xbb.toByte()
        for (start in raw.indices step 16384) {
            for (i in 0 until 8192) {
                smd[512 + start + i] = raw[start + 2 * i + 1]
                smd[512 + start + 8192 + i] = raw[start + 2 * i]
            }
        }
        val archive = ByteArrayOutputStream()
        ZipOutputStream(archive).use {
            it.putNextEntry(ZipEntry("README.md"))
            it.write(1)
            it.putNextEntry(ZipEntry("folder/game.smd"))
            it.write(smd)
        }
        fun read(data: ByteArray, name: String) =
            SegaCartridge.read(data.inputStream(), Console.MEGA_DRIVE, name, cache.root)

        assertArrayEquals(raw, read(raw, "renamed.bin"))
        assertArrayEquals(raw, read(smd, "game.smd"))
        assertArrayEquals(raw, read(archive.toByteArray(), "game.ZIP"))
        assertTrue(cache.root.listFiles()!!.isEmpty())
        assertNull(read(smd.copyOf(smd.size - 1), "truncated.smd"))
        smd[2] = 0x40
        assertNull(read(smd, "split.smd"))
    }

    @Test fun smsCopierHeaderRequiresACartridgeSignature() {
        val raw = ByteArray(32768)
        fun read(bytes: ByteArray) =
            SegaCartridge.read(bytes.inputStream(), Console.MASTER_SYSTEM, "game.sms", cache.root)
        assertArrayEquals(ByteArray(512) + raw, read(ByteArray(512) + raw))
        "TMR SEGA".toByteArray().copyInto(raw, 0x7ff0)
        assertArrayEquals(raw, read(raw))
        assertArrayEquals(raw, read(ByteArray(512) + raw))
    }
}
