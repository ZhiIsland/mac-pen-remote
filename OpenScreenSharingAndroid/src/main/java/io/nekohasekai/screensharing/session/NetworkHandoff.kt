package io.nekohasekai.screensharing.session

import android.net.ConnectivityManager
import io.nekohasekai.screensharing.App
import kotlinx.coroutines.delay

/**
 * Only observe changes to the system default. Never bind sockets globally or bypass a VPN.
 * On networks without a system default a LAN route may still work, so keep a bounded delay.
 */
internal object NetworkHandoff {
    private val manager get() = App.instance.getSystemService(ConnectivityManager::class.java)

    fun current(): Long? = try {
        manager?.activeNetwork?.networkHandle
    } catch (_: SecurityException) {
        null
    }

    suspend fun waitBeforeRetry(seconds: Int, activeNetwork: () -> Long? = ::current) {
        val previous = activeNetwork()
        var elapsed = 0
        do {
            delay(500)
            elapsed++
            val network = activeNetwork()
            if (network != null && network != previous) return
            if (network != null && elapsed >= seconds * 2) return
        } while (elapsed < maxOf(16, seconds * 2))
    }
}
