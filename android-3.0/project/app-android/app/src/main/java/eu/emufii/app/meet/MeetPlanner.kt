package eu.emufii.app.meet

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.PrimaryButton
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.screens.library.CardBody
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.MiniToggle
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.drawSettingGlyph
import eu.emufii.app.ui.sky.friends.Glyphs
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val durations = listOf(1, 2, 3, 4, 6, 8)
private val weeks = listOf(1, 2, 4, 8, 12)

@Composable
private fun Adjustment(
    @StringRes label: Int, glyph: DrawScope.(Color) -> Unit, value: String, step: Int,
    count: Int = 0, sub: String? = null, preferred: Boolean = false, change: (Int) -> Unit
) {
    val cycle = CardCycle(value, step, count) { Sfx.click(); change(it) }
    CardLine(stringResource(label), glyph, { change(1) }, enabled = true, preferred = preferred,
        sub = sub, cycle = cycle)
}

@Composable
internal fun ColumnScope.Planner(board: Board, game: JSONObject, thumbnail: Rom?, close: () -> Unit) {
    val context = LocalContext.current
    val slots = board.form == "slot"
    val plus = board.data.optBoolean("plus")
    val tournament = board.form == "tournament"
    val now = board.data.getLong("now")
    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
    val seats = meetSeats(game.text("platform"))
    var start by remember { mutableStateOf(nextMeetEvening(today)) }
    var size by remember { mutableIntStateOf(minOf(4, seats)) }
    var language by remember { mutableStateOf("") }
    var duration by remember { mutableIntStateOf(2) }
    var repeats by remember { mutableIntStateOf(1) }
    var label by remember { mutableStateOf("") }
    var community by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val startMs = start.toInstant().toEpochMilli()
    val valid = validMeetTime(startMs, now)
    val day = (start.toLocalDate().toEpochDay() - today.toLocalDate().toEpochDay()).toInt()
    val locale = context.resources.configuration.locales[0]
    val date = remember(locale) { DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEE d MMM"), locale) }
    CardBody(enabled = true, contain = null, spacing = 6.dp) {
        MeetHeading(game, stringResource(when {
            slots -> R.string.meet_available
            tournament -> R.string.meet_tourney
            else -> R.string.meet_plan
        }), thumbnail)
        Adjustment(R.string.meet_day, { drawSettingGlyph(SettingGlyph.Grid, it) },
            when (day) {
                0 -> stringResource(R.string.meet_today)
                1 -> stringResource(R.string.meet_tomorrow)
                else -> date.format(start)
            }, day, sub = if (day in 0..1) date.format(start) else null, preferred = true) {
            start = start.with(today.toLocalDate().plusDays((day + it).coerceIn(0, 90).toLong()))
        }
        Adjustment(R.string.meet_hour, { drawSettingGlyph(SettingGlyph.Clock, it) },
            context.meetClock(startMs), start.hour * 4 + start.minute / 15,
            sub = stringResource(R.string.meet_local_time)) {
            start = stepMeetTime(start, it, today)
        }
        Adjustment(R.string.meet_seats, Glyphs.people, size.toString(), size - 2,
            sub = stringResource(R.string.meet_seats_sub)) {
            size = (size + it).coerceIn(2, seats)
        }
        if (slots) {
            Adjustment(R.string.meet_duration, { drawSettingGlyph(SettingGlyph.Clock, it) }, "$duration h",
                durations.indexOf(duration), durations.size, sub = context.meetClock(startMs + duration * 3_600_000L)) {
                duration = durations[(durations.indexOf(duration) + it).mod(durations.size)]
            }
        }
        val summary = listOfNotNull(
            stringResource(R.string.meet_public_night).takeIf { community },
            stringResource(R.string.meet_weekly_summary, repeats).takeIf { repeats > 1 },
            label.takeIf(String::isNotBlank), language.takeIf(String::isNotBlank)
        ).joinToString("  ·  ")
        MeetGroup(R.string.meet_options, { drawSettingGlyph(SettingGlyph.Sliders, it) }, expanded, { expanded = !expanded },
            summary.takeIf { !expanded && it.isNotBlank() }) {
            if (slots) {
                MeetField(language, R.string.meet_language, glyph = SettingGlyph.Globe) {
                    language = it.filter(Char::isLetter).take(2).lowercase()
                }
            } else {
                if (!tournament) CardLine(stringResource(R.string.meet_public_night), Glyphs.people,
                    { community = !community }, enabled = true, sub = stringResource(R.string.meet_public_night_sub),
                    role = Role.Switch, trailing = { MiniToggle(community) })
                if (board.data.optBoolean("linked")) {
                    val mention = board.data.optBoolean("mention")
                    CardLine(stringResource(R.string.meet_discord), Glyphs.people,
                        { board.send("mention", JSONObject().put("enabled", !mention)) {} }, enabled = !board.loading,
                        sub = stringResource(R.string.meet_discord_sub), role = Role.Switch, trailing = { MiniToggle(mention) })
                }
                if (plus) {
                    MeetField(label, R.string.meet_custom, glyph = SettingGlyph.Pen) { label = it.take(46) }
                    Adjustment(R.string.meet_repeat, { drawSettingGlyph(SettingGlyph.Refresh, it) },
                        if (repeats == 1) stringResource(R.string.meet_once) else stringResource(R.string.meet_weekly, repeats),
                        weeks.indexOf(repeats), weeks.size) {
                        repeats = weeks[(weeks.indexOf(repeats) + it).mod(weeks.size)]
                    }
                } else Caption(stringResource(R.string.meet_plus))
            }
        }
    }
    if (!valid || language.length == 1) {
        Text(stringResource(if (!valid) R.string.meet_when_invalid else R.string.meet_invalid),
            color = MaterialTheme.colorScheme.error)
    }
    PrimaryButton(stringResource(if (slots) R.string.meet_post_slot else R.string.meet_publish),
        modifier = Modifier.fillMaxWidth(), enabled = valid && language.length != 1 && !board.loading, onClick = {
            val payload = JSONObject().put("size", size).put("start", startMs).put("zone", start.zone.id)
            if (slots) payload.put("language", language).put("end", startMs + duration * 3_600_000L)
            else payload.put("weeks", repeats).put("label", label)
                .put("kind", if (community) "community" else board.form)
            board.send(if (slots) "available" else "schedule", payload) {
                Notices.success(context.getString(if (slots) R.string.meet_slot_posted else R.string.meet_posted))
                val published = if (slots) null else board.data.publishedEvent(startMs)
                when {
                    board.entry?.type == "plan" -> {
                        published?.let { board.entry?.onPublished?.invoke(it) }
                        close()
                    }
                    board.data.rows("rooms").any { it.optBoolean("mine") } -> close()
                    published != null -> board.openEvent(published)
                    else -> board.form = ""
                }
            }
        })
}
