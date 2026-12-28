package com.example.data.repository

import com.example.data.local.ProxyNodeEntity
import com.example.data.local.SubscriptionEntity
import com.example.data.local.VortexDao
import com.example.data.local.VpnPreferences
import com.example.data.model.LogLevel
import com.example.data.model.ParsedProxyNode
import com.example.data.model.RoutingMode
import com.example.data.model.VpnSettings
import com.example.data.network.LatencyTester
import com.example.data.network.ProxyUriParser
import com.example.data.network.SubscriptionFetcher
import com.example.vpn.TlsCertPinHelper
import com.example.vpn.VpnRuntimeBus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class VortexRepository(
    private val dao: VortexDao,
    private val preferences: VpnPreferences,
    private val fetcher: SubscriptionFetcher = SubscriptionFetcher(),
    private val latencyTester: LatencyTester = LatencyTester()
) {

    val subscriptionsFlow: Flow<List<SubscriptionEntity>> = dao.observeSubscriptions()
    val nodesFlow: Flow<List<ProxyNodeEntity>> = dao.observeAllNodes()
    val settingsFlow: Flow<VpnSettings> = preferences.settingsFlow

    suspend fun addAndSyncSubscription(name: String, url: String): Result<Int> {
        val cleanUrl = url.trim()
        val cleanName = name.trim().ifEmpty { extractHostLabel(cleanUrl) }
        val newSub = SubscriptionEntity(
            name = cleanName,
            url = cleanUrl,
            createdAtMs = System.currentTimeMillis()
        )
        val subId = dao.insertSubscription(newSub)
        VpnRuntimeBus.appendLog(LogLevel.INFO, "SUB", "新增订阅「$cleanName」: $cleanUrl")
        return syncSubscription(subId)
    }

    suspend fun updateSubscriptionMeta(subscription: SubscriptionEntity, newName: String, newUrl: String) {
        val updated = subscription.copy(
            name = newName.trim().ifEmpty { subscription.name },
            url = newUrl.trim().ifEmpty { subscription.url }
        )
        dao.updateSubscription(updated)
    }

    suspend fun syncSubscription(subscriptionId: Long): Result<Int> {
        val sub = dao.getSubscriptionById(subscriptionId)
            ?: return Result.failure(IllegalStateException("订阅不存在"))

        VpnRuntimeBus.appendLog(LogLevel.INFO, "SUB", "开始拉取订阅「${sub.name}」...")
        val fetchResult = fetcher.fetch(sub.url)

        return fetchResult.fold(
            onSuccess = { fetched ->
                val entities = fetched.nodes.map { it.toEntity(subscriptionId = sub.id) }
                val updatedSub = sub.copy(
                    lastUpdatedMs = System.currentTimeMillis(),
                    nodeCount = entities.size,
                    uploadBytes = fetched.userInfo.uploadBytes,
                    downloadBytes = fetched.userInfo.downloadBytes,
                    totalBytes = fetched.userInfo.totalBytes,
                    expireTimestampSec = fetched.userInfo.expireTimestampSec,
                    formatDetected = fetched.formatDetected,
                    lastError = null
                )
                dao.replaceSubscriptionNodes(updatedSub, entities)

                val currentSettings = preferences.settingsFlow.first()
                val insertedNodes = dao.getNodesBySubscription(sub.id)
                if (currentSettings.selectedNodeId == null && insertedNodes.isNotEmpty()) {
                    preferences.setSelectedNodeId(insertedNodes.first().id)
                }

                TlsCertPinHelper.clearCache()
                val skippedSuffix = if (fetched.skippedUnsupportedCount > 0) {
                    "，已跳过 ${fetched.skippedUnsupportedCount} 个不支持协议节点"
                } else {
                    ""
                }
                VpnRuntimeBus.appendLog(
                    LogLevel.SUCCESS,
                    "SUB",
                    "订阅「${sub.name}」更新成功：解析 ${entities.size} 个节点 (${fetched.formatDetected})$skippedSuffix"
                )

                if (currentSettings.autoPingOnSync && insertedNodes.isNotEmpty()) {
                    pingNodes(insertedNodes.take(30))
                }
                Result.success(entities.size)
            },
            onFailure = { error ->
                val msg = error.message ?: "网络请求失败"
                dao.updateSubscription(sub.copy(lastError = msg))
                VpnRuntimeBus.appendLog(LogLevel.ERROR, "SUB", "订阅「${sub.name}」更新失败: $msg")
                Result.failure(error)
            }
        )
    }

    suspend fun syncAllSubscriptions(): Pair<Int, Int> {
        val subs = dao.getAllSubscriptionsOnce()
        var successCount = 0
        var totalNodes = 0
        for (sub in subs) {
            val res = syncSubscription(sub.id)
            if (res.isSuccess) {
                successCount++
                totalNodes += res.getOrDefault(0)
            }
        }
        return successCount to totalNodes
    }

    suspend fun deleteSubscription(subscriptionId: Long) {
        val sub = dao.getSubscriptionById(subscriptionId)
        dao.deleteSubscriptionById(subscriptionId)
        VpnRuntimeBus.appendLog(LogLevel.INFO, "SUB", "已删除订阅「${sub?.name ?: subscriptionId}」")
    }

    suspend fun importRawNodes(rawText: String): Result<Int> {
        val parsed = ProxyUriParser.parseSubscriptionPayload(rawText)
        if (parsed.nodes.isEmpty()) {
            return Result.failure(IllegalArgumentException("未能识别有效节点链接，请粘贴 vless:// / vmess:// / trojan:// / ss:// / hy2:// 或 Base64/YAML 内容"))
        }
        val entities = parsed.nodes.map { it.toEntity(subscriptionId = null) }
        val ids = dao.insertNodes(entities)

        val currentSettings = preferences.settingsFlow.first()
        if (currentSettings.selectedNodeId == null && ids.isNotEmpty()) {
            preferences.setSelectedNodeId(ids.first())
        }

        val skippedSuffix = if (parsed.skippedUnsupportedCount > 0) {
            "，已跳过 ${parsed.skippedUnsupportedCount} 个不支持协议节点"
        } else {
            ""
        }
        VpnRuntimeBus.appendLog(
            LogLevel.SUCCESS,
            "IMPORT",
            "手动导入 ${entities.size} 个节点 (${parsed.formatDetected})$skippedSuffix"
        )
        return Result.success(entities.size)
    }

    suspend fun deleteNode(nodeId: Long) {
        val currentSelected = preferences.settingsFlow.first().selectedNodeId
        dao.deleteNodeById(nodeId)
        if (currentSelected == nodeId) {
            preferences.setSelectedNodeId(null)
        }
    }

    suspend fun toggleFavorite(node: ProxyNodeEntity) {
        dao.updateNodeFavorite(node.id, !node.isFavorite)
    }

    suspend fun pingSingleNode(node: ProxyNodeEntity): Int {
        val rtt = latencyTester.measureRealProxyDelay(node)
        dao.updateNodeLatency(node.id, rtt)
        val desc = if (rtt >= 0) "${rtt}ms (Google 204)" else "不可达/超时"
        VpnRuntimeBus.appendLog(
            if (rtt >= 0) LogLevel.SUCCESS else LogLevel.WARN,
            "PING",
            "${node.name} [${node.protocol}] -> $desc"
        )
        return rtt
    }

    suspend fun pingNodes(nodes: List<ProxyNodeEntity>) {
        if (nodes.isEmpty()) return
        VpnRuntimeBus.appendLog(LogLevel.INFO, "PING", "开始真实代理测速 (${nodes.size} 个节点 -> Google 204)...")
        var reachable = 0
        latencyTester.measureBatch(nodes) { nodeId, latencyMs ->
            dao.updateNodeLatency(nodeId, latencyMs)
            if (latencyMs >= 0) reachable++
        }
        VpnRuntimeBus.appendLog(
            LogLevel.SUCCESS,
            "PING",
            "代理测速完成：$reachable / ${nodes.size} 个节点可真实访问 Google"
        )
    }

    suspend fun selectNode(nodeId: Long) = preferences.setSelectedNodeId(nodeId)
    suspend fun setRoutingMode(mode: RoutingMode) = preferences.setRoutingMode(mode)
    suspend fun setDnsServer(dns: String) = preferences.setDnsServer(dns)
    suspend fun setDomesticDnsServer(dns: String) = preferences.setDomesticDnsServer(dns)
    suspend fun setMtu(mtu: Int) = preferences.setMtu(mtu)
    suspend fun setIpv6Enabled(enabled: Boolean) = preferences.setIpv6Enabled(enabled)
    suspend fun setAutoPingOnSync(enabled: Boolean) = preferences.setAutoPingOnSync(enabled)
    suspend fun setPerAppProxy(mode: com.example.data.model.PerAppProxyMode, packages: Set<String>) =
        preferences.setPerAppProxy(mode, packages)
    suspend fun setAutoFailoverEnabled(enabled: Boolean) = preferences.setAutoFailoverEnabled(enabled)
    suspend fun setNetworkRecoveryEnabled(enabled: Boolean) = preferences.setNetworkRecoveryEnabled(enabled)

    private fun ParsedProxyNode.toEntity(subscriptionId: Long?): ProxyNodeEntity {
        return ProxyNodeEntity(
            subscriptionId = subscriptionId,
            name = name,
            protocol = protocol.label,
            server = server,
            port = port,
            rawUri = rawUri,
            credential = credential,
            username = username,
            method = method,
            flow = flow,
            security = security,
            transport = transport,
            sni = sni,
            host = host,
            path = path,
            allowInsecure = allowInsecure,
            fingerprint = fingerprint,
            publicKey = publicKey,
            shortId = shortId,
            alpn = alpn,
            countryCode = countryCode
        )
    }

    private fun extractHostLabel(url: String): String {
        return runCatching {
            val host = java.net.URI(url).host.orEmpty()
            host.removePrefix("www.").ifEmpty { "自定义订阅" }
        }.getOrDefault("自定义订阅")
    }
}
