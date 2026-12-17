package io.nekohasekai.screensharing.settings

import androidx.compose.foundation.clickable
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.nekohasekai.screensharing.R
import io.nekohasekai.screensharing.app.ChoiceDialog
import io.nekohasekai.screensharing.app.ListGroup
import io.nekohasekai.screensharing.app.SectionFooter
import io.nekohasekai.screensharing.app.SectionHeader
import io.nekohasekai.screensharing.app.SwitchRow
import io.nekohasekai.screensharing.app.groupItemColors
import io.nekohasekai.screensharing.session.NetworkMode
import io.nekohasekai.screensharing.session.NetworkPreferences

internal val NetworkMode.label: Int
    get() = when (this) {
        NetworkMode.Auto -> R.string.pen_net_auto
        NetworkMode.Office -> R.string.pen_net_office
        NetworkMode.Smooth -> R.string.pen_net_smooth
        NetworkMode.Saver -> R.string.pen_net_saver
    }

@Composable
internal fun NetworkSettings() {
    var choosing by remember { mutableStateOf(false) }
    SectionHeader(stringResource(R.string.pen_net_section))
    ListGroup {
        ListItem(
            headlineContent = { Text(stringResource(R.string.pen_net_mode)) },
            supportingContent = { Text(stringResource(NetworkPreferences.mode.label)) },
            colors = groupItemColors(),
            modifier = Modifier.clickable { choosing = true },
        )
        SwitchRow(stringResource(R.string.pen_net_overlay), NetworkPreferences.overlay, { NetworkPreferences.overlay = it })
        SwitchRow(stringResource(R.string.pen_net_recovery), NetworkPreferences.recovery, { NetworkPreferences.recovery = it })
    }
    SectionFooter(stringResource(R.string.pen_net_hint))
    if (choosing) {
        ChoiceDialog(
            stringResource(R.string.pen_net_mode),
            NetworkMode.entries.map { it to stringResource(it.label) },
            NetworkPreferences.mode,
            onSelect = {
                NetworkPreferences.mode = it
                choosing = false
            },
            onDismiss = { choosing = false },
        )
    }
}
