package eu.emufii.app.retro.companion

internal class CompanionState private constructor(private val words: FloatArray) {
    val profile get() = words[1].toInt()
    val available get() = words[2] == 1f
    val frame get() = words[3]
    private val stride get() = when (profile) { 3 -> 16; 6 -> 14; else -> 10 }
    val players get() = value(4)?.toInt()?.coerceIn(0, when (profile) { 3 -> 8; 6 -> 4; else -> 12 }) ?: 0
    fun value(index: Int): Float? = words.getOrNull(index)?.takeIf(Float::isFinite)
    fun player(index: Int, field: Int): Float? =
        if (index in 0 until players && field in 0 until stride)
            value(24 + index * stride + field) else null

    companion object {
        fun decode(words: FloatArray?): CompanionState? =
            words?.takeIf { it.size == 160 && it[0] == 1f && it[1] in 1f..6f && it[1] % 1 == 0f && it[3].isFinite() }
                ?.let(::CompanionState)
    }
}
