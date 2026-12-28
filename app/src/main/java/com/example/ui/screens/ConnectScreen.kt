package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.PerAppProxyMode
import com.example.data.model.RoutingMode
import com.example.data.model.VpnStatus
import com.example.ui.components.ConnectPowerOrb
import com.example.ui.components.CountryBadge
import com.example.ui.components.LatencyChip
import com.example.ui.components.ProtocolBadge
import com.example.ui.components.SpeedSparklineCanvas
import com.example.ui.components.formatBytes
import com.example.ui.components.formatDuration
import com.example.ui.components.formatSpeed
import com.example.ui.theme.CoralError
import com.example.ui.theme.CoralErrorContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldShield
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.TextMuted
import com.example.ui.viewmodel.VortexUiState
import kotlinx.coroutines.delay

@Composable
fun ConnectScreen(
    uiState: VortexUiState,
    onToggleConnection: () -> Unit,
    onVerifyGoogle: () -> Unit,
    onOpenNodes: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onSelectRoutingMode: (RoutingMode) -> Unit,
    onSelectFastestNode: () -> Unit,
    onOpenPerAppProxy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val runtime = uiState.runtime
    val selectedNode = uiState.selectedNode
    val scrollState = rememberScrollState()

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(runtime.status, runtime.connectedSinceMs) {
        if (runtime.status == VpnStatus.CONNECTED && runtime.connectedSinceMs > 0L) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val elapsedMs = if (runtime.status == VpnStatus.CONNECTED && runtime.connectedSinceMs > 0L) {
        (nowMs - runtime.connectedSinceMs).coerceAtLeast(0L)
    } else {
        0L
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "VortexVPN",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${uiState.subscriptions.size} 个订阅 · ${uiState.allNodes.size} 个节点",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusPill(status = runtime.status)
        }

        // Hero Connect Orb Card with generated tunnel mesh background
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
            border = BorderStroke(
                1.dp,
                when (runtime.status) {
                    VpnStatus.CONNECTED -> EmeraldShield.copy(alpha = 0.45f)
                    VpnStatus.CONNECTING -> ElectricCyan.copy(alpha = 0.45f)
                    VpnStatus.ERROR -> CoralError.copy(alpha = 0.45f)
                    else -> ObsidianOutline
                }
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(312.dp)
            ) {
                val previewPainter = if (LocalInspectionMode.current) {
                    painterResource(R.drawable.img_tunnel_mesh_1798427217724)
                } else {
                    null
                }
                AsyncImage(
                    model = R.drawable.img_tunnel_mesh_1798427217724,
                    contentDescription = "网络拓扑网格背景",
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(312.dp)
                        .alpha(if (runtime.status == VpnStatus.CONNECTED) 0.42f else 0.24f)
                )

                // Dark vignette overlay for crisp contrast
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    ObsidianVoid.copy(alpha = 0.35f),
                                    ObsidianSurface.copy(alpha = 0.55f),
                                    ObsidianSurface.copy(alpha = 0.92f)
                                )
                            )
                        )
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    Text(
                        text = if (runtime.status == VpnStatus.CONNECTED) {
                            formatDuration(elapsedMs)
                        } else if (runtime.status == VpnStatus.CONNECTING) {
                            "TUN 接口初始化中…"
                        } else {
                            "准备建立加密隧道"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = MaterialTheme.typography.bodySmall.fontFamily,
                        color = if (runtime.status == VpnStatus.CONNECTED) {
                            EmeraldShield
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    ConnectPowerOrb(
                        status = runtime.status,
                        onToggleClick = onToggleConnection
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    val subText = when {
                        runtime.errorMessage != null -> runtime.errorMessage
                        runtime.status == VpnStatus.CONNECTED && runtime.googleCheckMs > 0L ->
                            "Xray 隧道已生效 · Google 响应 ${runtime.googleCheckMs}ms · DNS ${uiState.settings.dnsServer}"
                        runtime.status == VpnStatus.CONNECTED && runtime.isCheckingGoogle ->
                            "Xray 隧道已建立 · 正在验证 Google 连通性…"
                        runtime.status == VpnStatus.CONNECTED ->
                            "Xray 隧道运行中 · MTU ${uiState.settings.mtu} · DNS ${uiState.settings.dnsServer}"
                        else -> "模式：${uiState.settings.routingMode.title} · DNS ${uiState.settings.dnsServer}"
                    }
                    Text(
                        text = subText,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            runtime.errorMessage != null -> CoralError
                            runtime.status == VpnStatus.CONNECTED && runtime.googleCheckMs > 0L -> EmeraldShield
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Selected Node Quick Switcher Card
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
            border = BorderStroke(1.dp, ObsidianOutline),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .clickable(
                    onClick = if (selectedNode != null) onOpenNodes else onOpenSubscriptions
                )
                .testTag("selected_node_card")
        ) {
            if (selectedNode != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    CountryBadge(countryCode = selectedNode.countryCode)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = selectedNode.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            ProtocolBadge(protocol = selectedNode.protocol)
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "${selectedNode.server}:${selectedNode.port}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    LatencyChip(latencyMs = selectedNode.latencyMs)
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "切换节点",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Surface(
                        color = ElectricCyanContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.RssFeed,
                                contentDescription = null,
                                tint = ElectricCyan
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "尚未配置代理节点",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "点击添加订阅链接或导入节点",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "前往订阅",
                        tint = ElectricCyan
                    )
                }
            }
        }

        // Routing Mode Segmented Card
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
            border = BorderStroke(1.dp, ObsidianOutline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "分流模式",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = uiState.settings.routingMode.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    RoutingMode.entries.forEach { mode ->
                        val isSelected = uiState.settings.routingMode == mode
                        Surface(
                            color = if (isSelected) ElectricCyanContainer else ObsidianSurfaceHigh,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) ElectricCyan else ObsidianOutline
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectRoutingMode(mode) }
                                .testTag("routing_mode_${mode.name.lowercase()}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = mode.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isSelected) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val perAppLabel = when (uiState.settings.perAppMode) {
                        PerAppProxyMode.ALL_APPS -> "分应用: 全部"
                        PerAppProxyMode.ALLOW_LIST -> "仅代理 ${uiState.settings.perAppPackages.size} 个应用"
                        PerAppProxyMode.BYPASS_LIST -> "绕过 ${uiState.settings.perAppPackages.size} 个应用"
                    }
                    Surface(
                        color = if (uiState.settings.perAppMode == PerAppProxyMode.ALLOW_LIST) {
                            EmeraldContainer
                        } else {
                            ObsidianSurfaceHigh
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            1.dp,
                            if (uiState.settings.perAppMode == PerAppProxyMode.ALLOW_LIST) {
                                EmeraldShield.copy(alpha = 0.5f)
                            } else {
                                ObsidianOutline
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenPerAppProxy)
                            .testTag("connect_per_app_chip")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Apps,
                                contentDescription = null,
                                tint = if (uiState.settings.perAppMode == PerAppProxyMode.ALLOW_LIST) {
                                    EmeraldShield
                                } else {
                                    ElectricCyan
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = perAppLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (uiState.settings.perAppMode == PerAppProxyMode.ALLOW_LIST) {
                                    EmeraldShield
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        color = ObsidianSurfaceHigh,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ObsidianOutline),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            val badgeText = buildString {
                                append(if (uiState.geoAssetsStatus.isReady) "Geo完整库" else "内置CN分流")
                                if (runtime.activeNetworkLabel.isNotBlank() && runtime.status == VpnStatus.CONNECTED) {
                                    append(" · ")
                                    append(runtime.activeNetworkLabel)
                                }
                            }
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.geoAssetsStatus.isReady) EmeraldShield else TextMuted,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Live Throughput & Telemetry Sparkline Card
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
            border = BorderStroke(1.dp, ObsidianOutline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "实时流量监控",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(
                                enabled = runtime.status == VpnStatus.CONNECTED && !runtime.isCheckingGoogle,
                                onClick = onVerifyGoogle
                            )
                            .testTag("verify_google_chip")
                    ) {
                        Surface(
                            color = when {
                                runtime.status != VpnStatus.CONNECTED -> ObsidianSurfaceHigh
                                runtime.googleCheckMs > 0L -> EmeraldContainer
                                runtime.googleCheckMs == com.example.data.model.VpnRuntimeState.GOOGLE_CHECK_FAILED -> CoralErrorContainer
                                else -> ElectricCyanContainer
                            },
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            val chipText = when {
                                runtime.status != VpnStatus.CONNECTED -> "Xray-core 就绪"
                                runtime.isCheckingGoogle -> "验证 Google 中…"
                                runtime.googleCheckMs > 0L -> "Google ${runtime.googleCheckMs}ms ↻"
                                runtime.googleCheckMs == com.example.data.model.VpnRuntimeState.GOOGLE_CHECK_FAILED -> "Google 不可达 ↻"
                                else -> "验证 Google ↻"
                            }
                            val chipColor = when {
                                runtime.status != VpnStatus.CONNECTED -> TextMuted
                                runtime.googleCheckMs > 0L -> EmeraldShield
                                runtime.googleCheckMs == com.example.data.model.VpnRuntimeState.GOOGLE_CHECK_FAILED -> CoralError
                                else -> ElectricCyan
                            }
                            Text(
                                text = chipText,
                                style = MaterialTheme.typography.labelMedium,
                                color = chipColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MetricBox(
                        icon = Icons.Rounded.ArrowDownward,
                        label = "下行速率",
                        value = formatSpeed(runtime.downloadSpeedBps),
                        subValue = "累计 ${formatBytes(runtime.totalDownloadBytes)}",
                        accent = ElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                    MetricBox(
                        icon = Icons.Rounded.ArrowUpward,
                        label = "上行速率",
                        value = formatSpeed(runtime.uploadSpeedBps),
                        subValue = "累计 ${formatBytes(runtime.totalUploadBytes)}",
                        accent = EmeraldShield,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                SpeedSparklineCanvas(samples = runtime.speedHistory)
            }
        }

        // Quick Actions Row
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = onSelectFastestNode,
                border = BorderStroke(1.dp, ObsidianOutline),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("quick_select_fastest_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = EmeraldShield,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "优选节点", maxLines = 1)
            }

            OutlinedButton(
                onClick = onOpenSubscriptions,
                border = BorderStroke(1.dp, ObsidianOutline),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("quick_open_subscriptions_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Dns,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "订阅管理", maxLines = 1)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun StatusPill(status: VpnStatus) {
    val (label, dotColor, bgColor) = when (status) {
        VpnStatus.CONNECTED -> Triple("已连接", EmeraldShield, EmeraldContainer)
        VpnStatus.CONNECTING -> Triple("连接中", ElectricCyan, ElectricCyanContainer)
        VpnStatus.DISCONNECTING -> Triple("断开中", ElectricCyan, ElectricCyanContainer)
        VpnStatus.ERROR -> Triple("异常", CoralError, CoralErrorContainer)
        VpnStatus.DISCONNECTED -> Triple("未连接", TextMuted, ObsidianSurfaceHigh)
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.35f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = dotColor
            )
        }
    }
}

@Composable
private fun MetricBox(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    subValue: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ObsidianSurfaceHigh,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = MaterialTheme.typography.bodySmall.fontFamily,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = subValue,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                maxLines = 1
            )
        }
    }
}
