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
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.data.model.PerAppProxyMode
import com.example.ui.components.formatBytes
import com.example.ui.components.formatLogTime
import com.example.ui.theme.AmberLatency
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.EmeraldContainer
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
    onSetDomesticDns: (String) -> Unit,
    onSetMtu: (Int) -> Unit,
    onSetIpv6: (Boolean) -> Unit,
    onSetAutoPing: (Boolean) -> Unit,
    onSetAutoFailover: (Boolean) -> Unit,
    onSetNetworkRecovery: (Boolean) -> Unit,
    onOpenPerAppDialog: () -> Unit,
    onApplyGoogleSuitePreset: () -> Unit,
    onUpdateGeoAssets: () -> Unit,
    onClearCertCache: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings = uiState.settings
    val geoStatus = uiState.geoAssetsStatus
    val scrollState = rememberScrollState()
    var showCustomDnsDialog by remember { mutableStateOf(false) }

    val dnsPresets = listOf("1.1.1.1", "8.8.8.8", "9.9.9.9")
    val domesticDnsPresets = listOf("223.5.5.5", "119.29.29.29")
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
                text = "分应用代理、Geo 规则库、热更新与实时运行日志",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Per-App Proxy & Google Suite Anti-Leak Protection Card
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
                        imageVector = Icons.Rounded.Apps,
                        contentDescription = null,
                        tint = EmeraldShield,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "分应用代理 · Google 防送中保护",
                        style = MaterialTheme.typography.titleSmall
                    )
                }

                val perAppSummary = when (settings.perAppMode) {
                    PerAppProxyMode.ALL_APPS -> "当前：全部应用走隧道（配合智能分流自动直连国内域名）"
                    PerAppProxyMode.ALLOW_LIST -> "当前：白名单模式 · 仅 ${settings.perAppPackages.size} 个选中应用经海外节点出站"
                    PerAppProxyMode.BYPASS_LIST -> "当前：绕过模式 · 已排除 ${settings.perAppPackages.size} 个国内应用直连"
                }
                Text(
                    text = perAppSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = onApplyGoogleSuitePreset,
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldContainer),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_google_preset_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = EmeraldShield,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("一键 Google 专属", color = EmeraldShield, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = onOpenPerAppDialog,
                        border = BorderStroke(1.dp, ObsidianOutline),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_open_per_app_button")
                    ) {
                        Text("自选应用列表", maxLines = 1)
                    }
                }
            }
        }

        // GeoSite / GeoIP Rule Database Card
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
            border = BorderStroke(1.dp, ObsidianOutline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Geo 分流规则库 (GeoSite / GeoIP)",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = if (geoStatus.isReady) EmeraldContainer else ElectricCyanContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (geoStatus.isReady) "完整库已就绪" else "内置规则",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (geoStatus.isReady) EmeraldShield else ElectricCyan,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                Text(
                    text = if (geoStatus.isReady) {
                        "geosite.dat (${formatBytes(geoStatus.geositeSizeBytes)}) · geoip.dat (${formatBytes(geoStatus.geoipSizeBytes)})，智能分流已启用 geosite:cn / geoip:cn / geosite:google"
                    } else {
                        "当前已内置微信/淘宝/高德/B站等高频国内直连与 Google 强制代理规则；下载完整 Loyalsoldier Geo 库可实现全量国内外精准分流。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedButton(
                    onClick = onUpdateGeoAssets,
                    enabled = !uiState.isUpdatingGeoAssets,
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("update_geo_assets_button")
                ) {
                    if (uiState.isUpdatingGeoAssets) {
                        CircularProgressIndicator(
                            color = ElectricCyan,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("正在下载 geosite.dat 与 geoip.dat…", color = ElectricCyan)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (geoStatus.isReady) "更新 GeoSite / GeoIP 规则库" else "一键下载完整 Geo 分流库",
                            color = ElectricCyan
                        )
                    }
                }
            }
        }

        // DNS, MTU & Resilience Configuration Card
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
                        text = "海外代理 DNS（防污染）",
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
                        FilterChip(
                            selected = settings.dnsServer == preset,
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
                        text = "当前自定义海外 DNS：${settings.dnsServer}",
                        style = MaterialTheme.typography.bodySmall,
                        color = ElectricCyan
                    )
                }

                Text(
                    text = "国内直连 DNS（智能分流时解析国内域名）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    domesticDnsPresets.forEach { preset ->
                        FilterChip(
                            selected = settings.domesticDnsServer == preset,
                            onClick = { onSetDomesticDns(preset) },
                            label = { Text(preset, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldContainer,
                                selectedLabelColor = EmeraldShield
                            )
                        )
                    }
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
                    title = "切网自动无感恢复",
                    subtitle = "Wi-Fi 与 5G 切换或息屏唤醒后自动更新底层网络并探测重建",
                    checked = settings.networkRecoveryEnabled,
                    onCheckedChange = onSetNetworkRecovery,
                    testTag = "network_recovery_toggle"
                )

                HorizontalDivider(color = ObsidianOutlineSubtle)

                SettingToggleRow(
                    title = "故障自动切换备用节点",
                    subtitle = "Google 连通性检测失败时自动切换至延迟最低的健康备用节点",
                    checked = settings.autoFailoverEnabled,
                    onCheckedChange = onSetAutoFailover,
                    testTag = "auto_failover_toggle"
                )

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
                    subtitle = "拉取订阅链接后自动并发执行 Xray 代理延迟测速",
                    checked = settings.autoPingOnSync,
                    onCheckedChange = onSetAutoPing,
                    testTag = "auto_ping_toggle"
                )

                HorizontalDivider(color = ObsidianOutlineSubtle)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = AmberLatency,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "重置证书指纹与 DNS 缓存",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "节点更换证书或解析异常时清除本地 TOFU 缓存",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(
                        onClick = onClearCertCache,
                        modifier = Modifier.testTag("clear_cert_cache_button")
                    ) {
                        Text("清除", color = AmberLatency)
                    }
                }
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
                        text = "VortexVPN · 独立 :vpn 进程 + Xray-core 原生 TUN",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "采用独立 :vpn 守护进程运行 Xray-core (v26.12.22)，支持国内外智能分流、分应用白名单防送中、切网自动恢复与故障转移；配置修改实时热重载生效。",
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
            title = { Text("自定义海外 DNS 地址") },
            text = {
                OutlinedTextField(
                    value = dnsInput,
                    onValueChange = { dnsInput = it },
                    label = { Text("IPv4 DNS 地址") },
                    placeholder = { Text("例如 1.1.1.1 或 8.8.4.4") },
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
