package com.yellowgm.emby.data

import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Resolver that falls back to DNS-over-HTTPS when the system resolver fails or is
 * poisoned. Public Emby servers are often unreachable on carriers/ISPs that break
 * plain DNS for their hostname, which otherwise surfaces as an unexplained timeout.
 */
object SmartDns : Dns {

    private const val CACHE_TTL_MS = 5 * 60_000L
    private const val SYSTEM_FAIL_MEMO_MS = 120_000L

    private data class CacheEntry(val addresses: List<InetAddress>, val at: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val systemFailedUntil = ConcurrentHashMap<String, Long>()

    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val endpoints = listOf(
        "https://dns.alidns.com/resolve?name=%s&type=A",
        "https://cloudflare-dns.com/dns-query?name=%s&type=A",
    )

    override fun lookup(hostname: String): List<InetAddress> {
        cache[hostname]?.let { entry ->
            if (System.currentTimeMillis() - entry.at < CACHE_TTL_MS) return entry.addresses
        }

        val systemSkip = systemFailedUntil[hostname]?.let { it > System.currentTimeMillis() } == true
        if (!systemSkip) {
            runCatching { InetAddress.getAllByName(hostname) }
                .onSuccess { found ->
                    remember(hostname, found.toList())
                    return found.toList()
                }
                .onFailure { systemFailedUntil[hostname] = System.currentTimeMillis() + SYSTEM_FAIL_MEMO_MS }
        }

        val viaDoh = resolveWithDoh(hostname)
        if (viaDoh.isNotEmpty()) {
            remember(hostname, viaDoh)
            return viaDoh
        }
        throw UnknownHostException("无法解析 $hostname")
    }

    private fun remember(hostname: String, addresses: List<InetAddress>) {
        cache[hostname] = CacheEntry(addresses, System.currentTimeMillis())
        systemFailedUntil.remove(hostname)
    }

    private fun resolveWithDoh(hostname: String): List<InetAddress> {
        for (template in endpoints) {
            val url = template.format(hostname)
            val request = Request.Builder().url(url).header("Accept", "application/dns-json").build()
            runCatching {
                dohClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use emptyList()
                    val body = response.body?.string().orEmpty()
                    parseAnswers(body)
                }
            }.onSuccess { found -> if (found.isNotEmpty()) return found }
        }
        return emptyList()
    }

    /** Extracts A records from the JSON DoH answer (data field holds the IPv4 string). */
    private fun parseAnswers(body: String): List<InetAddress> {
        val dataRegex = Regex("\"data\"\\s*:\\s*\"([0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+)\"")
        return dataRegex.findAll(body)
            .mapNotNull { match -> runCatching { InetAddress.getByName(match.groupValues[1]) }.getOrNull() }
            .toList()
    }
}
