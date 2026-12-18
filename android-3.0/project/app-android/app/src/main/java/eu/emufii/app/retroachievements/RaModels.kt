package eu.emufii.app.retroachievements

import org.json.JSONArray
import org.json.JSONObject

data class RaListedGame(
    val id: Int,
    val title: String,
    val consoleId: Int,
    val icon: String?,
    val achievements: Int,
    val points: Int,
    val hashes: List<String>,
)

data class RaProfile(
    val user: String,
    val picture: String?,
    val points: Int,
    val softcorePoints: Int,
    val truePoints: Int,
    val motto: String?,
    val presence: String?,
)

enum class RaType { PROGRESSION, WIN, MISSABLE, OTHER }

data class RaAchievement(
    val id: Int,
    val title: String,
    val description: String,
    val points: Int,
    val truePoints: Int,
    val badge: String,
    val order: Int,
    val type: RaType,
    val awarded: Int,
    val awardedHardcore: Int,
    /** Epoch millis, UTC; null while locked. */
    val earnedAt: Long?,
    val earnedHardcoreAt: Long?,
) {
    val unlocked: Boolean get() = earnedAt != null || earnedHardcoreAt != null
    val unlockedAt: Long? get() = earnedHardcoreAt ?: earnedAt
    val badgeUrl: String get() = "$MEDIA/Badge/$badge.png"
    val lockedBadgeUrl: String get() = "$MEDIA/Badge/${badge}_lock.png"
}

enum class RaAward { MASTERED, COMPLETED, BEATEN_HARDCORE, BEATEN_SOFTCORE }

data class RaProgress(
    val gameId: Int,
    val title: String,
    val consoleName: String,
    val icon: String?,
    val boxArt: String?,
    val players: Int,
    val achievements: List<RaAchievement>,
    val award: RaAward?,
    val fetchedAt: Long,
) {
    val total: Int get() = achievements.size
    val unlocked: Int get() = achievements.count { it.unlocked }
    val hardcore: Int get() = achievements.count { it.earnedHardcoreAt != null }
    val points: Int get() = achievements.sumOf { it.points }
    val earnedPoints: Int get() = achievements.filter { it.unlocked }.sumOf { it.points }
    val iconUrl: String? get() = icon?.let { MEDIA + it }

    /** Share of players holding it, from the game's distinct players; null when nobody played it yet. */
    fun rarity(a: RaAchievement): Float? = if (players > 0) (a.awarded.toFloat() / players).coerceIn(0f, 1f) else null
}

internal const val MEDIA = "https://media.retroachievements.org"

/** The Web API's JSON, read leniently: it mixes numbers and numeric strings, and `null` for absent dates. */
object RaParse {

    fun gameList(json: String): List<RaListedGame> {
        val array = JSONArray(json)
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val hashes = o.optJSONArray("Hashes")
            RaListedGame(
                id = int(o, "ID"),
                title = o.optString("Title"),
                consoleId = int(o, "ConsoleID"),
                icon = str(o, "ImageIcon"),
                achievements = int(o, "NumAchievements"),
                points = int(o, "Points"),
                hashes = hashes?.let { h -> (0 until h.length()).map { h.optString(it).lowercase() } }.orEmpty(),
            ).takeIf { it.id > 0 }
        }
    }

    fun profile(json: String): RaProfile? {
        val o = JSONObject(json)
        val user = str(o, "User") ?: return null
        return RaProfile(
            user = user,
            picture = str(o, "UserPic")?.let { MEDIA + it },
            points = int(o, "TotalPoints"),
            softcorePoints = int(o, "TotalSoftcorePoints"),
            truePoints = int(o, "TotalTruePoints"),
            motto = str(o, "Motto"),
            presence = str(o, "RichPresenceMsg"),
        )
    }

    internal fun recentUnlocks(json: String): List<RaUnlock> {
        val array = JSONArray(json)
        return (0 until array.length()).mapNotNull { index ->
            val row = array.optJSONObject(index) ?: return@mapNotNull null
            val id = int(row, "AchievementID").takeIf { it > 0 } ?: return@mapNotNull null
            val gameId = int(row, "GameID").takeIf { it > 0 } ?: return@mapNotNull null
            RaUnlock(
                id = id,
                gameId = gameId,
                title = str(row, "Title") ?: return@mapNotNull null,
                game = row.optString("GameTitle"),
                description = row.optString("Description"),
                points = int(row, "Points"),
                at = date(str(row, "Date")) ?: return@mapNotNull null,
                hardcore = int(row, "HardcoreMode") == 1,
            )
        }
    }

    fun progress(json: String, now: Long): RaProgress? {
        val o = JSONObject(json)
        val id = int(o, "ID").takeIf { it > 0 } ?: return null
        // An empty set comes back as `[]`, a filled one as an object keyed by id.
        val list = when (val raw = o.opt("Achievements")) {
            is JSONObject -> raw.keys().asSequence().mapNotNull { raw.optJSONObject(it) }.toList()
            is JSONArray -> (0 until raw.length()).mapNotNull { raw.optJSONObject(it) }
            else -> emptyList()
        }
        return RaProgress(
            gameId = id,
            title = o.optString("Title"),
            consoleName = o.optString("ConsoleName"),
            icon = str(o, "ImageIcon"),
            boxArt = str(o, "ImageBoxArt")?.let { MEDIA + it },
            players = int(o, "NumDistinctPlayers").takeIf { it > 0 } ?: int(o, "NumDistinctPlayersCasual"),
            achievements = list.map(::achievement).sortedWith(compareBy({ it.order }, { it.id })),
            award = when (str(o, "HighestAwardKind")) {
                "mastered" -> RaAward.MASTERED
                "completed" -> RaAward.COMPLETED
                "beaten-hardcore" -> RaAward.BEATEN_HARDCORE
                "beaten-softcore" -> RaAward.BEATEN_SOFTCORE
                else -> null
            },
            fetchedAt = now,
        )
    }

    private fun achievement(o: JSONObject) = RaAchievement(
        id = int(o, "ID"),
        title = o.optString("Title"),
        description = o.optString("Description"),
        points = int(o, "Points"),
        truePoints = int(o, "TrueRatio"),
        badge = o.optString("BadgeName").ifBlank { "00000" },
        order = int(o, "DisplayOrder"),
        type = when (str(o, "type")) {
            "progression" -> RaType.PROGRESSION
            "win_condition" -> RaType.WIN
            "missable" -> RaType.MISSABLE
            else -> RaType.OTHER
        },
        awarded = int(o, "NumAwarded"),
        awardedHardcore = int(o, "NumAwardedHardcore"),
        earnedAt = date(str(o, "DateEarned")),
        earnedHardcoreAt = date(str(o, "DateEarnedHardcore")),
    )

    /** "2016-03-12 17:47:29", in UTC on RetroAchievements' side. */
    fun date(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        return runCatching {
            java.time.LocalDateTime.parse(value.trim().replace(' ', 'T')).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
        }.getOrNull() ?: runCatching { java.time.OffsetDateTime.parse(value.trim()).toInstant().toEpochMilli() }.getOrNull()
    }

    private fun str(o: JSONObject, key: String): String? =
        if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotBlank() && it != "null" }

    private fun int(o: JSONObject, key: String): Int = when (val v = o.opt(key)) {
        is Number -> v.toInt()
        is String -> v.trim().toDoubleOrNull()?.toInt() ?: 0
        else -> 0
    }
}
