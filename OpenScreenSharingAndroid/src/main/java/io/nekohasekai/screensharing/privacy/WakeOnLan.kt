package io.nekohasekai.screensharing.privacy

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress

internal object WakeOnLan {
    private val syntax = Regex("([0-9a-fA-F]{2}[:-]){5}[0-9a-fA-F]{2}|[0-9a-fA-F]{12}")

    fun packet(input: String): ByteArray? {
        val value = input.trim()
        if (!syntax.matches(value)) return null
        val mac = value.replace(":", "").replace("-", "").chunked(2).map { it.toInt(16).toByte() }
        if (mac.first().toInt() and 1 != 0 || mac.all { it.toInt() == 0 }) return null
        return ByteArray(102) { if (it < 6) (-1).toByte() else mac[it % 6] }
    }

    fun broadcast(ip: ByteArray, prefix: Int): ByteArray? {
        if (ip.size != 4 || prefix !in 1..30) return null
        return ByteArray(4) { index ->
            val hostBits = ((index + 1) * 8 - prefix).coerceIn(0, 8)
            (ip[index].toInt() or ((1 shl hostBits) - 1)).toByte()
        }
    }

    suspend fun send(context: Context, input: String): Boolean = withContext(Dispatchers.IO) {
        val payload = packet(input) ?: return@withContext false
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork ?: return@withContext false
        val capabilities = manager.getNetworkCapabilities(network) ?: return@withContext false
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ||
            !(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        ) return@withContext false
        val address = manager.getLinkProperties(network)?.linkAddresses?.firstOrNull {
            it.address is Inet4Address && it.prefixLength in 1..30
        } ?: return@withContext false
        val destination = broadcast(address.address.address, address.prefixLength) ?: return@withContext false
        DatagramSocket().use { socket ->
            network.bindSocket(socket)
            socket.broadcast = true
            socket.send(DatagramPacket(payload, payload.size, InetAddress.getByAddress(destination), 9))
        }
        true
    }
}
