package eu.emufii.app.nativeds

import eu.emufii.app.network.ClientAuth
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.profile.Profile
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.io.ByteArrayOutputStream

data class NativeDsiLink(val code: String, val deviceId: String, val expiresAt: Long)

/** The profile key is sent only in a signed HTTPS approval, never in the QR. */
internal class NativeDsiLinkClient {
    // The native DSi coordinator is the TEST one (coop), whatever coordinator this build talks to.
    private val origin = URI(eu.emufii.app.nativeds.edition.NativeEditionSession.NATIVE_DSI_TEST_ORIGIN)

    fun inspect(code: String): NativeDsiLink {
        require(code.matches(Regex("[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}")))
        val reply = request("/native-dsi/link?code=$code")
        require(reply.opt("protocol") == "emufii-native-link-v1" && reply.opt("userCode") == code)
        val device = reply.opt("deviceId") as? String ?: error("Réponse DSi invalide")
        val expiry = (reply.opt("expiresAt") as? Number)?.toLong() ?: error("Date DSi invalide")
        require(device.matches(Regex("[a-f0-9]{32}")) && expiry > ClientAuth.nowSeconds())
        return NativeDsiLink(code, device, expiry)
    }

    fun approve(link: NativeDsiLink, profile: Profile, ownerKey: String) {
        require(profile.isNamed && ownerKey.matches(Regex("[a-f0-9]{64}")))
        require(link.expiresAt > ClientAuth.nowSeconds())
        val body = JSONObject().put("userCode", link.code).put("deviceId", link.deviceId)
            .put("id", profile.id).put("key", ownerKey).put("name", profile.name).toString()
        val reply = request("/native-dsi/device/approve", body)
        require(reply.opt("approved") == true && reply.opt("deviceId") == link.deviceId)
    }

    private fun request(path: String, body: String? = null, retryClock: Boolean = true): JSONObject {
        val url = origin.resolve(path).toURL()
        val connection = url.openConnection() as HttpURLConnection
        val method = if (body == null) "GET" else "POST"
        val sentAt = System.currentTimeMillis()
        try {
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                val signature = ClientAuth.sign(method, URI(url.toString()).path, body)
                    ?: error("Cette version d’Emufii ne peut pas confirmer l’association")
                connection.setRequestProperty(ClientAuth.HEADER_AUTH, signature.value)
                connection.setRequestProperty(ClientAuth.HEADER_TIMESTAMP, signature.timestamp)
                connection.setRequestProperty(ClientAuth.HEADER_CLIENT, ClientAuth.clientVersion)
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            CoordinatorClient.checkOnlineVersion(connection, status, userInitiated = true)
            val clockMoved = ClientAuth.learnServerClock(connection.date, sentAt, System.currentTimeMillis())
            if (status == 403 && clockMoved && retryClock) return request(path, body, false)
            if (status == 410) error("Ce code a expiré. Demande un nouveau code sur la DSi.")
            if (status !in 200..299) error("L’association est indisponible (HTTP $status).")
            val bytes = connection.inputStream.use { stream ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(1024)
                while (output.size() <= 4096) {
                    val count = stream.read(buffer, 0, minOf(buffer.size, 4097 - output.size()))
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            require(bytes.size <= 4096) { "Réponse DSi trop longue" }
            return JSONObject(bytes.toString(Charsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }
}
