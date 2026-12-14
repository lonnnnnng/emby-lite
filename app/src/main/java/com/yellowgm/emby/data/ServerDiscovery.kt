package com.yellowgm.emby.data

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Emby answers a plain-text UDP broadcast on port 7359, so discovering LAN servers
 * needs no mDNS stack.
 */
object ServerDiscovery {

    data class DiscoveredServer(val name: String, val address: String, val id: String?)

    private const val PORT = 7359
    private const val PROBE = "who is EmbyServer?"

    suspend fun find(timeoutMs: Int = 3000): List<DiscoveredServer> = withContext(Dispatchers.IO) {
        val results = mutableListOf<DiscoveredServer>()
        val lock = WifiManager.MulticastLock::class.java
        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 600
                val payload = PROBE.toByteArray()
                // Broadcast on every interface so multi-homed devices still find the server.
                runCatching { InetAddress.getAllByName("255.255.255.255") }
                    .getOrNull()
                    ?.forEach { addr ->
                        runCatching {
                            socket.send(DatagramPacket(payload, payload.size, addr, PORT))
                        }
                    }
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    val buffer = ByteArray(2048)
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val body = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    parse(body, packet.address?.hostAddress)?.let { server ->
                        if (results.none { it.id == server.id && it.address == server.address }) {
                            results += server
                        }
                    }
                }
            }
        }
        results
    }

    private fun parse(body: String, address: String?): DiscoveredServer? {
        val name = Regex("\"Name\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1)
            ?: return null
        val id = Regex("\"Id\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1)
        val url = Regex("\"Address\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1)
        val base = url?.trimEnd('/') ?: address?.let { "http://$it:8096" } ?: return null
        return DiscoveredServer(name = name, address = base, id = id)
    }

    /** Legacy helper kept for callers that held a multicast lock themselves. */
    fun multicastLockClass(): Class<*> = WifiManager.MulticastLock::class.java
}
