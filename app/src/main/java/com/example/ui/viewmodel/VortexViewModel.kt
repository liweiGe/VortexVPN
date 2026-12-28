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
import com.example.data.model.GeoAssetsStatus
import com.example.data.model.InstalledAppInfo
import com.example.data.model.LogEntry
import com.example.data.model.LogLevel
import com.example.data.model.PerAppProxyMode
import com.example.data.model.RoutingMode
import com.example.data.model.VpnRuntimeState
import com.example.data.model.VpnSettings
import com.example.data.model.VpnStatus
import com.example.data.repository.VortexRepository
import com.example.vpn.GeoAssetManager
import com.example.vpn.InstalledAppProvider
import com.example.vpn.ServerAddressResolver
import com.example.vpn.TlsCertPinHelper
import com.example.vpn.VortexVpnService
import com.example.vpn.VpnRuntimeBus
import com.example.vpn.VpnServiceSnapshotStore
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
    val selectedSubscriptionFilterId: Long? = null,
    val nodeSearchQuery: String = "",
    val sortByLatency: Boolean = false,
    val syncingSubscriptionIds: Set<Long> = emptySet(),
    val isSyncingAll: Boolean = false,
    val isTestingLatency: Boolean = false,
    val testingNodeIds: Set<Long> = emptySet(),
    val geoAssetsStatus: GeoAssetsStatus = GeoAssetsStatus(),
    val isUpdatingGeoAssets: Boolean = false,
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val isLoadingApps: Boolean = false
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
    val testingNodeIds: Set<Long> = emptySet(),
    val geoAssetsStatus: GeoAssetsStatus = GeoAssetsStatus(),
    val isUpdatingGeoAssets: Boolean = false,
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val isLoadingApps: Boolean = false
)

