package io.nekohasekai.screensharing.sessionui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.nekohasekai.screensharing.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal class PenRing(val location: Offset, val labels: List<String>, val select: (Int?) -> Unit)

internal fun ringCenters(center: Offset, radius: Float, count: Int): List<Offset> =
    List(count) { index ->
        val angle = 2 * PI * index / count - PI / 2
        center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * radius
    } + center

@Composable
internal fun PenRingOverlay(ring: PenRing, dismiss: () -> Unit) {
    BackHandler(onBack = dismiss)
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        val size = minOf(76.dp, maxWidth / 3.3f, maxHeight / 3.3f)
        val diameter = with(density) { size.toPx() }
        val margin = diameter * 1.65f
        val center = Offset(
            ring.location.x.coerceIn(margin, maxOf(margin, constraints.maxWidth - margin)),
            ring.location.y.coerceIn(margin, maxOf(margin, constraints.maxHeight - margin)),
        )
        val labels = ring.labels + stringResource(R.string.pen_more)
        val points = ringCenters(center, diameter * 1.12f, ring.labels.size)
        var active by remember(ring) { mutableIntStateOf(-1) }
        fun choose(index: Int) {
            if (index < 0) dismiss() else ring.select(index.takeIf { it < ring.labels.size })
        }
        Box(
            Modifier.fillMaxSize().pointerInput(ring, points) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun hit(position: Offset) = points.indexOfFirst { (it - position).getDistance() <= diameter * 0.53f }
                    active = hit(down.position)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed || event.changes.size != 1) break
                        active = hit(change.position)
                        change.consume()
                        if (!change.pressed) {
                            choose(active)
                            break
                        }
                    }
                    active = -1
                }
            },
        ) {
            labels.forEachIndexed { index, label ->
                val position = points[index]
                Surface(
                    modifier = Modifier.offset {
                        IntOffset((position.x - diameter / 2).roundToInt(), (position.y - diameter / 2).roundToInt())
                    }.size(size).semantics { onClick { choose(index); true } },
                    color = when (index) {
                        active -> MaterialTheme.colorScheme.primary
                        labels.lastIndex -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    shape = CircleShape,
                    shadowElevation = 5.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(label, Modifier.padding(5.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
