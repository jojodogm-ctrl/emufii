package eu.emufii.app.artwork

import android.content.Context
import eu.emufii.app.util.DeviceSecret

internal class IiDbKey(context: Context) {
    private val key = DeviceSecret(context, "iidb_account", "emufii_iidb")

    fun read(): String = key.read()
    fun write(value: String): Boolean = key.write(value)
}
