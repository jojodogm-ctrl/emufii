package eu.emufii.dsnemul

internal class SilverTransition(private val seat: Int, private val send: (ByteArray) -> Unit) {
    private data class Offer(val id: Int, val frame: Int, val delay: Int)

    var delay = 4
        private set
    var revision = 0
        private set
    private var last: Offer? = null
    private var pending: Offer? = null
    private var committed = false
    private var next = 0L
    val retryAt get() = if (pending != null && !committed) next else Long.MAX_VALUE

    private fun respond(type: Int, offer: Offer) {
        send(SilverPacket.message(seat, type, offer.delay, offer.id, offer.frame).array())
    }

    fun receive(type: Int, id: Int, at: Int, target: Int, frame: Int, now: Long) {
        val offer = Offer(id, at, target)
        if (id <= (last?.id ?: 0)) {
            if (offer == last) respond(SilverPacket.APPLIED, offer)
            return
        }
        val current = pending
        if (current != null && current != offer) return
        when (type) {
            SilverPacket.PROPOSE -> {
                if (frame >= at || committed) return
                pending = offer
                next = now + RETRY
                respond(SilverPacket.PREPARED, offer)
            }
            SilverPacket.CANCEL -> {
                if (committed) return
                pending = null
                last = offer
                respond(SilverPacket.APPLIED, offer)
            }
            SilverPacket.COMMIT -> if (current == offer) committed = true
        }
    }

    fun tick(now: Long) {
        val offer = pending ?: return
        if (!committed && now >= next) {
            respond(SilverPacket.PREPARED, offer)
            next = now + RETRY
        }
    }

    fun open(frame: Int): Boolean {
        val offer = pending ?: return true
        if (frame < offer.frame) return true
        check(frame == offer.frame)
        if (!committed) return false
        revision = offer.id
        delay = offer.delay
        pending = null
        committed = false
        last = offer
        respond(SilverPacket.APPLIED, offer)
        return true
    }

    private companion object {
        const val RETRY = 75_000_000L
    }
}
