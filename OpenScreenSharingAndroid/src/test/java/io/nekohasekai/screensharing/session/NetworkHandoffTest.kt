package io.nekohasekai.screensharing.session

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NetworkHandoffTest {
    @Test fun stableRouteRespectsBackoff() = runTest {
        NetworkHandoff.waitBeforeRetry(4) { 1L }
        assertEquals(4_000L, currentTime)
    }

    @Test fun newRouteInterruptsBackoff() = runTest {
        NetworkHandoff.waitBeforeRetry(8) { if (currentTime < 1_000L) 1L else 2L }
        assertEquals(1_000L, currentTime)
    }

    @Test fun offlineGraceIsBoundedForLocalNetworks() = runTest {
        NetworkHandoff.waitBeforeRetry(1) { null }
        assertEquals(8_000L, currentTime)
    }

    @Test fun cancellationDoesNotStartAnotherConnection() = runTest {
        var connected = false
        val retry = launch {
            NetworkHandoff.waitBeforeRetry(8) { 1L }
            connected = true
        }
        runCurrent()
        retry.cancel()
        advanceTimeBy(10_000)
        assertFalse(connected)
    }
}
