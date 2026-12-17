package io.nekohasekai.screensharing.sessionui

import kotlin.math.abs

internal fun adjacentDisplay(current: Int, count: Int, dx: Float, dy: Float): Int? {
    if (count < 2 || abs(dx) < 72f || abs(dx) < abs(dy) * 1.5f) return null
    if (current !in 0 until count) return if (dx < 0f) 0 else count - 1
    return (current + count + if (dx < 0f) 1 else -1) % count
}
