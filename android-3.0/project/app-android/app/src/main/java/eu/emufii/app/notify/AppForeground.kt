package eu.emufii.app.notify

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AppForeground {
    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    private val _launcherVisible = MutableStateFlow(false)
    val launcherVisible: StateFlow<Boolean> = _launcherVisible.asStateFlow()
    private val _launcherShown = MutableStateFlow(false)
    val launcherShown: StateFlow<Boolean> = _launcherShown.asStateFlow()
    private val embeddedVisible=mutableSetOf<Any>()
    private val embeddedShown=mutableSetOf<Any>()
    @Synchronized fun set(value: Boolean) {
        _launcherVisible.value = value
        _visible.value = value || embeddedVisible.isNotEmpty()
    }
    @Synchronized fun embedded(owner:Any,resumed:Boolean?=null,started:Boolean?=null) {
        resumed?.let {if(it)embeddedVisible.add(owner)else embeddedVisible.remove(owner)}
        started?.let {if(it)embeddedShown.add(owner)else embeddedShown.remove(owner)}
        _visible.value=_launcherVisible.value||embeddedVisible.isNotEmpty()
        _shown.value=_launcherShown.value||embeddedShown.isNotEmpty()
    }

    private val _shown = MutableStateFlow(false)

    /**
     * Started rather than resumed: a system dialog over Emufii (a permission, the VPN's consent) pauses the activity
     * while it stays on screen, and the rear panel tied to [visible] went dark until the dialog was answered.
     */
    val shown: StateFlow<Boolean> = _shown.asStateFlow()

    @Synchronized fun setShown(value: Boolean) {
        _launcherShown.value = value
        _shown.value = value || embeddedShown.isNotEmpty()
    }
}