class VortexViewModel(
    application: Application,
    private val repository: VortexRepository
) : AndroidViewModel(application) {

    private val localFilterState = MutableStateFlow(
        LocalFilterState(geoAssetsStatus = GeoAssetManager.getStatus(application))
    )

    private val _toastMessages = MutableSharedFlow<String>(extraBufferCapacity = 6)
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
            testingNodeIds = local.testingNodeIds,
            geoAssetsStatus = local.geoAssetsStatus,
            isUpdatingGeoAssets = local.isUpdatingGeoAssets,
            installedApps = local.installedApps,
            isLoadingApps = local.isLoadingApps
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = VortexUiState(geoAssetsStatus = GeoAssetManager.getStatus(application))
    )

    fun navigateTo(destination: AppDestination) {
        _currentDestination.value = destination
    }

    fun startVpnConnection(
        context: Context,
        overrideNode: ProxyNodeEntity? = null,
        overrideSettings: VpnSettings? = null,
        isReload: Boolean = false
    ) {
        val state = uiState.value
        val node = overrideNode ?: state.selectedNode
        if (node == null) {
            emitMessage("请先添加订阅链接或导入至少一个节点")
            navigateTo(AppDestination.SUBSCRIPTIONS)
            return
        }
        val settings = overrideSettings ?: state.settings
        val backupNodes = buildBackupNodeList(state.allNodes, activeNodeId = node.id)

        VpnServiceSnapshotStore.save(
            context = context,
            snapshot = VpnServiceSnapshotStore.TunnelSnapshot(
                wasActive = true,
                activeNode = node,
                backupNodes = backupNodes,
                settings = settings
            )
        )

        val intent = VortexVpnService.createConnectIntent(context, reload = isReload)
        startServiceCompat(context, intent)
    }

    private fun buildBackupNodeList(allNodes: List<ProxyNodeEntity>, activeNodeId: Long): List<ProxyNodeEntity> {
        return allNodes
            .filter { it.id != activeNodeId && it.latencyMs != ProxyNodeEntity.LATENCY_TIMEOUT }
            .sortedWith(
                compareBy<ProxyNodeEntity> { if (it.latencyMs >= 0) 0 else 1 }
                    .thenBy { if (it.latencyMs >= 0) it.latencyMs else Int.MAX_VALUE }
            )
            .take(5)
    }

    private fun hotReloadIfActive(updatedSettings: VpnSettings, reason: String) {
        val status = uiState.value.runtime.status
        if (status == VpnStatus.CONNECTED || status == VpnStatus.CONNECTING) {
            val appCtx = getApplication<Application>()
            VpnRuntimeBus.appendLog(LogLevel.INFO, "RELOAD", "配置变更（$reason），自动热重载 VPN 隧道…")
            startVpnConnection(appCtx, overrideSettings = updatedSettings, isReload = true)
            emitMessage("$reason · 已自动热重载隧道")
        }
    }

    fun checkGoogleConnectivity(context: Context) {
        if (uiState.value.runtime.status != VpnStatus.CONNECTED) {
            emitMessage("请先连接 VPN 节点后再验证")
            return
        }
        context.startService(VortexVpnService.createCheckGoogleIntent(context))
    }

    fun disconnectVpn(context: Context) {
        VpnServiceSnapshotStore.markInactive(context)
        context.startService(VortexVpnService.createDisconnectIntent(context))
    }

    fun selectNode(node: ProxyNodeEntity, context: Context) {
        viewModelScope.launch {
            repository.selectNode(node.id)
            val currentStatus = uiState.value.runtime.status
            if (currentStatus == VpnStatus.CONNECTED || currentStatus == VpnStatus.CONNECTING) {
                startVpnConnection(context, overrideNode = node, isReload = true)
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
            emitMessage("已完成 ${nodes.size} 个节点的代理延迟测速")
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
            val updated = uiState.value.settings.copy(routingMode = mode)
            VpnRuntimeBus.appendLog(LogLevel.INFO, "ROUTE", "分流模式已切换为：${mode.title}")
            hotReloadIfActive(updated, "分流模式：${mode.title}")
        }
    }

    fun setDnsServer(dns: String) {
        val trimmed = dns.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.setDnsServer(trimmed)
            val updated = uiState.value.settings.copy(dnsServer = trimmed)
            emitMessage("海外 DNS 已设置为 $trimmed")
            hotReloadIfActive(updated, "海外 DNS：$trimmed")
        }
    }

    fun setDomesticDnsServer(dns: String) {
        val trimmed = dns.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.setDomesticDnsServer(trimmed)
            val updated = uiState.value.settings.copy(domesticDnsServer = trimmed)
            emitMessage("国内直连 DNS 已设置为 $trimmed")
            hotReloadIfActive(updated, "国内 DNS：$trimmed")
        }
    }

    fun setMtu(mtu: Int) {
        viewModelScope.launch {
            repository.setMtu(mtu)
            val updated = uiState.value.settings.copy(mtu = mtu)
            emitMessage("MTU 已设置为 $mtu")
            hotReloadIfActive(updated, "MTU：$mtu")
        }
    }

    fun setIpv6Enabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setIpv6Enabled(enabled)
            val updated = uiState.value.settings.copy(ipv6Enabled = enabled)
            hotReloadIfActive(updated, if (enabled) "启用 IPv6" else "关闭 IPv6")
        }
    }

    fun setAutoPingOnSync(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAutoPingOnSync(enabled)
        }
    }

    fun setAutoFailoverEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAutoFailoverEnabled(enabled)
            val updated = uiState.value.settings.copy(autoFailoverEnabled = enabled)
            hotReloadIfActive(updated, if (enabled) "开启自动故障转移" else "关闭自动故障转移")
        }
    }

    fun setNetworkRecoveryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setNetworkRecoveryEnabled(enabled)
            val updated = uiState.value.settings.copy(networkRecoveryEnabled = enabled)
            hotReloadIfActive(updated, if (enabled) "开启切网自动恢复" else "关闭切网自动恢复")
        }
    }

    fun loadInstalledApps() {
        if (localFilterState.value.isLoadingApps) return
        viewModelScope.launch {
            localFilterState.update { it.copy(isLoadingApps = true) }
            val apps = InstalledAppProvider.loadSelectableApps(getApplication())
            localFilterState.update { it.copy(installedApps = apps, isLoadingApps = false) }
        }
    }

    fun savePerAppProxy(mode: PerAppProxyMode, packages: Set<String>) {
        viewModelScope.launch {
            repository.setPerAppProxy(mode, packages)
            val updated = uiState.value.settings.copy(perAppMode = mode, perAppPackages = packages)
            val desc = when (mode) {
                PerAppProxyMode.ALL_APPS -> "分应用：全部应用"
                PerAppProxyMode.ALLOW_LIST -> "分应用：仅代理 ${packages.size} 个应用"
                PerAppProxyMode.BYPASS_LIST -> "分应用：绕过 ${packages.size} 个应用"
            }
            VpnRuntimeBus.appendLog(LogLevel.INFO, "APP", desc)
            emitMessage("已保存$desc")
            hotReloadIfActive(updated, desc)
        }
    }

    fun applyGoogleSuitePreset() {
        viewModelScope.launch {
            val appCtx = getApplication<Application>()
            val matched = InstalledAppProvider.getInstalledPackagesMatching(
                appCtx,
                InstalledAppProvider.GOOGLE_CORE_PRESET_PACKAGES
            )
            val finalSet = if (matched.isNotEmpty()) matched else InstalledAppProvider.GOOGLE_CORE_PRESET_PACKAGES
            savePerAppProxy(PerAppProxyMode.ALLOW_LIST, finalSet)
        }
    }

    fun updateGeoAssets() {
        if (localFilterState.value.isUpdatingGeoAssets) return
        viewModelScope.launch {
            localFilterState.update { it.copy(isUpdatingGeoAssets = true) }
            val result = GeoAssetManager.downloadGeoAssets(getApplication())
            localFilterState.update {
                it.copy(
                    isUpdatingGeoAssets = false,
                    geoAssetsStatus = GeoAssetManager.getStatus(getApplication())
                )
            }
            result.fold(
                onSuccess = {
                    emitMessage("GeoSite / GeoIP 完整分流规则库已更新")
                    if (uiState.value.settings.routingMode == RoutingMode.RULE) {
                        hotReloadIfActive(uiState.value.settings, "加载完整 Geo 分流库")
                    }
                },
                onFailure = { err ->
                    emitMessage("规则库更新失败：${err.message ?: "请检查网络"}")
                }
            )
        }
    }

    fun clearCertAndDnsCache(context: Context) {
        TlsCertPinHelper.clearCache()
        ServerAddressResolver.clearCache()
        runCatching { context.startService(VortexVpnService.createClearCertCacheIntent(context)) }
        VpnRuntimeBus.appendLog(LogLevel.INFO, "TLS", "已清除本地证书指纹与 DNS 解析缓存")
        emitMessage("已清除证书指纹与 DNS 缓存")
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
