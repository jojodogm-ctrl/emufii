package eu.emufii.app.audio

import android.content.Context
import androidx.core.content.edit

/** The process-wide mixer, stored next to the other settings. */
object Mixer {

    @Volatile private var instance: VolumeMixer? = null

    fun get(context: Context): VolumeMixer =
        instance ?: synchronized(this) {
            instance ?: VolumeMixer(PrefsMixerStore(context.applicationContext)).also { instance = it }
        }


}

private class PrefsMixerStore(context: Context) : MixerStore {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(): Map<MixerChannel, ChannelLevel> =
        MixerChannel.entries.mapNotNull { channel ->
            val key = channel.name.lowercase()
            if (!prefs.contains("$key$PERCENT")) return@mapNotNull null
            val percent = prefs.getInt("$key$PERCENT", ChannelLevel.DEFAULT_PERCENT).coerceIn(0, 100)
            channel to ChannelLevel(percent, prefs.getBoolean("$key$MUTED", false))
        }.toMap()

    override fun save(levels: Map<MixerChannel, ChannelLevel>) = prefs.edit {
        levels.forEach { (channel, level) ->
            val key = channel.name.lowercase()
            putInt("$key$PERCENT", level.percent)
            putBoolean("$key$MUTED", level.muted)
        }
    }

    private companion object {
        const val PREFS = "emufii_mixer"
        const val PERCENT = "_percent"
        const val MUTED = "_muted"
    }
}
