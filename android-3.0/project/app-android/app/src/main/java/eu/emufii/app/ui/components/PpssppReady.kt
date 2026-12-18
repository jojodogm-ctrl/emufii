package eu.emufii.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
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
    return androidx.compose.runtime.remember(context) {
        eu.emufii.app.library.EmulatorPick.packageFor(context, eu.emufii.app.library.Console.DS) in
            setOf(eu.emufii.app.wfc.MelonDsPackage.DUALS_EMUFII, eu.emufii.app.wfc.MelonDsPackage.DUALS_DEV)
    }
}
