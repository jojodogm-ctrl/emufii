package eu.emufii.app.retro

import eu.emufii.app.compat.CompatDb
import eu.emufii.app.library.Console
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class LinkRoomTest {
    private val db = CompatDb.EMPTY.withMultiplayerCartridges(
        """{"games":[
            {"keys":["GB-00000001","GB-00000002"],"name":"One","link":{"save":"RBY","fr":["GB-00000002"]}},
            {"keys":["GB-00000003"],"name":"Two","link":{"save":"RBY"}},
            {"keys":["GBA-00000001"],"name":"Three","link":{"save":"RS"}},
            {"keys":["GBA-00000002"],"name":"Four","link":{"save":"FRLG","wireless":true}},
            {"keys":["GBA-00000003"],"name":"Five","link":{"single":true}},
            {"keys":["GBA-00000004"],"name":"Six","link":{"save":"EMERALD","wireless":true}},
            {"keys":["GBA-00000005"],"name":"Seven"}
        ]}"""
    )

    @Test fun onlyMatchingGenerationsAndLanguagesCanTrade() {
        val first = requireNotNull(db.linkGame(Console.GB, "GB-00000001"))
        val other = requireNotNull(db.linkGame(Console.GB, "GB-00000003"))
        val french = requireNotNull(db.linkGame(Console.GB, "GB-00000002"))
        val ruby = requireNotNull(db.linkGame(Console.GBA, "GBA-00000001"))
        val choices = LinkRoom.choices(first, listOf(first, other, other, french, ruby))
        assertEquals(listOf(first, other), choices.map { it.guest })
        for (room in choices) {
            assertEquals(LinkMode.TRADE, room.mode)
            assertEquals(room.id, LinkRoom.read(room.id, Console.GB, db)?.id)
        }
        assertNull(LinkRoom.read("GL2:T:GB-00000001:GB-00000002", Console.GB, db))
        assertNull(LinkRoom.read("GL2:T:GB-00000001:GB-00000003", Console.GBA, db))
        assertNull(LinkRoom.read("GL2:R:GB-00000001:GB-00000003", Console.GB, db))
    }

    @Test fun aWirelessTradeRequiresTwoAdaptersAndANewGameRequiresTheSameCartridge() {
        fun read(code: String) = LinkRoom.read("GL2:$code", Console.GBA, db)
        assertEquals(LinkMode.WIRELESS_TRADE, read("R:GBA-00000002:GBA-00000004")?.mode)
        assertEquals(LinkMode.WIRELESS, read("W:GBA-00000002:GBA-00000002")?.mode)
        assertEquals(LinkMode.TRADE, read("T:GBA-00000001:GBA-00000004")?.mode)
        assertNull(read("R:GBA-00000001:GBA-00000004"))
        assertNull(read("W:GBA-00000002:GBA-00000004"))
        assertNull(read("R:GBA-00000002:GBA-00000005"))
        assertNull(read("W:GBA-00000005:GBA-00000005"))
    }

    @Test fun singlePakRequiresTheSameLocalCartridgeAtBothSeats() {
        val single = requireNotNull(LinkRoom.read("GL2:S:GBA-00000003:GBA-00000003", Console.GBA, db))
        assertEquals(single.host, single.guest)
        assertEquals(LinkMode.SINGLE, single.mode)
        for (id in listOf("GL2:S:GBA-00000005:GBA-00000005", "GL2:S:GBA-00000003:-",
            "GL2:S:GBA-00000003:GBA-00000005", "GL2:S:GBA-00000001:GBA-00000001",
            "GL2:S:GBA-00000001:-", "GL2:S:GBA-00000003:", "GL2:S:GBA-00000003:-:extra",
            "GL2:T:GBA-00000002:-", "GL3:S:GBA-00000003:-", "GBA-00000003", null)) {
            assertNull(LinkRoom.read(id, Console.GBA, db))
        }
    }

    @Test fun anInvalidBiosCannotStartTheSecondGba() {
        for (n in listOf(0, 16383, 16384, 16385)) {
            assertTrue(runCatching { LinkFirmware.read(ByteArray(n).inputStream()) }.isFailure)
        }
    }

    @Test fun hostedGamesStayWithinTheRoomAddresses() {
        val net = LinkSubnet("10.67.22.128/28")
        for (ip in listOf("10.67.22.129", "10.67.22.142")) assertTrue(net.allows(net.local(ip)))
        for (ip in listOf("10.67.22.128", "10.67.22.143", "10.67.22.144", "10.67.21.129", "127.0.0.1", "::1")) {
            assertFalse(net.allows(InetAddress.getByName(ip)))
            assertTrue(runCatching { net.local(ip) }.isFailure)
        }
        for (prefix in listOf("10.67.22.129/28", "10.66.22.0/24", "10.67.22.0/23", "10.67.22.0/32")) {
            assertTrue(runCatching { LinkSubnet(prefix) }.isFailure)
        }
    }
}
