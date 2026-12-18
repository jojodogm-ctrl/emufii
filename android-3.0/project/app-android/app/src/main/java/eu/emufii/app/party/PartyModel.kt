package eu.emufii.app.party

import org.json.JSONObject

/** [tag] matches a friend through `PartyTags`; [discordId] is the one their account proved, sent only while they are in the call. */
data class PartyMember(val id: String, val name: String, val game: String?, val tag: String? = null, val discordId: Long? = null, val frame: String? = null,
                       val voice: VoiceMode? = null)

/** Where a member talks: the party's own call, another Discord channel Emufii cannot see, or nowhere. */
enum class VoiceMode(val wire: String) {
    EMUFII("emufii"), DISCORD("discord"), NONE("none");
    companion object { fun of(wire: String?) = entries.firstOrNull { it.wire == wire } }
}
data class PartyGame(
    val id: String, val host: String, val title: String, val titleId: String, val console: String,
    val sessionCode: String, val generation: Int, val running: Boolean,
    val players: List<String>, val invited: List<String>, val ready: Map<String, Boolean>,
    val dsHle: Boolean = false, val downloadPlay: Boolean = false,
)
data class Party(val code: String, val name: String, val owner: String, val revision: Int,
                 val members: List<PartyMember>, val games: List<PartyGame>) {
    companion object {
        private val TAG = Regex("[0-9a-f]{32}")
        private val DISCORD_ID = Regex("[1-9][0-9]{14,20}")
        private val FRAME = Regex("[a-z0-9_-]{1,32}")

        fun parse(json: JSONObject): Party {
            val members = json.getJSONArray("members")
            val games = json.getJSONArray("games")
            require(members.length() <= 16 && games.length() <= 16)
            return Party(json.getString("code"), json.getString("name"), json.getString("owner"), json.getInt("revision"),
                (0 until members.length()).map { index ->
                    val member = members.getJSONObject(index)
                    PartyMember(member.getString("id"), member.getString("name"), member.optString("game").takeUnless { it.isBlank() || it == "null" },
                        member.optString("tag").takeIf { TAG.matches(it) }, member.optString("discordId").takeIf { DISCORD_ID.matches(it) }?.toLongOrNull(),
                        member.optString("frame").takeIf { !member.isNull("frame") && FRAME.matches(it) },
                        VoiceMode.of(member.optString("voice")))
                }, (0 until games.length()).map { index ->
                    val game = games.getJSONObject(index)
                    val ready = game.getJSONObject("ready")
                    fun ids(key: String): List<String> = game.getJSONArray(key).let { values ->
                        require(values.length() <= 16)
                        (0 until values.length()).map { values.getString(it) }
                    }
                    PartyGame(game.getString("id"), game.getString("host"), game.getString("title"), game.optString("titleId"),
                        game.getString("console"), game.getString("sessionCode"), game.getInt("generation"), game.getBoolean("running"),
                        ids("players"), ids("invited"), ready.keys().asSequence().associateWith { ready.getBoolean(it) },
                        game.optBoolean("dsHle"), game.optBoolean("dsHle") && game.optBoolean("downloadPlay"))
                })
        }
    }
}
data class PartyState(val party: Party? = null, val memberId: String? = null, val error: String? = null)
