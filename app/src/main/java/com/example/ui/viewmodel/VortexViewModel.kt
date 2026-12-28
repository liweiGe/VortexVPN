package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.VortexApp
import com.example.data.local.ProxyNodeEntity
import com.example.data.local.SubscriptionEntity
import com.example.data.model.LogEntry
import com.example.data.model.LogLevel
import com.example.data.model.RoutingMode
import com.example.data.model.VpnRuntimeState
import com.example.data.model.VpnSettings
import com.example.data.model.VpnStatus
import com.example.data.repository.VortexRepository
import com.example.vpn.VortexVpnService
import com.example.vpn.VpnRuntimeBus
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppDestination(val route: String) {
    CONNECT("connect"),
    NODES("nodes"),
    SUBSCRIPTIONS("subscriptions"),
    SETTINGS("settings")
}

data class VortexUiState(
    val subscriptions: List<SubscriptionEntity> = emptyList(),
    val allNodes: List<ProxyNodeEntity> = emptyList(),
    val settings: VpnSettings = VpnSettings(),
    val runtime: VpnRuntimeState = VpnRuntimeState(),
    val logs: List<LogEntry> = emptyList(),
    val selectedSubscriptionFilterId: Long? = null, // null = all, -1L = favorites, -2L = manual
    val nodeSearchQuery: String = "",
    val sortByLatency: Boolean = false,
    val syncingSubscriptionIds: Set<Long> = emptySet(),
    val isSyncingAll: Boolean = false,
    val isTestingLatency: Boolean = false,
    val testingNodeIds: Set<Long> = emptySet()
) {
    val selectedNode: ProxyNodeEntity?
        get() = allNodes.firstOrNull { it.id == settings.selectedNodeId } ?: allNodes.firstOrNull()

    val filteredNodes: List<ProxyNodeEntity>
        get() {
            val base = allNodes.filter { node ->
                val matchesFilter = when (selectedSubscriptionFilterId) {
                    null -> true
                    FILTER_FAVORITES -> node.isFavorite
                    FILTER_MANUAL -> node.subscriptionId == null
                    else -> node.subscriptionId == selectedSubscriptionFilterId
                }
                val q = nodeSearchQuery.trim()
                val matchesQuery = q.isEmpty() ||
                    node.name.contains(q, ignoreCase = true) ||
                    node.server.contains(q, ignoreCase = true) ||
                    node.protocol.contains(q, ignoreCase = true) ||
                    node.countryCode.contains(q, ignoreCase = true)
                matchesFilter && matchesQuery
            }
            return if (sortByLatency) {
                base.sortedWith(
                    compareBy<ProxyNodeEntity> { node ->
                        when {
                            node.latencyMs >= 0 -> 0
                            node.latencyMs == ProxyNodeEntity.LATENCY_UNTESTED -> 1
                            else -> 2
                        }
                    }.thenBy { if (it.latencyMs >= 0) it.latencyMs else Int.MAX_VALUE }
                )
            } else {
                base
            }
        }

    companion object {
        const val FILTER_FAVORITES = -1L
        const val FILTER_MANUAL = -2L
    }
}

private data class LocalFilterState(
    val selectedSubscriptionFilterId: Long? = null,
    val nodeSearchQuery: String = "",
    val sortByLatency: Boolean = false,
    val syncingSubscriptionIds: Set<Long> = emptySet(),
    val isSyncingAll: Boolean = false,
    val isTestingLatency: Boolean = false,
    val testingNodeIds: Set<Long> = emptySet()
)

