package eu.emufii.app.network

internal class AzaharGuestMembership {
    private var session: Pair<String, String>? = null
    private var handle: String? = null
    private var token: String? = null
    private var leaving = false

    fun join(code: String, id: String) {
        val owner = code to id
        if (session != owner) {
            session = owner
            handle = null
            token = null
        }
        leaving = false
    }

    fun active(code: String, id: String): Boolean = session == (code to id) && !leaving

    fun heartbeat(beat: Heartbeat) {
        if (beat.memberHandle != handle) token = null
        handle = beat.memberHandle
        if (handle != null && beat.memberToken != null) token = beat.memberToken
    }

    fun leave(code: String, id: String): String? {
        if (session != (code to id)) return null
        leaving = true
        return token
    }

    fun clear(code: String, id: String) {
        if (session != (code to id)) return
        session = null
        handle = null
        token = null
        leaving = false
    }
}
