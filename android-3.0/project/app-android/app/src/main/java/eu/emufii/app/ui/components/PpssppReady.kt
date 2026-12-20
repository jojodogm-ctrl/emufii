package eu.emufii.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import eu.emufii.app.library.Console
import eu.emufii.app.library.EmulatorPick
import eu.emufii.app.psp.PpssppConfigStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The SAF walk is not main-thread work: answer cheaply first, then correct. */
@Composable
fun rememberPpssppReady(): Boolean {
    val context = LocalContext.current
    val config = remember(context) { PpssppConfigStore(context) }
    val ready by produceState(initialValue = config.rootUri() != null, config) {
        value = withContext(Dispatchers.IO) { config.isReady() }
    }
    return ready
}

/** DS local wireless only runs on the Emufii Edition of WatermelonDS (or its dev build). */
@Composable
fun rememberDsEditionPicked(): Boolean {
    val context = LocalContext.current
    var installed by remember(context) { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        installed = EmulatorPick.packageFor(context, Console.DS) != null
        onPauseOrDispose { }
    }
    return installed
}
