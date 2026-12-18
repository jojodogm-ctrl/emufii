package eu.emufii.app.nativeds.edition

import android.content.Context
import android.net.Uri
import eu.emufii.app.network.ClientAuth
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.profile.AvatarSync
import eu.emufii.app.profile.ProfileStore
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * An Emufii DSi edition on this phone (Mario Kart DS, Emufio Bros), as the DSi launcher does
 * it: this phone is an Emufii device approved by its own profile, the edition ROM is our BPS
 * applied to the player's own dump, and the admission asks for the game's intent (Kart: a
 * public room; Bros: its "play" lobby). The game's own lobby then takes over: no room code,
 * no player count on the phone.
 */
class NativeEditionSession(
    private val context: Context,
    private val game: EditionGame,
    private val origin: URI = URI(NATIVE_DSI_TEST_ORIGIN),
) {
    class Refused(message: String) : Exception(message)

    data class Ready(val rom: File, val saveBytes: Long, val profile: JSONObject, val endpoint: Pair<String, Int>?)

    private val prefs = context.getSharedPreferences("emufii-native-device", Context.MODE_PRIVATE)
    private val directory = File(context.filesDir, "emufii-native")

    init {
        require(origin.scheme == "https" && origin.host in ORIGINS && origin.userInfo == null && origin.rawQuery == null &&
            (origin.path.isNullOrEmpty() || origin.path == "/"))
    }

    fun prepare(dump: Uri, progress: (String) -> Unit): Ready {
        val access = access(progress)
        progress("Catalogue Emufii…")
        val edition = select(NativeEdition.parseCatalog(json("GET", "/native-dsi/catalog", null, access), origin), game)
        val rom = edition(edition, dump, access, progress)
        progress(if (game.intent == "public") "Recherche d’une partie publique…" else "Ouverture du salon ${game.title}…")
        val admission = json("POST", "/native-dsi/admission",
            admissionBody(prefs.getString(KEY_DEVICE, null), edition, game).toString(), access, expect = 201)
        val profile = admission.optJSONObject("nativeProfile")
            ?: throw Refused("Le serveur Emufii n’a pas remis de profil réseau pour ${game.title}.")
        if (profile.optString("protocol") != NativeEdition.KART_PROFILE) throw Refused("Profil réseau ${game.title} refusé.")
        val endpoint = admission.optJSONObject("endpoint")?.let { it.getString("host") to it.getInt("port") }
        return Ready(rom, edition.saveBytes, profile, endpoint)
    }

    /** Cached by result hash; the marker is written only after the patched ROM checked out. */
    private fun edition(edition: NativeEdition, dump: Uri, access: String, progress: (String) -> Unit): File {
        cached(directory, edition)?.let { return it }
        progress("Lecture de ta cartouche…")
        val base = context.contentResolver.openInputStream(dump)?.use { read(it, edition.baseBytes.toInt() + 1) }
            ?: throw Refused("Ta cartouche ${game.gameName} est illisible.")
        if (base.size.toLong() != edition.baseBytes || sha256(base) != edition.baseSha256)
            throw Refused("${game.title} se construit sur la cartouche européenne (${edition.baseGameCode}) " +
                "propre ; ce dump-ci ne correspond pas.")
        progress("Téléchargement de ${edition.title}…")
        val patch = download(edition.patchUrl.rawPath, access, edition.patchBytes.toInt())
        if (patch.size.toLong() != edition.patchBytes || sha256(patch) != edition.patchSha256) throw Refused("Patch Emufii invalide.")
        progress("Construction de ${edition.title}…")
        val result = try { Bps.apply(base, patch) } catch (e: Bps.Invalid) { throw Refused("Patch Emufii refusé : ${e.message}.") }
        if (result.size.toLong() != edition.resultBytes || sha256(result) != edition.resultSha256)
            throw Refused("La ROM construite ne correspond pas au catalogue.")
        return install(directory, edition, result)
    }

    private fun access(progress: (String) -> Unit): String {
        val device = prefs.getString(KEY_DEVICE, null)
        val refresh = prefs.getString(KEY_REFRESH, null)
        if (device != null && refresh != null) {
            val reply = runCatching { json("POST", "/native-dsi/device/refresh",
                JSONObject().put("deviceId", device).put("refreshToken", refresh).toString(), null) }.getOrNull()
            if (reply != null) {
                reply.optString("refreshToken").takeIf { it.isNotEmpty() }?.let { prefs.edit().putString(KEY_REFRESH, it).apply() }
                return reply.getString("accessToken")
            }
        }
        return pair(progress)
    }

    /** Same device flow as a DSi, approved here by this phone's own signed profile approval. */
    private fun pair(progress: (String) -> Unit): String {
        val profile = ProfileStore(context).profile.value
        if (!profile.isNamed) throw Refused("Choisis d’abord ton pseudo Emufii.")
        val ownerKey = AvatarSync.get(context).ownerKey()
        progress("Association de ce téléphone à Emufii…")
        val device = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val start = json("POST", "/native-dsi/device/start",
            JSONObject().put("protocol", "emufii-native-device-v1").put("deviceId", device).toString(), null, expect = 201)
        val code = start.getString("userCode")
        val link = json("GET", "/native-dsi/link?code=$code", null, null)
        if (link.optString("protocol") != "emufii-native-link-v1" || link.optString("userCode") != code || link.optString("deviceId") != device)
            throw Refused("Réponse d’association invalide.")
        val approve = JSONObject().put("userCode", code).put("deviceId", device)
            .put("id", profile.id).put("key", ownerKey).put("name", profile.name).toString()
        val approved = json("POST", "/native-dsi/device/approve", approve, null, signed = true)
        if (approved.optBoolean("approved") != true) throw Refused("Association refusée.")
        val poll = JSONObject().put("deviceId", device).put("deviceCode", start.getString("deviceCode")).toString()
        repeat(12) {
            val reply = runCatching { json("POST", "/native-dsi/device/poll", poll, null) }.getOrNull()
            if (reply?.has("refreshToken") == true) {
                prefs.edit().putString(KEY_DEVICE, device).putString(KEY_REFRESH, reply.getString("refreshToken")).apply()
                return reply.getString("accessToken")
            }
            Thread.sleep(5_000)
        }
        throw Refused("L’association de ce téléphone n’a pas abouti.")
    }

    private fun connection(method: String, path: String, bearer: String?): HttpURLConnection =
        (origin.resolve(path).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty(ClientAuth.HEADER_CLIENT, ClientAuth.clientVersion)
            if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
        }

    private fun json(method: String, path: String, body: String?, bearer: String?, expect: Int = 200, signed: Boolean = false): JSONObject {
        val c = connection(method, path, bearer)
        try {
            if (signed) {
                val signature = ClientAuth.sign(method, URI(origin.resolve(path).toString()).path, body)
                    ?: throw Refused("Cette version d’Emufii ne peut pas confirmer l’association.")
                c.setRequestProperty(ClientAuth.HEADER_AUTH, signature.value)
                c.setRequestProperty(ClientAuth.HEADER_TIMESTAMP, signature.timestamp)
            }
            if (body != null) {
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.doOutput = true
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = c.responseCode
            CoordinatorClient.checkOnlineVersion(c, status, userInitiated = true)
            if (status == 409) throw Refused("Ta version de ${game.title} n’est plus celle du serveur.")
            if (status != expect) throw Refused("Emufii a refusé la demande (HTTP $status).")
            return JSONObject(c.inputStream.use { read(it, 64 * 1024) }.toString(Charsets.UTF_8))
        } finally { c.disconnect() }
    }

    private fun download(path: String, bearer: String, bytes: Int): ByteArray {
        val c = connection("GET", path, bearer)
        try {
            if (c.responseCode != 200) throw Refused("Téléchargement refusé (HTTP ${c.responseCode}).")
            return c.inputStream.use { read(it, bytes + 1) }
        } finally { c.disconnect() }
    }

    private fun read(stream: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > limit) throw Refused("Réponse trop longue.")
        }
        return out.toByteArray()
    }

    companion object {
        /** The edition ROM already built for this catalogue result, or null when it must be (re)built. */
        fun cached(directory: File, edition: NativeEdition): File? {
            val rom = File(directory, "${edition.gameId}.nds")
            val marker = File(directory, "${edition.gameId}.sha256")
            return rom.takeIf { it.length() == edition.resultBytes && marker.takeIf { m -> m.exists() }?.readText()?.trim() == edition.resultSha256 }
        }

        /** Replaces the edition ROM with a checked build. Only <gameId>.nds and its marker change: the
         *  player's <gameId>.sav beside them is never touched, so a new catalogue patch keeps the save. */
        fun install(directory: File, edition: NativeEdition, result: ByteArray): File {
            val rom = File(directory, "${edition.gameId}.nds")
            val marker = File(directory, "${edition.gameId}.sha256")
            directory.mkdirs()
            marker.delete()
            val part = File(directory, "${edition.gameId}.nds.part").apply { writeBytes(result) }
            try { java.nio.file.Files.move(part.toPath(), rom.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
            catch (e: java.io.IOException) { part.delete(); throw Refused("Écriture impossible.") }
            marker.writeText(edition.resultSha256)
            return rom
        }

        /** The native DSi coordinator (catalogue, devices, admissions) and the kart-native lobby, TEST only. */
        const val NATIVE_DSI_TEST_ORIGIN = "https://coord-test-194-163-153-229.sslip.io"
        private val ORIGINS = setOf("coord-test-194-163-153-229.sslip.io")
        private const val KEY_DEVICE = "deviceId"
        private const val KEY_REFRESH = "refreshToken"

        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        /** The game's catalogue entry, refused unless it builds on the expected cartridge and offers the game's intent. */
        internal fun select(editions: List<NativeEdition>, game: EditionGame): NativeEdition {
            val edition = editions.firstOrNull { it.gameId == game.gameId }
                ?: throw Refused("${game.title} n’est pas dans le catalogue Emufii.")
            if (edition.baseGameCode != game.baseGameCode)
                throw Refused("${game.title} attend la cartouche ${game.baseGameCode}, le catalogue indique ${edition.baseGameCode}.")
            if (game.intent !in edition.intents) throw Refused("Le serveur Emufii n’ouvre pas de partie pour ${game.title}.")
            if (edition.provision != NativeEdition.KART_PROFILE) throw Refused("Profil réseau inconnu : ${edition.provision}.")
            return edition
        }

        /** Same body as the DSi launcher's admission: the edition's service, provision and the game's intent. */
        internal fun admissionBody(deviceId: String?, edition: NativeEdition, game: EditionGame): JSONObject =
            JSONObject().put("deviceId", deviceId).put("gameId", edition.gameId)
                .put("contentSha256", edition.resultSha256).put("intent", game.intent)
                .put("roomCode", JSONObject.NULL).put("generation", JSONObject.NULL)
                .put("service", edition.service).put("provision", edition.provision)
    }
}
