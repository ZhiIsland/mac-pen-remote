package io.nekohasekai.screensharing.sessionui

import androidx.compose.ui.geometry.Offset

/** Relative pen travel in view pixels. Re-entry keeps the remote cursor at its last target. */
internal class PrecisionMotion {
    private var last: Offset? = null

    fun reset() {
        last = null
    }

    fun move(position: Offset, cursor: Offset): Offset {
        val previous = last
        last = position
        return if (previous == null) cursor else cursor + (position - previous) * 0.2f
    }
}
