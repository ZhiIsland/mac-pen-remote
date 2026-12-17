package io.nekohasekai.screensharing.sessionui

internal object PenCalibration {
    /** Ignore lift-off and isolated peaks. Use the upper quartile of a deliberate stroke. */
    fun stroke(samples: List<Float>): Float? {
        val valid = samples.filter { it.isFinite() && it > 0f && it <= 1f }.sorted()
        if (valid.size < 5) return null
        return valid[(valid.lastIndex * 3) / 4]
    }

    fun usable(light: Float, firm: Float): Boolean = light >= 0f && firm <= 1f && firm - light >= 0.08f

    fun normalize(raw: Float, light: Float, firm: Float): Float =
        if (usable(light, firm)) ((raw - light) / (firm - light)).coerceIn(0f, 1f) else raw
}
