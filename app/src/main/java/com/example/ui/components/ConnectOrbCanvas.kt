package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.data.model.VpnStatus
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldShield
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.TextSecondary

@Composable
fun ConnectPowerOrb(
    status: VpnStatus,
    onToggleClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "orb_pulse")

    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_ring"
    )

    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (status == VpnStatus.CONNECTING) 1100 else 5000,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweep_arc"
    )

    val accentColor by animateColorAsState(
        targetValue = when (status) {
            VpnStatus.CONNECTED -> EmeraldShield
            VpnStatus.CONNECTING -> ElectricCyan
            VpnStatus.ERROR -> CoralError
            else -> ElectricCyan
        },
        animationSpec = spring(),
        label = "orb_accent"
    )

    val actionLabel = when (status) {
        VpnStatus.CONNECTED -> "断开连接"
        VpnStatus.CONNECTING -> "正在握手"
        VpnStatus.DISCONNECTING -> "正在断开"
        VpnStatus.ERROR -> "重新连接"
        VpnStatus.DISCONNECTED -> "点击连接"
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(216.dp)
    ) {
        // Outer animated radar Canvas
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = size.minDimension / 2f

            // Ambient radial glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (status == VpnStatus.CONNECTED) 0.24f else 0.10f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxRadius
                ),
                radius = maxRadius,
                center = center
            )

            // Concentric static track rings
            drawCircle(
                color = ObsidianOutline.copy(alpha = 0.55f),
                radius = maxRadius * 0.86f,
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )
            drawCircle(
                color = ObsidianOutline.copy(alpha = 0.35f),
                radius = maxRadius * 0.98f,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )

            // Active pulsing ripple when connected or connecting
            if (status == VpnStatus.CONNECTED || status == VpnStatus.CONNECTING) {
                val r1 = maxRadius * (0.64f + pulseProgress * 0.34f)
                drawCircle(
                    color = accentColor.copy(alpha = (1f - pulseProgress) * 0.45f),
                    radius = r1,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )

                val p2 = (pulseProgress + 0.5f) % 1f
                val r2 = maxRadius * (0.64f + p2 * 0.34f)
                drawCircle(
                    color = accentColor.copy(alpha = (1f - p2) * 0.32f),
                    radius = r2,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )

                // Rotating telemetry arc
                rotate(degrees = sweepAngle, pivot = center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            0.0f to Color.Transparent,
                            0.72f to Color.Transparent,
                            1.0f to accentColor
                        ),
                        startAngle = 0f,
                        sweepAngle = 110f,
                        useCenter = false,
                        topLeft = Offset(
                            center.x - maxRadius * 0.74f,
                            center.y - maxRadius * 0.74f
                        ),
                        size = androidx.compose.ui.geometry.Size(
                            maxRadius * 1.48f,
                            maxRadius * 1.48f
                        ),
                        style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }
        }

        // Interactive Power Orb button
        val orbGradient = if (status == VpnStatus.CONNECTED) {
            Brush.verticalGradient(
                colors = listOf(Color(0xFF0E4434), Color(0xFF09231C))
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(ObsidianSurfaceHigh, ObsidianSurface)
            )
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(134.dp)
                .clip(CircleShape)
                .background(orbGradient)
                .border(
                    width = 2.dp,
                    color = if (status == VpnStatus.CONNECTED || status == VpnStatus.CONNECTING) {
                        accentColor
                    } else {
                        ObsidianOutline
                    },
                    shape = CircleShape
                )
                .clickable(
                    role = Role.Button,
                    onClick = onToggleClick
                )
                .semantics {
                    contentDescription = actionLabel
                }
                .testTag("vpn_connect_orb_button")
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = if (status == VpnStatus.CONNECTED) {
                        Icons.Rounded.Shield
                    } else {
                        Icons.Rounded.PowerSettingsNew
                    },
                    contentDescription = null,
                    tint = if (status == VpnStatus.DISCONNECTED) ElectricCyan else accentColor,
                    modifier = Modifier.size(40.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (status == VpnStatus.CONNECTED) accentColor else TextSecondary
                )
            }
        }
    }
}
