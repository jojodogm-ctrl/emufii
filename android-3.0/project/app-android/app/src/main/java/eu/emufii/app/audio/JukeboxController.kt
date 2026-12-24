package eu.emufii.app.audio

import kotlin.random.Random

internal class JukeboxController(private val random: Random = Random.Default) {
    enum class Mode { Manual, All, Favorites, Personal }
    data class Entry(val id: Long, val track: BedTrack)
    data class QueueState(val mode: Mode, val manual: List<Entry>, val upcoming: List<BedTrack>)

    // Identity distinguishes retries of the same occurrence from the abandoned preparation.
    class Reservation internal constructor(
        val track: BedTrack,
        val entryId: Long? = null,
        val rewind: Int = 0,
        val explicit: Boolean = false,
    )

    private class Draw {
        val played = mutableSetOf<String>()
        val history = ArrayDeque<String>()
        var remaining: MutableList<BedTrack>? = null
        var newCycle = false

        fun record(track: BedTrack, rewind: Int = 0) {
            if (newCycle && rewind == 0) played.clear()
            newCycle = false
            played += track.key
            remaining?.removeAll { it.key == track.key }
            if (remaining?.isEmpty() == true || rewind > 0) remaining = null
            repeat(rewind) { history.removeLast() }
            if (history.lastOrNull() == track.key) return
            if (history.size == 64) history.removeFirst()
            history.addLast(track.key)
        }
    }

    private val draws = Mode.entries.associateWith { Draw() }
    private var pools = emptyMap<Mode, List<BedTrack>>()
    private var available = emptyMap<String, BedTrack>()
    private var favoriteKeys = emptySet<String>()
    private var personalKeys = emptySet<String>()
    private var entries = mutableListOf<Entry>()
    private var nextId = 1L
    private var pending: Reservation? = null
    private var order: List<String>? = null
    private var tail = mutableListOf<String>()
    private var orderedGroup: Mode? = null
    var mode = Mode.Manual
        private set
    private val pool get() = pools[mode].orEmpty()
    private val draw get() = draws.getValue(mode)
    val ambient get() = mode == Mode.Manual && order == null && entries.isEmpty() && pending == null
    val orderedFavorites get() = mode == Mode.Manual && orderedGroup == Mode.Favorites

    fun update(tracks: List<BedTrack>, favorites: Set<String>, personal: Set<String>) {
        favoriteKeys = favorites
        personalKeys = personal
        val all = tracks.distinctBy { it.key }
        available = all.associateBy { it.key }
        val updated = mapOf(
            Mode.All to all,
            Mode.Favorites to all.filter { it.key in favorites },
            Mode.Personal to all.filter { it.key in personal },
        )
        for ((group, list) in updated) {
            val old = pools[group].orEmpty()
            if (old == list) continue
            val state = draws.getValue(group)
            val keys = list.mapTo(hashSetOf()) { it.key }
            if (old.size == keys.size && old.all { it.key in keys }) {
                state.remaining?.replaceAll { available.getValue(it.key) }
            } else {
                state.remaining = null
                state.newCycle = false
                if (group == mode && pending?.explicit == false) pending = null
            }
        }
        pools = updated
        entries = entries.mapNotNullTo(mutableListOf()) { entry ->
            available[entry.track.key]?.let { entry.copy(track = it) }
        }
        orderedGroup?.let { group ->
            val previous = order.orEmpty().toSet()
            order = pools.getValue(group).map { it.key }
            tail += order.orEmpty().filterNot { it in previous }
        }
        order = order?.filter { it in available }
        val valid = order.orEmpty().toSet()
        tail.retainAll(valid)
        pending?.let {
            val removed = it.entryId != null && entries.none { e -> e.id == it.entryId }
            val excluded = if (mode != Mode.Manual) !accepts(it.track)
                else orderedFavorites && it.entryId == null && it.track.key !in valid
            if (available[it.track.key] != it.track || removed || excluded) pending = null
        }
    }

    fun available(track: BedTrack) = track.key in available

    fun accepts(track: BedTrack): Boolean = available(track) && when {
        mode == Mode.Favorites || orderedFavorites -> track.key in favoriteKeys
        mode == Mode.Personal -> track.key in personalKeys
        else -> true
    }

    private fun setOrder(tracks: List<BedTrack>, first: Int, group: Mode? = null) {
        orderedGroup = group
        order = tracks.map { it.key }
        tail = order.orEmpty().drop(first).toMutableList()
    }

    fun select(group: Mode, playing: BedTrack? = null): Boolean {
        if (group != Mode.Manual && pools[group].isNullOrEmpty()) return false
        if (mode == group && (group != Mode.Manual || order != null)) return true
        pending = null
        mode = group
        if (group == Mode.Manual) {
            if (playing != null && order == null && available(playing)) {
                val local = playing.key in personalKeys
                val tracks = if (local) pools[Mode.Personal].orEmpty() else available.values.filter { it.game == playing.game }
                setOrder(tracks, tracks.indexOfFirst { it.key == playing.key } + 1, if (local) Mode.Personal else null)
            }
            if (order == null) order = emptyList()
            if (playing != null) tail.remove(playing.key)
        } else if (playing != null && accepts(playing) && draw.history.lastOrNull() != playing.key) {
            draw.record(available.getValue(playing.key))
        }
        return true
    }