class VortexViewModel(
    application: Application,
    private val repository: VortexRepository
) : AndroidViewModel(application) {

    private val localFilterState = MutableStateFlow(LocalFilterState())

    private val _toastMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessages: SharedFlow<String> = _toastMessages.asSharedFlow()

    private val _currentDestination = MutableStateFlow(AppDestination.CONNECT)
    val currentDestination: StateFlow<AppDestination> = _currentDestination.asStateFlow()

    val uiState: StateFlow<VortexUiState> = combine(
        repository.subscriptionsFlow,
        repository.nodesFlow,
        repository.settingsFlow,
        VpnRuntimeBus.runtimeState,
        VpnRuntimeBus.logs,
        localFilterState
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val subs = values[0] as List<SubscriptionEntity>
        @Suppress("UNCHECKED_CAST")
        val nodes = values[1] as List<ProxyNodeEntity>
        val settings = values[2] as VpnSettings
        val runtime = values[3] as VpnRuntimeState
        @Suppress("UNCHECKED_CAST")
        val logs = values[4] as List<LogEntry>
        val local = values[5] as LocalFilterState

        VortexUiState(
            subscriptions = subs,
            allNodes = nodes,
            settings = settings,
            runtime = runtime,
            logs = logs,
            selectedSubscriptionFilterId = local.selectedSubscriptionFilterId,
            nodeSearchQuery = local.nodeSearchQuery,
            sortByLatency = local.sortByLatency,
            syncingSubscriptionIds = local.syncingSubscriptionIds,
            isSyncingAll = local.isSyncingAll,
            isTestingLatency = local.isTestingLatency,
            testingNodeIds = local.testingNodeIds
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = VortexUiState()
    )

    fun navigateTo(destination: AppDestination) {
        _currentDestination.value = destination
    }

    fun startVpnConnection(context: Context) {
        val state = uiState.value
        val node = state.selectedNode
        if (node == null) {
            emitMessage("请先添加订阅链接或导入至少一个节点")
            navigateTo(AppDestination.SUBSCRIPTIONS)
            return
        }

        val intent = VortexVpnService.createConnectIntent(
            context = context,
            nodeId = node.id,
            dns = state.settings.dnsServer,
            mtu = state.settings.mtu,
            routingMode = state.settings.routingMode,
            ipv6 = state.settings.ipv6Enabled
        )
        startServiceCompat(context, intent)
    }

    fun checkGoogleConnectivity(context: Context) {
        if (uiState.value.runtime.status != VpnStatus.CONNECTED) {
            emitMessage("请先连接 VPN 节点后再验证")
            return
        }
        context.startService(VortexVpnService.createCheckGoogleIntent(context))
    }

    fun disconnectVpn(context: Context) {
        val intent = VortexVpnService.createDisconnectIntent(context)
        context.startService(intent)
    }

    fun selectNode(node: ProxyNodeEntity, context: Context) {
        viewModelScope.launch {
            repository.selectNode(node.id)
            val currentStatus = uiState.value.runtime.status
            if (currentStatus == VpnStatus.CONNECTED || currentStatus == VpnStatus.CONNECTING) {
                startVpnConnection(context)
                emitMessage("已切换节点并重连：${node.name}")
            } else {
                emitMessage("已选择节点：${node.name}")
            }
        }
    }

    fun addSubscription(name: String, url: String) {
        if (url.isBlank()) {
            emitMessage("请输入有效的订阅链接地址")
            return
        }
        viewModelScope.launch {
            localFilterState.update { it.copy(isSyncingAll = true) }
            val result = repository.addAndSyncSubscription(name, url)
            localFilterState.update { it.copy(isSyncingAll = false) }
            result.fold(
                onSuccess = { count -> emitMessage("订阅添加成功，已解析 $count 个节点") },
                onFailure = { err -> emitMessage("订阅已保存但拉取失败：${err.message}") }
            )
        }
    }

    fun editSubscription(subscription: SubscriptionEntity, newName: String, newUrl: String) {
        viewModelScope.launch {
            repository.updateSubscriptionMeta(subscription, newName, newUrl)
            emitMessage("订阅信息已更新")
        }
    }

    fun refreshSubscription(subscriptionId: Long) {
        viewModelScope.launch {
            localFilterState.update { it.copy(syncingSubscriptionIds = it.syncingSubscriptionIds + subscriptionId) }
            val result = repository.syncSubscription(subscriptionId)
            localFilterState.update { it.copy(syncingSubscriptionIds = it.syncingSubscriptionIds - subscriptionId) }
            result.fold(
                onSuccess = { count -> emitMessage("订阅更新完成：$count 个节点") },
                onFailure = { err -> emitMessage("更新失败：${err.message}") }
            )
        }
    }

    fun refreshAllSubscriptions() {
        if (uiState.value.subscriptions.isEmpty()) {
            emitMessage("暂无可更新的订阅")
            return
        }
        viewModelScope.launch {
            localFilterState.update { it.copy(isSyncingAll = true) }
            val (successCount, totalNodes) = repository.syncAllSubscriptions()
            localFilterState.update { it.copy(isSyncingAll = false) }
            emitMessage("更新完成：$successCount 个订阅成功，共 $totalNodes 个节点")
        }
    }

    fun deleteSubscription(subscriptionId: Long) {
        viewModelScope.launch {
            repository.deleteSubscription(subscriptionId)
            if (localFilterState.value.selectedSubscriptionFilterId == subscriptionId) {
                localFilterState.update { it.copy(selectedSubscriptionFilterId = null) }
            }
            emitMessage("已删除订阅及其节点")
        }
    }

    fun importNodesFromText(rawText: String) {
        if (rawText.isBlank()) {
            emitMessage("请输入节点分享链接")
            return
        }
        viewModelScope.launch {
            val result = repository.importRawNodes(rawText)
            result.fold(
                onSuccess = { count -> emitMessage("成功导入 $count 个节点") },
                onFailure = { err -> emitMessage(err.message ?: "节点导入失败") }
            )
        }
    }

    fun deleteNode(nodeId: Long) {
        viewModelScope.launch {
            repository.deleteNode(nodeId)
            emitMessage("已删除节点")
        }
    }

    fun toggleFavorite(node: ProxyNodeEntity) {
        viewModelScope.launch {
            repository.toggleFavorite(node)
        }
    }

    fun pingNode(node: ProxyNodeEntity) {
        viewModelScope.launch {
            localFilterState.update { it.copy(testingNodeIds = it.testingNodeIds + node.id) }
            val rtt = repository.pingSingleNode(node)
            localFilterState.update { it.copy(testingNodeIds = it.testingNodeIds - node.id) }
            if (rtt >= 0) {
                emitMessage("${node.name} 延迟 ${rtt}ms")
            } else {
                emitMessage("${node.name} 连接超时")
            }
        }
    }

    fun pingVisibleNodes() {
        val nodes = uiState.value.filteredNodes
        if (nodes.isEmpty()) {
            emitMessage("当前列表没有可测速的节点")
            return
        }
        viewModelScope.launch {
            localFilterState.update { it.copy(isTestingLatency = true) }
            repository.pingNodes(nodes)
            localFilterState.update { it.copy(isTestingLatency = false) }
            emitMessage("已完成 ${nodes.size} 个节点的 TCP 测速")
        }
    }

    fun selectFastestNode(context: Context) {
        val fastest = uiState.value.allNodes
            .filter { it.latencyMs >= 0 }
            .minByOrNull { it.latencyMs }
        if (fastest == null) {
            emitMessage("请先执行一次测速以获取节点延迟")
            return
        }
        selectNode(fastest, context)
    }

    fun setSubscriptionFilter(subscriptionId: Long?) {
        localFilterState.update { it.copy(selectedSubscriptionFilterId = subscriptionId) }
    }

    fun setSearchQuery(query: String) {
        localFilterState.update { it.copy(nodeSearchQuery = query) }
    }

    fun toggleSortByLatency() {
        localFilterState.update { it.copy(sortByLatency = !it.sortByLatency) }
    }

    fun setRoutingMode(mode: RoutingMode) {
        viewModelScope.launch {
            repository.setRoutingMode(mode)
            VpnRuntimeBus.appendLog(LogLevel.INFO, "ROUTE", "路由模式已切换为：${mode.title}")
        }
    }

    fun setDnsServer(dns: String) {
        val trimmed = dns.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.setDnsServer(trimmed)
            emitMessage("DNS 已设置为 $trimmed")
        }
    }

    fun setMtu(mtu: Int) {
        viewModelScope.launch {
            repository.setMtu(mtu)
            emitMessage("MTU 已设置为 $mtu")
        }
    }

    fun setIpv6Enabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setIpv6Enabled(enabled)
        }
    }

    fun setAutoPingOnSync(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAutoPingOnSync(enabled)
        }
    }

    fun clearLogs() {
        VpnRuntimeBus.clearLogs()
        emitMessage("日志已清空")
    }

    fun onVpnPermissionDenied() {
        VpnRuntimeBus.appendLog(LogLevel.WARN, "PERM", "用户取消了系统 VPN 权限授权")
        emitMessage("未授予系统 VPN 权限，无法启动隧道")
    }

    private fun startServiceCompat(context: Context, intent: android.content.Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    private fun emitMessage(message: String) {
        _toastMessages.tryEmit(message)
    }

    class Factory(private val app: VortexApp) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VortexViewModel(app, app.repository) as T
        }
    }
}
