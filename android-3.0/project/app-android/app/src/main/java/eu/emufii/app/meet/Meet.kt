package eu.emufii.app.meet

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.text.format.DateFormat
import eu.emufii.app.MainActivity
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Date

internal const val OPEN_EARLY_MS = 900_000L
internal const val REMINDER_MS = 1_800_000L
internal const val PREFS = "emufii_meet"

internal fun JSONObject.rows(key: String) = optJSONArray(key)?.let { array ->
    List(array.length()) { array.getJSONObject(it) }
}.orEmpty()

internal fun JSONObject.names(key: String) = optJSONArray(key)?.let { array ->
    List(array.length()) { array.getString(it) }
}.orEmpty()

internal fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key)

internal fun Rom.meetGame() = JSONObject().put("platform", console.wireName)
    .put("title", displayName).put("titleId", sessionId)

internal fun Rom.matches(game: JSONObject) = matchesGame(console.wireName, sessionId, displayName, game)

internal fun gameKey(platform: String, id: String?, title: String) =
    if (id.isNullOrBlank()) "$platform:=${title.lowercase()}" else "$platform:#${id.uppercase()}"

internal fun matchesGame(platform: String, sessionId: String?, displayName: String, game: JSONObject): Boolean =
    gameKey(platform, sessionId, displayName) == gameKey(game.text("platform"), game.text("titleId"), game.text("title"))

internal fun Context.meetClock(instant: Long): String = DateFormat.getTimeFormat(this).format(Date(instant))

internal fun Context.meetTime(instant: Long, now: Long = System.currentTimeMillis()): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(instant).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val label = when (day.toEpochDay() - today.toEpochDay()) {
        0L -> getString(R.string.meet_today)
        1L -> getString(R.string.meet_tomorrow)
        else -> {
            val locale = resources.configuration.locales[0]
            val skeleton = if (day.year == today.year) "EEEdMMM" else "EEEdMMMy"
            SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(Date(instant))
        }
    }
    return "$label · " + meetClock(instant)
}

internal fun meetSeats(platform: String) = if (platform in setOf("gamecube", "wii", "nes", "snes", "n64")) 4 else 8

internal fun calendarIntent(event: JSONObject): Intent {
    val title = event.getJSONObject("game").getString("title")
    val time = event.getLong("start")
    return Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, "Emufii Meet · $title")
        .putExtra(CalendarContract.Events.DESCRIPTION, "emufii://meet/event/" + event.getString("id"))
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, time)
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, time + 3_600_000L)
}

internal data class MeetEvent(
    val id: String, val platform: String, val titleId: String, val title: String, val host: String,
    val start: Long, val size: Int, val going: Int, val interested: Int,
    val mine: Boolean = false, val answer: String = ""
)

internal fun scheduledEvents(data: JSONObject): List<MeetEvent> = data.rows("events")
    .filterNot { it.optBoolean("opening") }
    .map {
        val game = it.getJSONObject("game")
        MeetEvent(it.getString("id"), game.text("platform"), game.text("titleId"), game.text("title"),
            it.text("host"), it.getLong("start"), it.getInt("size"), it.names("going").size, it.names("interested").size,
            it.optBoolean("mine"), it.text("answer"))
    }

internal fun nextMeetEvening(now: ZonedDateTime): ZonedDateTime {
    val evening = now.toLocalDate().atTime(21, 0).atZone(now.zone)
    return if (evening.isAfter(now)) evening else evening.plusDays(1)
}

internal fun stepMeetTime(start: ZonedDateTime, step: Int, now: ZonedDateTime): ZonedDateTime {
    val next = start.plusMinutes(step * 15L)
    val today = now.toLocalDate()
    return if (next.toLocalDate() in today..today.plusDays(90)) next else start
}

internal fun validMeetTime(start: Long, now: Long) =
    start > now && start <= now + Duration.ofDays(90).toMillis()

internal fun JSONObject.publishedEvent(start: Long): String? =
    rows("events").firstOrNull { it.optBoolean("mine") && it.optLong("start") == start }?.getString("id")

internal data class MeetTarget(
    val rom: Rom? = null, val type: String = "board", val ref: String = "",
    val onPublished: ((String) -> Unit)? = null
)

internal fun meetTarget(scheme: String?, host: String?, parts: List<String>): MeetTarget? {
    if (scheme !in setOf("emufii", "emufii-test") || host != "meet" || parts.size != 2) return null
    val (type, ref) = parts
    val valid = when (type) {
        "event", "room" -> ref.matches(Regex("[a-f0-9]{20}"))
        "slots", "board" -> ref == "all"
        else -> false
    }
    return if (valid) MeetTarget(type = if (type == "event") "ticket" else type, ref = ref) else null
}

internal fun noticePath(item: JSONObject) = when {
    item.text("room").isNotEmpty() -> "room/" + item.text("room")
    item.text("event").isNotEmpty() -> "event/" + item.text("event")
    item.has("pair") -> "slots/all"
    else -> "board/all"
}

internal fun nextReminder(data: JSONObject): Long? = data.rows("events")
    .filter { it.text("answer") in setOf("going", "interested") && !it.optBoolean("opening") }
    .map { it.getLong("start") - REMINDER_MS }.filter { it > data.getLong("now") }.minOrNull()

internal fun pendingNotices(items: List<JSONObject>, seen: Set<String>) =
    items.distinctBy { it.getString("key") }.filterNot { it.getString("key") in seen }

internal object Meet {
    /** Whether the coordinator runs Meet, by its last answer: without it nothing of Meet shows. */
    val offered = MutableStateFlow(false)
    val target = MutableStateFlow<MeetTarget?>(null)
    val schedule = MutableStateFlow<List<MeetEvent>?>(null)
    val unavailable = MutableStateFlow(false)
    val refresh = MutableStateFlow(0)

    fun restore(context: Context) {
        offered.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("offered", false)
    }

    fun offer(context: Context, on: Boolean) {
        if (offered.value == on) return
        offered.value = on
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("offered", on).apply()
    }

    fun plan(onPublished: (String) -> Unit) {
        target.value = MeetTarget(type = "plan", onPublished = onPublished)
    }

    fun create() {
        target.value = MeetTarget(type = "create")
    }

    fun details(id: String) {
        target.value = MeetTarget(type = "ticket", ref = id)
    }

    fun open(rom: Rom? = null) {
        target.value = MeetTarget(rom, if (rom == null) "board" else "game")
    }

    fun accept(uri: Uri?): Boolean {
        target.value = meetTarget(uri?.scheme, uri?.host, uri?.pathSegments.orEmpty()) ?: return false
        return true
    }
}

class MeetLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Meet.accept(intent.data)) {
            // The singleTask launcher would tear down a running game above it.
            val task = getSystemService(ActivityManager::class.java)?.appTasks?.firstOrNull {
                it.taskInfo?.baseActivity?.className == MainActivity::class.java.name
            }
            if (task == null) startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            else runCatching { task.moveToFront() }
        }
        finish()
    }
}
