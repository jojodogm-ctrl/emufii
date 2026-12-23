package eu.emufii.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.compat.CompatCheck
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.retro.LinkMode
import eu.emufii.app.retro.LinkRoom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class LinkHostChoice(val rom: Rom, val private: Boolean, val carousel: Rom?)

@Composable
internal fun LinkRoomPicker(
    rom: Rom,
    library: RomsRepository,
    onHost: (LinkRoom?, Rom?) -> Unit,
    onDismiss: () -> Unit,
) {
    val db = CompatCheck.warmed()
    val host = db.linkGame(rom.console, rom.productCode) ?: return
    val partners by produceState<List<Rom>?>(null, rom.uri) {
        value = if (host.save == null) emptyList() else withContext(Dispatchers.IO) {
            try {
                library.cachedOrScan().flatMap { it.dumps }
                    .filter { it.console == rom.console && db.linkGame(rom.console, it.productCode)?.let(host::tradesWith) == true }
                    .distinctBy { it.productCode }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
    val carts = listOf(rom) + partners.orEmpty()
    val options = LinkRoom.choices(host, carts.mapNotNull { db.linkGame(it.console, it.productCode) })
    PadDialog(
        title = stringResource(R.string.retro_link_title),
        onDismiss = onDismiss,
        panelDetail = rom.displayName,
        actions = { GhostButton(stringResource(R.string.common_cancel), onClick = onDismiss) },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PadDialogText(rom.displayName)
            if (host.multiPak) {
                val label = if (host.single) R.string.link_multi else R.string.link_cable_fresh
                GhostButton(stringResource(label), onClick = { onHost(null, null) }, fillWidth = true)
            }
            if (host.single) PadDialogText(stringResource(R.string.link_single_info))
            if (host.save != null) PadDialogText(stringResource(R.string.link_trade_info))
            for (room in options) {
                val label = when (room.mode) {
                    LinkMode.SINGLE -> stringResource(R.string.link_single)
                    LinkMode.WIRELESS -> stringResource(R.string.link_wireless_fresh)
                    LinkMode.TRADE -> stringResource(R.string.link_trade_cable, room.guest.name)
                    LinkMode.WIRELESS_TRADE -> stringResource(R.string.link_trade_radio, room.guest.name)
                }
                GhostButton(label, onClick = {
                    val partner = if (room.mode.trade) carts.first { it.productCode == room.guest.id } else null
                    onHost(room, partner)
                }, fillWidth = true)
            }
            if (host.save != null && partners == null) PadDialogText(stringResource(R.string.retro_loading))
        }
    }
}
