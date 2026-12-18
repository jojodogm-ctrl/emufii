package eu.emufii.app.update

import android.content.Context
import eu.emufii.app.util.DeviceSecret
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class PreviewAccess(context: Context) {
    private val token = DeviceSecret(context, "preview_updates", "emufii_preview_updates")
    private val configured = MutableStateFlow(token.saved)
    val saved = configured.asStateFlow()

    fun read(): String? = token.read().ifEmpty { null }

    @Synchronized
    fun write(value: String): Boolean {
        if (!token.write(value)) return false
        configured.value = value.isNotEmpty()
        return true
    }
}
