package io.nekohasekai.screensharing.sessionui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.nekohasekai.screensharing.model.AppSettings
import io.nekohasekai.screensharing.model.RemoteProtocol
import io.nekohasekai.screensharing.session.NetworkPreferences
import io.nekohasekai.screensharing.session.SessionController
import io.nekohasekai.screensharing.session.SessionPhase
import io.nekohasekai.screensharing.settings.label
import java.util.Locale

@Composable
internal fun NetworkStatus(controller: SessionController, modifier: Modifier = Modifier) {
    if (!NetworkPreferences.overlay || AppSettings.showsDebugInfo || controller.phase != SessionPhase.Connected) return
    val figures = controller.debugInfo.figures ?: return
    val rtt = figures.networkMilliseconds?.times(2)
    val latency = rtt?.let { "%.0f ms".format(Locale.ROOT, it) } ?: "—"
    val fps = figures.shownPerSecond?.let { "%.0f fps".format(Locale.ROOT, it) } ?: "—"
    val bitrate = figures.bitsPerSecond?.let { "%.2f Mb/s".format(Locale.ROOT, it / 1e6) } ?: "—"
    val loss = figures.loss?.let { " · %.1f%%".format(Locale.ROOT, it * 100) }.orEmpty()
    val mode = if (controller.route.remoteProtocol == RemoteProtocol.Vnc) stringResource(controller.networkMode.label) + " · " else ""
    val transport = if (controller.isVideo) "HP" else controller.route.remoteProtocol.rawValue.uppercase(Locale.ROOT)
    Text(
        "$mode$transport · RTT $latency · $fps\n$bitrate$loss",
        modifier.padding(8.dp).background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(8.dp)).padding(7.dp, 4.dp),
        color = if ((rtt ?: 0.0) >= 180 || (figures.loss ?: 0.0) >= 0.04) Color(0xffffbd66) else Color.White,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    )
}
