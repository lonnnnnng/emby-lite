package com.yellowgm.emby.ui.player

import android.net.TrafficStats
import android.os.BatteryManager
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.ui.theme.AppTextStyles
import kotlinx.coroutines.delay
import java.util.Date
import java.util.Locale

private data class PlayerStatus(
    val time: String = "",
    val battery: Int? = null,
    val bytesPerSecond: Long? = null,
)

@Composable
internal fun PlayerStatusBar(
    showTime: Boolean,
    showSpeed: Boolean,
    showBattery: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val status by produceState(PlayerStatus(), context, showSpeed, showBattery) {
        val battery = if (showBattery) context.getSystemService(BatteryManager::class.java) else null
        val timeFormat = DateFormat.getTimeFormat(context)
        val uid = context.applicationInfo.uid
        var lastRx = if (showSpeed) TrafficStats.getUidRxBytes(uid) else -1L
        var lastSample = SystemClock.elapsedRealtime()
        while (true) {
            val now = SystemClock.elapsedRealtime()
            val received = if (showSpeed) TrafficStats.getUidRxBytes(uid) else -1L
            // long：只计本应用接收量，避免其他应用下载让播放器的缓冲速度看起来偏高。
            val rate = if (now > lastSample && lastRx >= 0 && received >= lastRx) {
                (received - lastRx) * 1_000 / (now - lastSample)
            } else {
                null
            }
            value = PlayerStatus(
                time = timeFormat.format(Date()),
                battery = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                    ?.takeIf { it in 0..100 },
                bytesPerSecond = rate,
            )
            lastRx = received
            lastSample = now
            delay(1_000)
        }
    }

    BoxWithConstraints(
        modifier = modifier.background(
            Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.66f), Color.Transparent)),
        ),
    ) {
        val clockAlignment = if (maxWidth < 360.dp) Alignment.TopStart else Alignment.TopCenter
        if (showTime) StatusText(status.time, Modifier.align(clockAlignment).padding(top = 2.dp))
        Row(
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (showSpeed) StatusText(formatNetworkRate(status.bytesPerSecond))
            if (showBattery) StatusText(
                status.battery?.let { "$it%" } ?: "—",
                Modifier.semantics { contentDescription = status.battery?.let { "电量 $it%" } ?: "电量未知" },
            )
            if (showBattery) Canvas(Modifier.size(width = 15.dp, height = 8.dp)) {
                val stroke = 1.dp.toPx()
                val bodyWidth = size.width - 3.dp.toPx()
                val tint = PlayerHudColors.primary
                drawRoundRect(
                    tint, Offset(stroke / 2, stroke / 2),
                    Size(bodyWidth - stroke, size.height - stroke),
                    CornerRadius(stroke), style = Stroke(stroke),
                )
                drawRoundRect(
                    tint, Offset(bodyWidth + stroke, size.height * 0.30f),
                    Size(stroke, size.height * 0.40f), CornerRadius(stroke),
                )
                val level = status.battery ?: 0
                if (level > 0) {
                    drawRoundRect(
                        tint, Offset(stroke * 2, stroke * 2),
                        Size((bodyWidth - stroke * 4) * level / 100, size.height - stroke * 4),
                        CornerRadius(stroke / 2),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusText(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier, color = PlayerHudColors.primary,
        style = AppTextStyles.diagnostic, fontFamily = FontFamily.Monospace, maxLines = 1,
    )
}

private fun formatNetworkRate(rate: Long?): String = when {
    rate == null -> "—/s"
    rate < 1_000 -> "${rate} B/s"
    rate < 1_000_000 -> String.format(Locale.ROOT, "%.1f KB/s", rate / 1_000.0)
    else -> String.format(Locale.ROOT, "%.1f MB/s", rate / 1_000_000.0)
}
