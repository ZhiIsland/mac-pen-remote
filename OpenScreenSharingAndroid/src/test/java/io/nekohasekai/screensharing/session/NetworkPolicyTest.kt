package io.nekohasekai.screensharing.session

import io.nekohasekai.screensharing.model.NetworkConfiguration
import io.nekohasekai.screensharing.model.NetworkQuality
import io.nekohasekai.screensharing.model.SessionQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkPolicyTest {
    private val policy = NetworkPolicy(NetworkMode.Auto)

    @Test fun transientSpikeIsIgnoredAndSustainedCongestionRecoversSlowly() {
        repeat(2) { policy.sample(250.0, null, 25.0, 23.0, false) }
        assertFalse(policy.constrained)
        policy.sample(20.0, 0.07, 25.0, 20.0, false)
        assertTrue(policy.constrained)
        assertEquals(24, policy.updateRate(120))
        assertEquals(SessionQuality.Adaptive, policy.quality(SessionQuality.Full))
        repeat(11) { policy.sample(24.0, 0.0, 24.0, 24.0, false) }
        assertTrue(policy.constrained)
        policy.sample(24.0, 0.0, 24.0, 24.0, false)
        assertFalse(policy.constrained)
        assertEquals(120, policy.updateRate(120))
        assertEquals(SessionQuality.Full, policy.quality(SessionQuality.Full))
    }

    @Test fun idleDesktopNeverTriggersRefresh() {
        repeat(180) { assertFalse(policy.sample(10.0, null, 0.0, 0.0, false)) }
        assertFalse(policy.constrained)
    }

    @Test fun droppedPresentationRequestsOneRefreshThenCoolsDown() {
        repeat(2) { assertFalse(policy.sample(30.0, null, 25.0, 0.0, false)) }
        assertTrue(policy.sample(30.0, null, 25.0, 0.0, false))
        repeat(14) { assertFalse(policy.sample(30.0, null, 25.0, 0.0, false)) }
        assertTrue(policy.sample(30.0, null, 25.0, 0.0, false))
    }

    @Test fun lostStreamAfterInputCanRequestRefreshWithoutIncomingFrames() {
        repeat(2) {
            policy.noteInteraction()
            assertFalse(policy.sample(null, null, 0.0, 0.0, false))
        }
        assertFalse(policy.sample(null, null, 0.0, 0.0, false))
        assertTrue(policy.sample(null, null, 0.0, 0.0, false))
        repeat(30) { assertFalse(policy.sample(null, null, 0.0, 0.0, false)) }
    }

    @Test fun backgroundOrNewFramesCancelOldStallEvidence() {
        repeat(2) { policy.sample(null, null, 15.0, 0.0, false) }
        policy.resetSamples()
        assertFalse(policy.sample(null, null, 15.0, 0.0, false))
        assertFalse(policy.sample(null, null, 15.0, 12.0, false))
        assertFalse(policy.sample(null, null, 15.0, 0.0, false))
    }

    @Test fun unavailableTelemetryIsNotEvidenceOfRecovery() {
        repeat(3) { policy.sample(null, 0.07, null, null, false) }
        repeat(30) { assertFalse(policy.sample(null, null, null, null, false)) }
        assertTrue(policy.constrained)
    }

    @Test fun profilesPreserveLowerEndpointCapsAndNegotiationModes() {
        val internet = NetworkConfiguration(NetworkQuality.Internet, true, 7)
        assertEquals(7_000_000L, NetworkMode.Smooth.configure(internet).maximumBitrate)
        assertEquals(5_000_000L, NetworkMode.Saver.configure(internet).maximumBitrate)
        val core = NetworkConfiguration(NetworkQuality.Internet)
        assertEquals(core, NetworkMode.Saver.configure(core))
        val lan = NetworkConfiguration()
        assertEquals(lan, NetworkMode.Auto.configure(lan))
        assertEquals(lan, NetworkMode.Office.configure(lan))
        assertEquals(12_000_000L, NetworkMode.Smooth.configure(lan).maximumBitrate)
        assertEquals(5_000_000L, NetworkMode.Saver.configure(lan).maximumBitrate)
    }

    @Test fun updateRateNeverExceedsThePhysicalDisplay() {
        assertEquals(15, NetworkPolicy(NetworkMode.Saver).updateRate(120))
        assertEquals(30, NetworkPolicy(NetworkMode.Office).updateRate(120))
        assertEquals(60, NetworkPolicy(NetworkMode.Smooth).updateRate(120))
        for (mode in NetworkMode.entries) assertEquals(10, NetworkPolicy(mode).updateRate(10))
    }
}
