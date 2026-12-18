package eu.emufii.app.library

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class DayTotal(val day: LocalDate, val ms: Long)

class GameTotal(val key: String, val name: String?, val ms: Long, val lastAt: Long)

class Streaks(val current: Int, val best: Int)

/** What the Log page shows, computed from the journal at once; days are the player's own, in [zone]. */
class PlayJournal(
    sessions: List<PlaySession>,
    totals: Map<String, Long>,
    private val today: LocalDate,
    private val zone: ZoneId,
) {
    private val sessions = sessions.sortedBy { it.start }

    /** Each session split at midnight, so a game played across it counts on both days. */
    private val byDay: Map<LocalDate, Long> = buildMap {
        for (s in this@PlayJournal.sessions) {
            var from = s.start
            while (from < s.end) {
                val day = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
                val midnight = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val to = minOf(s.end, midnight)
                merge(day, to - from, Long::plus)
                from = to
            }
        }
    }

    private val names: Map<String, String> = this.sessions.mapNotNull { s -> s.name?.let { s.key to it } }.toMap()

    private val lastAt: Map<String, Long> = this.sessions.groupBy { it.key }.mapValues { (_, v) -> v.maxOf { it.end } }

    /** The prefs' totals hold the time counted before the journal: they win when larger. */
    private val gameTotals: Map<String, Long> = buildMap {
        putAll(totals)
        this@PlayJournal.sessions.groupBy { it.key }.forEach { (key, list) ->
            val journal = list.sumOf { it.ms }
            if (journal > (get(key) ?: 0L)) put(key, journal)
        }
    }

    val isEmpty: Boolean get() = gameTotals.values.none { it > 0L }

    /** The last [count] days, oldest first, today last, empty days included. */
    fun days(count: Int): List<DayTotal> =
        (count - 1 downTo 0).map { back -> today.minusDays(back.toLong()).let { DayTotal(it, byDay[it] ?: 0L) } }

    /** Monday to today. */
    fun thisWeekMs(): Long {
        val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
        return byDay.filterKeys { !it.isBefore(monday) && !it.isAfter(today) }.values.sum()
    }

    fun lastWeekMs(): Long {
        val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
        val from = monday.minusDays(7)
        return byDay.filterKeys { !it.isBefore(from) && it.isBefore(monday) }.values.sum()
    }

    fun totalMs(): Long = gameTotals.values.sum()

    /** A day with nothing played yet does not break the current streak until it is over. */
    fun streaks(): Streaks {
        val played = byDay.filterValues { it > 0L }.keys
        var current = 0
        var day = if (today in played) today else today.minusDays(1)
        while (day in played) {
            current++
            day = day.minusDays(1)
        }
        var best = 0
        var run = 0
        var previous: LocalDate? = null
        for (d in played.sorted()) {
            run = if (previous != null && d == previous.plusDays(1)) run + 1 else 1
            best = maxOf(best, run)
            previous = d
        }
        return Streaks(current, maxOf(best, current))
    }

    fun ranking(): List<GameTotal> = gameTotals.filterValues { it > 0L }
        .map { (key, ms) -> GameTotal(key, names[key], ms, lastAt[key] ?: 0L) }
        .sortedByDescending { it.ms }

    /** Minutes played per hour of the day, 0 to 23, from the journal. */
    fun hours(): LongArray {
        val out = LongArray(24)
        for (s in sessions) {
            var from = s.start
            while (from < s.end) {
                val at = Instant.ofEpochMilli(from).atZone(zone)
                val nextHour = at.withMinute(0).withSecond(0).withNano(0).plusHours(1).toInstant().toEpochMilli()
                val to = minOf(s.end, nextHour)
                out[at.hour] += to - from
                from = to
            }
        }
        return out
    }

    fun peakHour(): Int? = hours().withIndex().filter { it.value > 0L }.maxByOrNull { it.value }?.index

}
