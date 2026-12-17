package io.nekohasekai.screensharing.session

import io.nekohasekai.screensharing.model.NetworkConfiguration
import io.nekohasekai.screensharing.model.NetworkQuality
import io.nekohasekai.screensharing.model.Persisted
import io.nekohasekai.screensharing.model.SessionQuality
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer

@Serializable
internal enum class NetworkMode {
    Auto,
    Office,
    Smooth,
    Saver,
    ;

    // AVConference negotiates these on connect. Respect a lower user-selected internet ceiling.
    fun configure(endpoint: NetworkConfiguration): NetworkConfiguration {
        val ceiling = when (this) {
            Auto, Office -> return endpoint
            Smooth -> 12
            Saver -> 5
        }
        if (endpoint.usesCoreDevice) return endpoint
        val limit = if (endpoint.quality == NetworkQuality.Internet) minOf(endpoint.bandwidthMbps, ceiling) else ceiling
        return NetworkConfiguration(NetworkQuality.Internet, internetHighDefinition = true, internetBandwidthMbps = limit)
    }

    fun quality(saved: SessionQuality): SessionQuality = when (this) {
        Auto -> saved
        Office -> SessionQuality.Full
        Smooth, Saver -> SessionQuality.Adaptive
    }
}

internal object NetworkPreferences {
    var mode: NetworkMode by Persisted("penNetworkMode", serializer(), NetworkMode.Auto)
    var overlay: Boolean by Persisted("penNetworkOverlay", serializer(), false)
    var recovery: Boolean by Persisted("penNetworkRecovery", serializer(), true)
}

/** One sample per second. Silence alone is normal for a static desktop. */
internal class NetworkPolicy(val mode: NetworkMode) {
    private var troubled = 0
    private var healthy = 0
    private var stalled = 0
    private var cooldown = 0
    private var interacted = false
    private var unanswered = 0
    var constrained = false
        private set

    fun updateRate(displayRate: Int): Int {
        val limit = when (mode) {
            NetworkMode.Auto -> if (constrained) 24 else displayRate
            NetworkMode.Office -> 30
            NetworkMode.Smooth -> if (constrained) 30 else 60
            NetworkMode.Saver -> 15
        }
        return minOf(displayRate, limit)
    }

    fun quality(saved: SessionQuality): SessionQuality =
        if (mode == NetworkMode.Auto && constrained) SessionQuality.Adaptive else mode.quality(saved)

    fun noteInteraction() {
        interacted = true
    }

    fun resetSamples() {
        interacted = false
        unanswered = 0
        troubled = 0
        healthy = 0
        stalled = 0
    }

    /** True requests a single non-destructive keyframe/full refresh. */
    fun sample(rtt: Double?, loss: Double?, ready: Double?, shown: Double?, videoLoss: Boolean): Boolean {
        val incoming = (ready ?: 0.0) > 0.0
        // Two distinct seconds of interaction without a presented frame can indicate a
        // completely stalled stream. Only request a refresh; a click can legitimately do nothing.
        if (shown != 0.0) unanswered = 0 else if (interacted) unanswered++
        interacted = false
        val missing = shown == 0.0 && (incoming || videoLoss || unanswered >= 2)
        if (cooldown > 0) cooldown--
        stalled = if (missing) stalled + 1 else 0
        val bad = (rtt ?: 0.0) >= 180 || (loss ?: 0.0) >= 0.04 || videoLoss ||
            (ready != null && ready >= 10 && shown != null && shown < ready * 0.65)
        val good = !bad && (rtt != null || loss != null || incoming) &&
            (rtt ?: 0.0) < 110 && (loss ?: 0.0) < 0.01
        troubled = if (bad) troubled + 1 else 0
        healthy = if (good) healthy + 1 else 0
        if (troubled >= 3) constrained = true
        if (healthy >= 12) constrained = false
        if (stalled < 3 || cooldown > 0) return false
        cooldown = 15
        unanswered = 0
        stalled = 0
        return true
    }
}
