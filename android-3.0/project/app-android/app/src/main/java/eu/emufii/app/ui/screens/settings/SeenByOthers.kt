package eu.emufii.app.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.profile.Profile
import eu.emufii.app.profile.playerDisplayName
import eu.emufii.app.ui.components.Avatar
import androidx.compose.foundation.layout.padding
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.socket

@Composable
internal fun SeenByOthers(name: String, photo: java.io.File?) {
    val dark = LocalEmufiiDarkTheme.current
    // What friends get: invisible reads as offline to them, so the preview says so.
    val status = eu.emufii.app.ui.components.ownStatus()
    val online = if (status == eu.emufii.app.profile.OnlineStatus.INVISIBLE) MaterialTheme.colorScheme.onSurfaceVariant
        else eu.emufii.app.ui.components.statusInk(status)
    val displayName = playerDisplayName(name.ifBlank { Profile.DEFAULT_NAME })
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .socket(ROW_SHAPE, dark)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Avatar(name = displayName, imageFile = photo, size = 40.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                displayName,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                stringResource(
                    when (status) {
                        eu.emufii.app.profile.OnlineStatus.ONLINE -> R.string.friends_online
                        eu.emufii.app.profile.OnlineStatus.AWAY -> R.string.status_away
                        eu.emufii.app.profile.OnlineStatus.INVISIBLE -> R.string.friends_offline
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = online
            )
        }
        if (status != eu.emufii.app.profile.OnlineStatus.INVISIBLE) eu.emufii.app.ui.components.StatusMark(status, Modifier.size(10.dp))
    }
}
