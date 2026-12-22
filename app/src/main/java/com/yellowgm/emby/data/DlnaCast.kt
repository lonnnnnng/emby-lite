package com.yellowgm.emby.data

import android.content.Context
import android.net.wifi.WifiManager
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.Proxy
import java.net.SocketTimeoutException
import java.util.Locale
import kotlin.math.abs
import java.util.concurrent.TimeUnit

internal data class DlnaDevice(
    val name: String,
    val service: String,
    val controlUrl: HttpUrl,
    val playSpeeds: List<String> = listOf("1"),
)

internal enum class DlnaSeekOutcome { CONFIRMED, DEFERRED, UNCONFIRMED }

internal data class DlnaSeekConfirmation(val outcome: DlnaSeekOutcome, val positionSeconds: Long?)

// long：接收端只回报整秒位置，五秒容差可吸收应答延迟，同时避免把未执行的跳转算作成功。
internal fun dlnaPositionMatches(actual: Long?, target: Long): Boolean =
    actual != null && abs(actual - target) <= 5

// long：接收端重启后可能把空会话报告为 1 秒，断线前的位置应保留到重新投送确认。
internal fun shouldRetainDlnaPositionAfterReconnect(connectionWasLost: Boolean, previous: Long?, actual: Long): Boolean =
    connectionWasLost && previous != null && actual + 5 < previous

// long：DLNA 速度值使用整数或有理数字符串，按设备 SCPD 原值发送并以一位小数呈现给用户。
internal fun dlnaSpeedLabel(speed: String): String? {
    val parts = speed.split('/')
    val numerator = parts.firstOrNull()?.toFloatOrNull() ?: return null
    val denominator = parts.getOrNull(1)?.toFloatOrNull() ?: 1f
    if (denominator == 0f || parts.size > 2) return null
    val value = numerator / denominator
    return value.takeIf { it.isFinite() && it > 0f && it <= 8f }
        ?.let { "${String.format(Locale.ROOT, "%.1f", it)}x" }
}

// long：只向用户暴露渲染器在 AVTransport SCPD 明确声明的正向倍速，未声明时退回标准 1x。
internal fun parseDlnaPlaySpeeds(scpd: String): List<String> {
    val stateVariable = Regex("(?is)<(?:[\\w.-]+:)?stateVariable\\b[^>]*>(.*?)</(?:[\\w.-]+:)?stateVariable>")
        .findAll(scpd)
        .firstOrNull { block ->
            Regex("(?is)<(?:[\\w.-]+:)?name\\b[^>]*>\\s*TransportPlaySpeed\\s*</(?:[\\w.-]+:)?name>")
                .containsMatchIn(block.groupValues[1])
        }?.groupValues?.get(1) ?: return listOf("1")
    val valuesBlock = Regex("(?is)<(?:[\\w.-]+:)?allowedValueList\\b[^>]*>(.*?)</(?:[\\w.-]+:)?allowedValueList>")
        .find(stateVariable)?.groupValues?.get(1) ?: return listOf("1")
    val advertised = Regex("(?is)<(?:[\\w.-]+:)?allowedValue\\b[^>]*>\\s*([^<]+?)\\s*</(?:[\\w.-]+:)?allowedValue>")
        .findAll(valuesBlock)
        .map { it.groupValues[1].trim() }
        .filter { dlnaSpeedLabel(it) != null }
        .distinct()
        .toList()
    return (listOf("1") + advertised).distinctBy { dlnaSpeedLabel(it) }
}

internal fun isDlnaPlayingState(state: String?): Boolean = state == "PLAYING" || state == "TRANSITIONING"

internal object DlnaCast {
    private const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:"
    private val http = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(3, TimeUnit.SECONDS)
        .build()

