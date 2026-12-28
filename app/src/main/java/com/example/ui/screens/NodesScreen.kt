package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ProxyNodeEntity
import com.example.ui.components.CountryBadge
import com.example.ui.components.LatencyChip
import com.example.ui.components.ProtocolBadge
import com.example.ui.components.VortexEmptyState
import com.example.ui.theme.AmberLatency
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricCyanContainer
import com.example.ui.theme.EmeraldShield
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.viewmodel.VortexUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NodesScreen(
    uiState: VortexUiState,
    onSelectNode: (ProxyNodeEntity) -> Unit,
    onPingNode: (ProxyNodeEntity) -> Unit,
    onPingAllVisible: () -> Unit,
    onToggleFavorite: (ProxyNodeEntity) -> Unit,
    onDeleteNode: (Long) -> Unit,
    onImportRawNodes: (String) -> Unit,
    onFilterChange: (Long?) -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleSortByLatency: () -> Unit,
    onGoToSubscriptions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showImportDialog by remember { mutableStateOf(false) }
    var inspectedNode by remember { mutableStateOf<ProxyNodeEntity?>(null) }

    val selectedId = uiState.selectedNode?.id

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(top = 12.dp)
    ) {
        // Header Row
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "节点列表",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "显示 ${uiState.filteredNodes.size} / ${uiState.allNodes.size} 个可用节点",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(
                onClick = onPingAllVisible,
                enabled = !uiState.isTestingLatency,
                modifier = Modifier.testTag("ping_all_nodes_button")
            ) {
                if (uiState.isTestingLatency) {
                    CircularProgressIndicator(
                        color = ElectricCyan,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.NetworkPing,
                        contentDescription = "一键 TCP 测速",
                        tint = ElectricCyan
                    )
                }
            }

            IconButton(
                onClick = onToggleSortByLatency,
                modifier = Modifier.testTag("sort_latency_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Sort,
                    contentDescription = "按延迟排序",
                    tint = if (uiState.sortByLatency) EmeraldShield else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(
                onClick = { showImportDialog = true },
                modifier = Modifier.testTag("import_nodes_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "手动导入节点链接",
                    tint = ElectricCyan
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Search Field
        OutlinedTextField(
            value = uiState.nodeSearchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("搜索节点名称、协议、地区或地址…") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailingIcon = {
                if (uiState.nodeSearchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(
                            imageVector = Icons.Rounded.Clear,
                            contentDescription = "清空搜索"
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("node_search_input")
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Subscription & Category Filter Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = uiState.selectedSubscriptionFilterId == null,
                    onClick = { onFilterChange(null) },
                    label = { Text("全部 (${uiState.allNodes.size})") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricCyanContainer,
                        selectedLabelColor = ElectricCyan
                    )
                )
            }
            item {
                val favCount = uiState.allNodes.count { it.isFavorite }
                FilterChip(
                    selected = uiState.selectedSubscriptionFilterId == VortexUiState.FILTER_FAVORITES,
                    onClick = { onFilterChange(VortexUiState.FILTER_FAVORITES) },
                    label = { Text("收藏 ($favCount)") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricCyanContainer,
                        selectedLabelColor = ElectricCyan
                    )
                )
            }
            val manualCount = uiState.allNodes.count { it.subscriptionId == null }
            if (manualCount > 0) {
                item {
                    FilterChip(
                        selected = uiState.selectedSubscriptionFilterId == VortexUiState.FILTER_MANUAL,
                        onClick = { onFilterChange(VortexUiState.FILTER_MANUAL) },
                        label = { Text("手动导入 ($manualCount)") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricCyanContainer,
                            selectedLabelColor = ElectricCyan
                        )
                    )
                }
            }
            items(uiState.subscriptions, key = { it.id }) { sub ->
                FilterChip(
                    selected = uiState.selectedSubscriptionFilterId == sub.id,
                    onClick = { onFilterChange(sub.id) },
                    label = { Text("${sub.name} (${sub.nodeCount})") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricCyanContainer,
                        selectedLabelColor = ElectricCyan
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (uiState.filteredNodes.isEmpty()) {
            VortexEmptyState(
                icon = Icons.Rounded.TravelExplore,
                title = if (uiState.allNodes.isEmpty()) "还没有节点" else "没有匹配的节点",
                description = if (uiState.allNodes.isEmpty()) {
                    "可以通过订阅链接批量同步节点，或点击右上角「+」直接粘贴 vless:// / vmess:// / trojan:// / ss:// 链接导入。"
                } else {
                    "请尝试更换筛选条件或清空搜索关键词。"
                },
                primaryActionLabel = if (uiState.allNodes.isEmpty()) "添加订阅链接" else "清除筛选",
                primaryActionTag = "nodes_empty_action_button",
                onPrimaryAction = {
                    if (uiState.allNodes.isEmpty()) {
                        onGoToSubscriptions()
                    } else {
                        onFilterChange(null)
                        onSearchChange("")
                    }
                }
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(uiState.filteredNodes, key = { it.id }) { node ->
                    val isSelected = node.id == selectedId
                    val isTesting = node.id in uiState.testingNodeIds
                    NodeCardItem(
                        node = node,
                        isSelected = isSelected,
                        isTesting = isTesting,
                        onSelect = { onSelectNode(node) },
                        onPing = { onPingNode(node) },
                        onToggleFavorite = { onToggleFavorite(node) },
                        onInspect = { inspectedNode = node }
                    )
                }
                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }

    if (showImportDialog) {
        ImportNodesDialog(
            onDismiss = { showImportDialog = false },
            onImport = { raw ->
                onImportRawNodes(raw)
                showImportDialog = false
            }
        )
    }

    inspectedNode?.let { node ->
        ModalBottomSheet(
            onDismissRequest = { inspectedNode = null },
            containerColor = ObsidianSurface
        ) {
            NodeDetailSheetContent(
                node = node,
                onCopyUri = {
                    copyTextToClipboard(context, "Proxy URI", node.rawUri)
                },
                onPing = { onPingNode(node) },
                onDelete = {
                    onDeleteNode(node.id)
                    inspectedNode = null
                }
            )
        }
    }
}

@Composable
private fun NodeCardItem(
    node: ProxyNodeEntity,
    isSelected: Boolean,
    isTesting: Boolean,
    onSelect: () -> Unit,
    onPing: () -> Unit,
    onToggleFavorite: () -> Unit,
    onInspect: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) ElectricCyanContainer.copy(alpha = 0.35f) else ObsidianSurface
        ),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) ElectricCyan else ObsidianOutline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onSelect)
            .testTag("node_item_${node.id}")
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, top = 12.dp, end = 6.dp, bottom = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                CountryBadge(countryCode = node.countryCode)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "当前选中节点",
                                tint = ElectricCyan,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = node.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ProtocolBadge(protocol = node.protocol)
                        if (node.transport.isNotBlank()) {
                            Surface(
                                color = ObsidianSurfaceHigh,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = node.transport.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (node.security.equals("tls", true) || node.security.equals("reality", true)) {
                            Surface(
                                color = ObsidianSurfaceHigh,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = node.security.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldShield,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (node.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = if (node.isFavorite) "取消收藏" else "收藏节点",
                        tint = if (node.isFavorite) AmberLatency else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "${node.server}:${node.port}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onPing)
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                ) {
                    LatencyChip(latencyMs = node.latencyMs, isTesting = isTesting)
                }

                IconButton(onClick = onInspect) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = "查看节点详情",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportNodesDialog(
    onDismiss: () -> Unit,
    onImport: (String) -> Unit
) {
    val context = LocalContext.current
    var rawText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = {
            Text(
                text = "手动导入节点",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "支持单条或多条节点分享链接（VLESS / VMess / Trojan / SS / Hysteria2）、Base64 文本或 Clash YAML 片段。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("节点链接或配置内容") },
                    placeholder = { Text("vless://...\nvmess://...\ntrojan://...") },
                    minLines = 4,
                    maxLines = 7,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("import_nodes_input")
                )
                TextButton(
                    onClick = {
                        val clip = readClipboardText(context)
                        if (clip.isNotBlank()) rawText = clip
                    },
                    modifier = Modifier.testTag("paste_nodes_clipboard_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("从剪贴板粘贴")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onImport(rawText) },
                enabled = rawText.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                modifier = Modifier.testTag("confirm_import_nodes_button")
            ) {
                Text("解析并导入", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun NodeDetailSheetContent(
    node: ProxyNodeEntity,
    onCopyUri: () -> Unit,
    onPing: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .padding(bottom = 28.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CountryBadge(countryCode = node.countryCode)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                ProtocolBadge(protocol = node.protocol)
            }
            LatencyChip(latencyMs = node.latencyMs)
        }

        Surface(
            color = ObsidianSurfaceHigh,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(14.dp)
            ) {
                DetailRow("服务器地址", node.server)
                DetailRow("端口", node.port.toString())
                DetailRow("传输协议", node.transport.ifBlank { "tcp" })
                if (node.security.isNotBlank()) DetailRow("加密/TLS", node.security)
                if (node.sni.isNotBlank()) DetailRow("SNI", node.sni)
                if (node.host.isNotBlank()) DetailRow("Host", node.host)
                if (node.path.isNotBlank()) DetailRow("Path", node.path)
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = onPing,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Icon(Icons.Rounded.NetworkPing, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("测速")
            }
            OutlinedButton(
                onClick = onCopyUri,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("复制链接")
            }
        }

        TextButton(
            onClick = onDelete,
            colors = ButtonDefaults.textButtonColors(contentColor = CoralError),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("删除此节点")
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

fun readClipboardText(context: Context): String {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
    return cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
}

fun copyTextToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
