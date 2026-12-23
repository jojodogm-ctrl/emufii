package eu.emufii.app.retro

import eu.emufii.app.library.Console
import eu.emufii.app.network.Member
import java.security.MessageDigest

internal fun classicRoomPath(code: String, seats: Int, romDigest: String): String {
    val room = MessageDigest.getInstance("SHA-256").digest(code.uppercase().toByteArray())
    return "rooms/${room.joinToString("") { "%02x".format(it.toInt() and 255) }}/$seats/$romDigest"
}

/** Seat 1 is the host, then guests in the coordinator's join order, which every member reads alike. */
data class RetroSeats(val seat: Int, val seats: Int) {
    companion object {
        const val MAX = 4

        fun maxPlayers(console: Console?): Int = if (console?.twoPlayerRoom == true) 2 else MAX

        fun of(console: Console, members: List<Member>, myHandle: String?, isHost: Boolean): RetroSeats? {
            val guests = members.filterNot { it.host }
            val seats = guests.size + 1
            if (seats !in 2..maxPlayers(console)) return null
            if (console.twoPlayerRoom && members.size != seats) return null
            if (isHost) return RetroSeats(1, seats)
            val index = guests.indexOfFirst { it.id == myHandle }
            return if (index < 0) null else RetroSeats(index + 2, seats)
        }
    }
}
