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

    internal data class DiagnosticLookup(
        val addresses: List<InetAddress>,
        val resolver: String,
        val wasCached: Boolean,
        val usedDohFallback: Boolean,
    )

    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val at: Long,
        val resolver: String,
        val usedDohFallback: Boolean,
    )

    private data class DohEndpoint(val name: String, val urlTemplate: String)

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val systemFailedUntil = ConcurrentHashMap<String, Long>()

    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val endpoints = listOf(
        DohEndpoint("阿里 DNS over HTTPS", "https://dns.alidns.com/resolve?name=%s&type=A"),
        DohEndpoint("Cloudflare DNS over HTTPS", "https://cloudflare-dns.com/dns-query?name=%s&type=A"),
    )

    override fun lookup(hostname: String): List<InetAddress> = lookupWithDiagnostics(hostname).addresses

    /** long：登录诊断复用正式 DNS 结果，并区分系统解析、DoH 回退及缓存命中。 */
    internal fun lookupWithDiagnostics(hostname: String): DiagnosticLookup {
        cache[hostname]?.let { entry ->
            if (System.currentTimeMillis() - entry.at < CACHE_TTL_MS) {
                return DiagnosticLookup(
                    addresses = entry.addresses,
                    resolver = entry.resolver,
                    wasCached = true,
                    usedDohFallback = entry.usedDohFallback,
                )
            }
        }

        val systemSkip = systemFailedUntil[hostname]?.let { it > System.currentTimeMillis() } == true
        if (!systemSkip) {
            runCatching { InetAddress.getAllByName(hostname) }
                .onSuccess { found ->
                    val addresses = found.toList()
                    remember(hostname, addresses, "系统 DNS", usedDohFallback = false)
                    return DiagnosticLookup(
                        addresses = addresses,
                        resolver = "系统 DNS",
                        wasCached = false,
                        usedDohFallback = false,
                    )
                }
                .onFailure { systemFailedUntil[hostname] = System.currentTimeMillis() + SYSTEM_FAIL_MEMO_MS }
        }

        val viaDoh = resolveWithDoh(hostname)
        if (viaDoh != null) {
            remember(hostname, viaDoh.second, viaDoh.first, usedDohFallback = true)
            return DiagnosticLookup(
                addresses = viaDoh.second,
                resolver = viaDoh.first,
                wasCached = false,
                usedDohFallback = true,
            )
        }
        throw UnknownHostException("系统 DNS 与 DNS over HTTPS 均无法解析 $hostname")
    }

    private fun remember(hostname: String, addresses: List<InetAddress>, resolver: String, usedDohFallback: Boolean) {
        cache[hostname] = CacheEntry(addresses, System.currentTimeMillis(), resolver, usedDohFallback)
        if (!usedDohFallback) systemFailedUntil.remove(hostname)
    }

    private fun resolveWithDoh(hostname: String): Pair<String, List<InetAddress>>? {
        for (endpoint in endpoints) {
            val url = endpoint.urlTemplate.format(hostname)
            val request = Request.Builder().url(url).header("Accept", "application/dns-json").build()
            runCatching {
                dohClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use emptyList()
                    val body = response.body?.string().orEmpty()
                    parseAnswers(body)
                }
            }.onSuccess { found -> if (found.isNotEmpty()) return endpoint.name to found }
        }
        return null
    }

    /** Extracts A records from the JSON DoH answer (data field holds the IPv4 string). */
    private fun parseAnswers(body: String): List<InetAddress> {
        val dataRegex = Regex("\"data\"\\s*:\\s*\"([0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+)\"")
        return dataRegex.findAll(body)
            .mapNotNull { match -> runCatching { InetAddress.getByName(match.groupValues[1]) }.getOrNull() }
            .toList()
    }
}
