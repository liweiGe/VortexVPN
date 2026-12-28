package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.local.ProxyNodeEntity
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberLatency
import com.example.ui.theme.CoralError
import com.example.ui.theme.CoralErrorContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldShield
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TelemetryBlueContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProtocolBadge(
    protocol: String,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (protocol.uppercase()) {
        "VLESS" -> ElectricCyanContainer to ElectricCyan
        "VMESS" -> TelemetryBlueContainer to TelemetryBlue
        "TROJAN" -> EmeraldContainer to EmeraldShield
        "SS", "SHADOWSOCKS" -> AmberContainer to AmberLatency
        "HY2", "HYSTERIA2" -> Color(0xFF2B1C44) to Color(0xFFC084FC)
        else -> ObsidianSurfaceHigh to TextSecondary
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Text(
            text = protocol.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun CountryBadge(
    countryCode: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ObsidianSurfaceHigh,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, ObsidianOutline),
        modifier = modifier.size(38.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = countryCode.take(2).uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun LatencyChip(
    latencyMs: Int,
    isTesting: Boolean = false,
    modifier: Modifier = Modifier
) {
    val (text, color, bg) = when {
        isTesting -> Triple("测速中", ElectricCyan, ElectricCyanContainer)
        latencyMs == ProxyNodeEntity.LATENCY_UNTESTED -> Triple("-- ms", TextMuted, ObsidianSurfaceHigh)
        latencyMs == ProxyNodeEntity.LATENCY_TIMEOUT -> Triple("超时", CoralError, CoralErrorContainer)
        latencyMs < 120 -> Triple("${latencyMs}ms", EmeraldShield, EmeraldContainer)
        latencyMs < 280 -> Triple("${latencyMs}ms", AmberLatency, AmberContainer)
        else -> Triple("${latencyMs}ms", CoralError, CoralErrorContainer)
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun VortexEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    primaryActionLabel: String? = null,
    primaryActionTag: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp)
    ) {
        Surface(
            color = ElectricCyanContainer.copy(alpha = 0.5f),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.25f)),
            modifier = Modifier.size(64.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (primaryActionLabel != null && onPrimaryAction != null) {
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onPrimaryAction,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.then(
                    if (primaryActionTag != null) Modifier.testTag(primaryActionTag) else Modifier
                )
            ) {
                Text(text = primaryActionLabel, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

fun formatSpeed(bytesPerSec: Long): String {
    val v = bytesPerSec.coerceAtLeast(0L).toDouble()
    return when {
        v >= 1024 * 1024 -> String.format(Locale.US, "%.2f MB/s", v / (1024 * 1024))
        v >= 1024 -> String.format(Locale.US, "%.1f KB/s", v / 1024)
        else -> "${bytesPerSec.coerceAtLeast(0L)} B/s"
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 0L) return "--"
    val v = bytes.toDouble()
    return when {
        v >= 1024.0 * 1024.0 * 1024.0 -> String.format(Locale.US, "%.2f GB", v / (1024.0 * 1024.0 * 1024.0))
        v >= 1024.0 * 1024.0 -> String.format(Locale.US, "%.1f MB", v / (1024.0 * 1024.0))
        v >= 1024.0 -> String.format(Locale.US, "%.1f KB", v / 1024.0)
        else -> "$bytes B"
    }
}

fun formatDuration(elapsedMs: Long): String {
    if (elapsedMs <= 0L) return "00:00:00"
    val totalSec = elapsedMs / 1000L
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

fun formatTimestampShort(timestampMs: Long): String {
    if (timestampMs <= 0L) return "尚未更新"
    val sdf = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
    return sdf.format(Date(timestampMs))
}

fun formatExpireDate(expireSec: Long): String {
    if (expireSec <= 0L) return "长期有效"
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    return sdf.format(Date(expireSec * 1000L))
}

fun formatLogTime(timestampMs: Long): String {
    val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    return sdf.format(Date(timestampMs))
}