    suspend fun find(context: Context): List<DlnaDevice> = withContext(Dispatchers.IO) {
        val descriptions = linkedSetOf<HttpUrl>()
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val lock = wifi?.createMulticastLock("emby-dlna")?.apply { setReferenceCounted(false) }
        try {
            lock?.acquire()
            MulticastSocket().use { socket ->
                socket.soTimeout = 300
                socket.timeToLive = 2
                val destination = InetAddress.getByName("239.255.255.250")
                for (service in listOf("urn:schemas-upnp-org:device:MediaRenderer:1", AV_TRANSPORT + "1")) {
                    val search = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n" +
                        "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $service\r\n\r\n").toByteArray()
                    socket.send(DatagramPacket(search, search.size, destination, 1900))
                }
                val deadline = SystemClock.elapsedRealtime() + 2600
                while (SystemClock.elapsedRealtime() < deadline && descriptions.size < 12) {
                    ensureActive()
                    val packet = DatagramPacket(ByteArray(4096), 4096)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val address = packet.address.hostAddress
                    val location = String(packet.data, 0, packet.length).lineSequence()
                        .firstOrNull { it.substringBefore(':').equals("location", ignoreCase = true) }
                        ?.substringAfter(':')?.trim()?.toHttpUrlOrNull()
                    // long：SSDP 响应可能来自任意设备，描述地址必须属于响应方，不能借发现请求访问其他主机。
                    if (location != null && location.host == address && location.username.isEmpty() && location.password.isEmpty()) {
                        descriptions.add(location)
                    }
                }
            }
        } finally {
            if (lock?.isHeld == true) lock.release()
        }
        coroutineScope {
            descriptions.map { description -> async { runCatching { readDevice(description) }.getOrNull() } }.awaitAll()
                .filterNotNull().distinctBy { it.controlUrl }.sortedBy { it.name }
        }
    }

    private fun readDevice(description: HttpUrl): DlnaDevice? {
        http.newCall(Request.Builder().url(description).build()).execute().use { response ->
            if (!response.isSuccessful) return null
            val parser = parser(response.peekBody(128 * 1024).string())
            var name = ""
            var service = ""
            var control = ""
            var scpd = ""
            var inService = false
            while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG) when (parser.name) {
                    "friendlyName" -> if (name.isBlank()) name = parser.nextText()
                    "service" -> { service = ""; control = ""; scpd = ""; inService = true }
                    "serviceType" -> if (inService) service = parser.nextText()
                    "controlURL" -> if (inService) control = parser.nextText()
                    "SCPDURL" -> if (inService) scpd = parser.nextText()
                }
                if (parser.eventType == XmlPullParser.END_TAG && parser.name == "service") {
                    inService = false
                    if (service.startsWith(AV_TRANSPORT) && service.substringAfterLast(':').toIntOrNull() != null && control.isNotBlank()) {
                        val endpoint = description.resolve(control)?.takeIf {
                            it.host == description.host && it.username.isEmpty() && it.password.isEmpty()
                        } ?: return null
                        val playSpeeds = description.resolve(scpd)?.takeIf {
                            it.host == description.host && it.username.isEmpty() && it.password.isEmpty()
                        }?.let(::readPlaySpeeds) ?: listOf("1")
                        return DlnaDevice(name.ifBlank { description.host }, service, endpoint, playSpeeds)
                    }
                }
                parser.next()
            }
        }
        return null
    }

    suspend fun start(device: DlnaDevice, url: String, title: String, mime: String) {
        val metadata = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"0\" parentID=\"0\" restricted=\"1\"><dc:title>${escape(title)}</dc:title>" +
            "<upnp:class>object.item.videoItem</upnp:class>" +
            "<res protocolInfo=\"http-get:*:${escape(mime)}:*\">${escape(url)}</res></item></DIDL-Lite>"
        send(device, "SetAVTransportURI", "CurrentURI" to url, "CurrentURIMetaData" to metadata)
        play(device)
    }

    suspend fun play(device: DlnaDevice, speed: String = "1") =
        send(device, "Play", "Speed" to speed)
    suspend fun pause(device: DlnaDevice) = send(device, "Pause")
    suspend fun stop(device: DlnaDevice) = send(device, "Stop")
    suspend fun seek(device: DlnaDevice, seconds: Long) = send(device, "Seek", "Unit" to "REL_TIME",
        "Target" to String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60))

    suspend fun seekAndConfirm(device: DlnaDevice, seconds: Long): DlnaSeekConfirmation {
        val state = try {
            transportState(device)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        val paused = state == "PAUSED_PLAYBACK"
        var actual: Long? = null
        val waits = if (paused) listOf(500L, 750L) else listOf(350L, 600L, 900L)
        for ((index, waitMs) in waits.withIndex()) {
            // long：部分接收端会先确认 Seek，再等播放管线更新位置，回读后再更新面板可避免假成功。
            seek(device, seconds)
            delay(waitMs)
            actual = position(device)
            if (dlnaPositionMatches(actual, seconds)) {
                return DlnaSeekConfirmation(DlnaSeekOutcome.CONFIRMED, actual)
            }
            if (paused) break
            if (index == waits.lastIndex) break
        }
        return DlnaSeekConfirmation(
            if (paused) DlnaSeekOutcome.DEFERRED else DlnaSeekOutcome.UNCONFIRMED,
            actual,
        )
    }

    suspend fun seekForResume(device: DlnaDevice, seconds: Long) {
        val deadline = SystemClock.elapsedRealtime() + 12_000L
        var lastFailure: Exception? = null
        var attempt = 0
        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                if (dlnaPositionMatches(position(device), seconds)) return
                seek(device, seconds)
                delay(500)
                val actual = position(device)
                if (dlnaPositionMatches(actual, seconds)) return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                lastFailure = failure
            }
            // long：电视盒子打开直连文件可能比 SOAP 指令应答慢，短重试窗会把成功续播误报成失败。
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining > 0) delay(minOf(if (attempt++ == 0) 300L else 700L, remaining))
        }
        throw IllegalStateException("接收端未能跳转到续播位置", lastFailure)
    }

    suspend fun transportState(device: DlnaDevice): String? {
        val parser = parser(send(device, "GetTransportInfo"))
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "CurrentTransportState") {
                return parser.nextText()
            }
            parser.next()
        }
        return null
    }

    suspend fun position(device: DlnaDevice): Long? {
        val parser = parser(send(device, "GetPositionInfo"))
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "RelTime") {
                val chunks = parser.nextText().substringBefore('.').split(':').mapNotNull { it.toLongOrNull() }
                return chunks.takeIf { it.size == 3 }?.let { (h, m, s) -> h * 3600 + m * 60 + s }
            }
            parser.next()
        }
        return null
    }

    private fun readPlaySpeeds(scpd: HttpUrl): List<String> = try {
        http.newCall(Request.Builder().url(scpd).build()).execute().use { response ->
            if (response.isSuccessful) parseDlnaPlaySpeeds(response.peekBody(128 * 1024).string()) else listOf("1")
        }
    } catch (_: Exception) {
        listOf("1")
    }

    private suspend fun send(device: DlnaDevice, action: String, vararg params: Pair<String, String>): String =
        withContext(Dispatchers.IO) {
            val args = params.joinToString("") { (key, value) -> "<$key>${escape(value)}</$key>" }
            val envelope = """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$action xmlns:u="${device.service}"><InstanceID>0</InstanceID>$args</u:$action></s:Body></s:Envelope>"""
            val request = Request.Builder().url(device.controlUrl)
                .header("SOAPACTION", "\"${device.service}#$action\"")
                .post(envelope.toRequestBody("text/xml; charset=utf-8".toMediaType())).build()
            http.newCall(request).execute().use {
                check(it.isSuccessful) { "设备未接受指令（HTTP ${it.code}）" }
                it.peekBody(32 * 1024).string()
            }
        }

    private fun escape(value: String) = value.replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")

    private fun parser(text: String): XmlPullParser {
        require(!text.contains("<!DOCTYPE", ignoreCase = true)) { "设备描述格式无效" }
        return XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
            .apply { setInput(StringReader(text)) }
    }
}