    fun toggleShuffle(group: Mode, playing: BedTrack?): Boolean {
        val target = if (mode == group) Mode.Manual else group
        return select(target, playing) && target != Mode.Manual && (playing == null || !accepts(playing))
    }

    fun add(track: BedTrack, playing: BedTrack? = null): Boolean {
        val saved = available[track.key] ?: return false
        select(Mode.Manual, playing)
        entries.add(Entry(nextId++, saved))
        checkHead()
        return true
    }

    fun move(id: Long, step: Int) {
        val index = entries.indexOfFirst { it.id == id }
        if (index < 0 || index + step !in entries.indices) return
        entries.add(index + step, entries.removeAt(index))
        checkHead()
    }

    fun remove(id: Long) {
        entries.removeAll { it.id == id }
        if (pending?.entryId == id) pending = null
        checkHead()
    }

    fun clear() {
        entries.clear()
        if (pending?.entryId != null) pending = null
    }

    private fun checkHead() {
        val current = pending ?: return
        if (mode == Mode.Manual && !current.explicit && current.entryId != entries.firstOrNull()?.id) pending = null
    }

    private fun remaining(): List<BedTrack> {
        draw.remaining?.let { return it }
        val choices = pool.filterNotTo(mutableListOf()) { it.key in draw.played }
        draw.newCycle = choices.isEmpty()
        if (draw.newCycle) choices.addAll(pool)
        choices.shuffle(random)
        if (choices.size > 1 && choices.first().key == draw.history.lastOrNull()) {
            val swap = random.nextInt(1, choices.size)
            val first = choices[0]
            choices[0] = choices[swap]
            choices[swap] = first
        }
        draw.remaining = choices
        return choices
    }

    private fun ordered(): List<String> = tail.ifEmpty { order.orEmpty() }

    fun state(): QueueState {
        val upcoming = if (mode != Mode.Manual) remaining().toList() else {
            val priority = entries.mapTo(mutableSetOf()) { it.track.key }
            entries.map { it.track } + ordered().mapNotNull { if (it in priority) null else available[it] }
        }
        return QueueState(mode, entries.toList(), upcoming)
    }

    fun play(tracks: List<BedTrack>, index: Int, group: Mode? = null): Boolean {
        val track = tracks.getOrNull(index) ?: return false
        if (!available(track)) return false
        if (mode != Mode.Manual && accepts(track)) return jump(track)
        select(Mode.Manual, null)
        draw.history.clear()
        val valid = tracks.filter { available(it) }
        val personal = pools[Mode.Personal].orEmpty()
        val source = group ?: Mode.Personal.takeIf { personal.isNotEmpty() && valid == personal }
        val first = valid.indexOfFirst { it.key == track.key }
        valid.subList((first - 63).coerceAtLeast(0), first).mapTo(draw.history) { it.key }
        setOrder(valid, first, source)
        pending = Reservation(available.getValue(track.key), explicit = true)
        return true
    }

    fun playFavorite(key: String): Boolean {
        val tracks = pools[Mode.Favorites].orEmpty()
        return play(tracks, tracks.indexOfFirst { it.key == key }, Mode.Favorites)
    }

    fun take(id: Long): Boolean {
        if (mode != Mode.Manual) return false
        val entry = entries.firstOrNull { it.id == id } ?: return false
        pending = Reservation(entry.track, entry.id, explicit = true)
        return true
    }

    fun jump(track: BedTrack): Boolean {
        if (!accepts(track)) return false
        pending = Reservation(available.getValue(track.key), explicit = true)
        return true
    }

    fun previous(current: BedTrack?): Boolean {
        val history = draw.history
        for (index in history.indices.reversed()) {
            val track = available[history[index]] ?: continue
            if (track.key == current?.key || !accepts(track)) continue
            pending = Reservation(track, rewind = history.lastIndex - index, explicit = true)
            return true
        }
        return current != null && jump(current)
    }

    fun next(): Reservation? {
        pending?.let { return it }
        val entry = entries.firstOrNull().takeIf { mode == Mode.Manual }
        val track = when {
            mode != Mode.Manual -> remaining().firstOrNull()
            entry != null -> entry.track
            else -> ordered().firstOrNull()?.let { available[it] }
        } ?: return null
        return Reservation(track, entry?.id).also { pending = it }
    }

    fun valid(reservation: Reservation) = reservation === pending

    fun cancel(reservation: Reservation) {
        if (valid(reservation)) pending = null
    }

    fun heard(reservation: Reservation): Boolean {
        if (!valid(reservation)) return false
        pending = null
        val track = reservation.track
        draw.record(track, reservation.rewind)
        if (mode == Mode.Manual) {
            if (reservation.entryId != null) entries.removeAll { it.id == reservation.entryId }
            if (reservation.rewind > 0) {
                val index = order.orEmpty().indexOf(track.key)
                if (index >= 0) tail = order.orEmpty().drop(index + 1).toMutableList()
            } else {
                if (tail.isEmpty()) tail.addAll(order.orEmpty())
                tail.remove(track.key)
            }
        }
        return true
    }
}
