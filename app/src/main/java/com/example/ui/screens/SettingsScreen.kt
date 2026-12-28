package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.LogLevel
import com.example.ui.components.formatLogTime
import com.example.ui.theme.AmberLatency
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.EmeraldShield
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianOutlineSubtle
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.TextMuted
import com.example.ui.viewmodel.VortexUiState

@Composable
fun SettingsScreen(
    uiState: VortexUiState,
    onSetDns: (String) -> Unit,
    onSetMtu: (Int) -> Unit,
    onSetIpv6: (Boolean) -> Unit,
    onSetAutoPing: (Boolean) -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings = uiState.settings
    val scrollState = rememberScrollState()
    var showCustomDnsDialog by remember { mutableStateOf(false) }

    val dnsPresets = listOf("1.1.1.1", "8.8.8.8", "223.5.5.5", "9.9.9.9")
    val mtuPresets = listOf(1280, 1420, 1500)

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column {
            Text(
                text = "隧道设置",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "自定义 TUN 接口参数与实时运行日志",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // DNS & MTU Configuration Card
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
            border = BorderStroke(1.dp, ObsidianOutline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Dns,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "上游 DNS 服务器",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = { showCustomDnsDialog = true },
                        modifier = Modifier.testTag("custom_dns_button")
                    ) {
                        Text("自定义", color = ElectricCyan)
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    dnsPresets.forEach { preset ->
                        val selected = settings.dnsServer == preset
                        FilterChip(
                            selected = selected,
                            onClick = { onSetDns(preset) },
                            label = { Text(preset, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricCyanContainer,
                                selectedLabelColor = ElectricCyan
                            )
                        )
                    }
                }

                if (settings.dnsServer !in dnsPresets) {
                    Text(
                        text = "当前自定义 DNS：${settings.dnsServer}",
                        style = MaterialTheme.typography.bodySmall,
                        color = ElectricCyan
                    )
                }

                HorizontalDivider(color = ObsidianOutlineSubtle)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "TUN MTU 字节大小",
                        style = MaterialTheme.typography.titleSmall
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    mtuPresets.forEach { mtu ->
                        FilterChip(
                            selected = settings.mtu == mtu,
                            onClick = { onSetMtu(mtu) },
                            label = { Text("$mtu B", style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricCyanContainer,
                                selectedLabelColor = ElectricCyan
                            )
                        )
                    }
                }

                HorizontalDivider(color = ObsidianOutlineSubtle)

                SettingToggleRow(
                    title = "启用 IPv6 隧道地址",
                    subtitle = "为 TUN 接口分配 fd00:233::2/126 并路由 IPv6",
                    checked = settings.ipv6Enabled,
                    onCheckedChange = onSetIpv6,
                    testTag = "ipv6_toggle"
                )

                HorizontalDivider(color = ObsidianOutlineSubtle)

                SettingToggleRow(
                    title = "更新订阅后自动测速",
                    subtitle = "拉取订阅链接后自动并发执行 TCP 握手测速",
                    checked = settings.autoPingOnSync,
                    onCheckedChange = onSetAutoPing,
                    testTag = "auto_ping_toggle"
                )
            }
        }

        // Live Diagnostic Logs Console
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
            border = BorderStroke(1.dp, ObsidianOutline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = EmeraldShield,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "实时运行日志 (${uiState.logs.size})",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            val dumped = uiState.logs.joinToString("\n") { entry ->
                                "${formatLogTime(entry.timestampMs)} [${entry.tag}] ${entry.message}"
                            }
                            if (dumped.isNotBlank()) {
                                copyTextToClipboard(context, "VortexVPN Logs", dumped)
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "复制全部日志",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onClearLogs,
                        modifier = Modifier.testTag("clear_logs_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "清空日志",
                            tint = CoralError,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Surface(
                    color = ObsidianVoid,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ObsidianOutlineSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (uiState.logs.isEmpty()) {
                        Text(
                            text = "暂无日志事件。添加订阅、测速或启动 VPN 隧道后将在此实时输出。",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            modifier = Modifier.padding(14.dp)
                        )
                    } else {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            uiState.logs.takeLast(35).reversed().forEach { entry ->
                                val tagColor = when (entry.level) {
                                    LogLevel.SUCCESS -> EmeraldShield
                                    LogLevel.WARN -> AmberLatency
                                    LogLevel.ERROR -> CoralError
                                    LogLevel.INFO -> ElectricCyan
                                }
                                Text(
                                    text = "${formatLogTime(entry.timestampMs)} [${entry.tag}] ${entry.message}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tagColor
                                )
                            }
                        }
                    }
                }
            }
        }

        // Engine Architecture Card
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceHigh.copy(alpha = 0.7f)),
            border = BorderStroke(1.dp, ObsidianOutline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(22.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "VortexVPN · Xray-core 原生 TUN 引擎",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "内置 Xray-core (libv2ray) 原生内核并直连 Android VpnService TUN 句柄，真实转发设备 TCP/UDP/DNS 流量；完整支持 VLESS (XTLS-Vision / Reality)、Trojan、VMess、Shadowsocks、Hysteria2 协议与端到端 Google 延迟测速。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }

    if (showCustomDnsDialog) {
        var dnsInput by remember { mutableStateOf(settings.dnsServer) }
        AlertDialog(
            onDismissRequest = { showCustomDnsDialog = false },
            containerColor = ObsidianSurface,
            title = { Text("自定义 DNS 地址") },
            text = {
                OutlinedTextField(
                    value = dnsInput,
                    onValueChange = { dnsInput = it },
                    label = { Text("IPv4 DNS 地址") },
                    placeholder = { Text("例如 1.1.1.1 或 119.29.29.29") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetDns(dnsInput)
                        showCustomDnsDialog = false
                    },
                    enabled = dnsInput.trim().matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan)
                ) {
                    Text("应用", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDnsDialog = false }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = ElectricCyan
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}
