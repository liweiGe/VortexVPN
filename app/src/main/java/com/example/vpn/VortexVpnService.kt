package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TrafficStats
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.ProxyNodeEntity
import com.example.data.model.LogLevel
import com.example.data.model.PerAppProxyMode
import com.example.data.model.RoutingMode
import com.example.data.model.VpnRuntimeState
import com.example.data.model.VpnSettings
import com.example.data.model.VpnStatus
import go.Seq
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Isolated `:vpn` process VpnService backed by Xray-core (AndroidLibXrayLite / libv2ray).
 * Supports:
 * - Native TUN fd handoff to Xray-core
 * - Per-App Proxy (All / Allow-List for Google Suite / Bypass-List for CN apps)
 * - Smart CN/Google split routing (geosite/geoip + built-in CN split-horizon DNS)
 * - ConnectivityManager network handoff (Wi-Fi <-> 5G) with setUnderlyingNetworks & auto-recovery
 * - Automatic failover to backup healthy nodes when connectivity checks fail
 * - LMK / system restart recovery when onStartCommand receives intent == null
 */
class VortexVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null
    private var coreController: CoreController? = null
    private var startJob: Job? = null
    private var telemetryJob: Job? = null
    private var googleCheckJob: Job? = null
    private var networkRecoveryJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var currentRuntimeState = VpnRuntimeState()
    @Volatile
    private var activeSnapshot: VpnServiceSnapshotStore.TunnelSnapshot? = null
    private val failedNodeIds = mutableSetOf<Long>()
    private val lastUnderlyingHandle = AtomicLong(-1L)

    private val coreCallback = object : CoreCallbackHandler {
        override fun startup(): Long {
            emitLog(LogLevel.SUCCESS, "XRAY", "Xray-core 引擎启动回调：运行中 (:vpn 独立进程)")
            return 0L
        }

        override fun shutdown(): Long {
            emitLog(LogLevel.INFO, "XRAY", "Xray-core 引擎已停止")
            return 0L
        }

        override fun onEmitStatus(p0: Long, p1: String?): Long {
            if (!p1.isNullOrBlank()) {
                emitLog(LogLevel.INFO, "XRAY", p1)
            }
            return 0L
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // System LMK restart recovery: intent == null under START_STICKY
        if (intent == null) {
            val saved = VpnServiceSnapshotStore.load(applicationContext)
            if (saved != null && saved.wasActive && VpnService.prepare(this) == null) {
                emitLog(LogLevel.WARN, "LIFECYCLE", "检测到系统重建 VPN 服务，正在自动恢复隧道…")
                startTunnelFromSnapshot(saved, isReload = true)
                return START_STICKY
            }
            VpnServiceSnapshotStore.markInactive(applicationContext)
            VortexTileService.requestTileRefresh(applicationContext)
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_DISCONNECT -> {
                stopTunnel(userInitiated = true)
                return START_NOT_STICKY
            }
            ACTION_CHECK_GOOGLE -> {
                runGoogleConnectivityCheck(allowAutoFailover = true)
                return START_STICKY
            }
            ACTION_CLEAR_CERT_CACHE -> {
                TlsCertPinHelper.clearCache()
                ServerAddressResolver.clearCache()
                emitLog(LogLevel.INFO, "TLS", "已清除 :vpn 进程证书指纹与 DNS 缓存")
                return START_STICKY
            }
            ACTION_SYNC_STATE -> {
                VpnIpcBridge.broadcastState(applicationContext, currentRuntimeState)
                return START_STICKY
            }
            ACTION_CONNECT, ACTION_RELOAD -> {
                val snapshot = VpnServiceSnapshotStore.load(applicationContext)
                if (snapshot == null) {
                    failStart("未找到节点快照配置，请重新选择节点")
                    return START_NOT_STICKY
                }
                val isReload = intent.action == ACTION_RELOAD
                if (!isReload) {
                    failedNodeIds.clear()
                }
                startTunnelFromSnapshot(snapshot, isReload = isReload)
            }
        }
        return START_STICKY
    }

    private fun startTunnelFromSnapshot(
        snapshot: VpnServiceSnapshotStore.TunnelSnapshot,
        isReload: Boolean
    ) {
        activeSnapshot = snapshot
        startJob?.cancel()
        googleCheckJob?.cancel()
        networkRecoveryJob?.cancel()
        teardownCoreAndTun()

        val node = snapshot.activeNode
        val settings = snapshot.settings

        ensureNotificationChannel()
        startForegroundCompat(
            buildNotification(
                title = if (isReload) "VortexVPN · 正在热重载隧道" else "VortexVPN · 正在启动 Xray 核心",
                content = "${node.name} · ${settings.routingMode.title}"
            )
        )

        startJob = serviceScope.launch {
            GeoAssetManager.ensureBundledAssetsExtracted(applicationContext)
            val coreVersion = try {
                ensureCoreEnvInitialized(applicationContext)
                Libv2ray.checkVersionX()
            } catch (e: Throwable) {
                failStart("Xray 核心初始化失败: ${e.message}")
                return@launch
            }

            val hasGeoAssets = GeoAssetManager.hasReadyGeoAssets(applicationContext)
            val netLabel = detectCurrentNetworkLabel()

            updateAndBroadcastState(
                VpnRuntimeState(
                    status = VpnStatus.CONNECTING,
                    activeNodeId = node.id,
                    activeNodeName = node.name,
                    activeNodeServer = "${node.server}:${node.port}",
                    activeNodeProtocol = node.protocol,
                    coreVersion = coreVersion,
                    activeNetworkLabel = netLabel,
                    geoRulesActive = hasGeoAssets
                )
            )

            emitLog(
                LogLevel.INFO,
                "TUN",
                "${if (isReload) "热重载" else "启动"}核心 ($coreVersion) | 节点: [${node.protocol}] ${node.name} | 分流: ${settings.routingMode.title}" +
                    if (settings.routingMode == RoutingMode.RULE) {
                        if (hasGeoAssets) " (GeoSite+GeoIP 完整库)" else " (内置 CN/Google 规则)"
                    } else ""
            )

            // 1. Pre-resolve server domain via Android native DNS
            val resolvedIp = ServerAddressResolver.resolveToIp(node.server, preferIpv6 = settings.ipv6Enabled)
            if (resolvedIp != node.server) {
                emitLog(LogLevel.INFO, "DNS", "已解析节点域名 ${node.server} -> $resolvedIp")
            }

            // 2. Resolve peer TLS cert SHA-256 for allowInsecure nodes (Xray v26 requirement)
            val pinnedSha256 = if (node.allowInsecure) {
                emitLog(LogLevel.INFO, "TLS", "节点启用 skip-cert-verify，正在抓取证书 SHA-256 指纹 (TOFU)…")
                TlsCertPinHelper.resolvePinnedCertSha256(node, resolvedIp).also { sha ->
                    if (sha.isNotBlank()) {
                        emitLog(LogLevel.SUCCESS, "TLS", "已固定证书指纹: ${sha.take(16)}…")
                    } else {
                        emitLog(LogLevel.WARN, "TLS", "未能获取对端证书指纹，将尝试常规 TLS 校验")
                    }
                }
            } else {
                ""
            }

            // 3. Build Xray-core v26 config with smart split routing + split-horizon DNS
            val configJson = XrayConfigBuilder.buildTunConfig(
                node = node,
                settings = settings,
                resolvedServerIp = resolvedIp,
                pinnedPeerCertSha256 = pinnedSha256,
                includeTunInbound = true,
                hasGeoAssets = hasGeoAssets
            )

            // 4. Establish Android TUN interface with Per-App Proxy & CGNAT-safe routes
            val pfd = try {
                buildTunInterface(node, settings)
            } catch (e: Exception) {
                failStart("TUN 接口建立失败: ${e.message}")
                return@launch
            }

            if (pfd == null) {
                failStart("系统拒绝创建 VPN 接口，请重新授予 VPN 权限")
                return@launch
            }
            tunInterface = pfd

            // 5. Hand TUN fd directly to Xray-core native engine
            val controller = Libv2ray.newCoreController(coreCallback)
            coreController = controller
            try {
                controller.startLoop(configJson, pfd.fd)
            } catch (e: Throwable) {
                if (node.allowInsecure) {
                    TlsCertPinHelper.invalidate(resolvedIp, node.port)
                    TlsCertPinHelper.invalidate(node.server, node.port)
                }
                emitLog(LogLevel.ERROR, "XRAY", "Xray 核心启动失败: ${e.message}")
                teardownCoreAndTun()
                failStart("代理核心启动失败: ${e.message ?: "节点参数不兼容"}")
                return@launch
            }

            registerUnderlyingNetworkCallback()

            val connectedAt = System.currentTimeMillis()
            val perAppDesc = when (settings.perAppMode) {
                PerAppProxyMode.ALL_APPS -> "全部应用"
                PerAppProxyMode.ALLOW_LIST -> "仅代理 ${settings.perAppPackages.size} 个应用"
                PerAppProxyMode.BYPASS_LIST -> "绕过 ${settings.perAppPackages.size} 个应用"
            }
            emitLog(
                LogLevel.SUCCESS,
                "TUN",
                "隧道已生效 (fd=${pfd.fd}, MTU=${settings.mtu}, 分应用: $perAppDesc, 网络: ${netLabel.ifBlank { "默认" }})"
            )

            updateAndBroadcastState(
                currentRuntimeState.copy(
                    status = VpnStatus.CONNECTED,
                    connectedSinceMs = connectedAt,
                    coreVersion = coreVersion,
                    activeNetworkLabel = netLabel,
                    geoRulesActive = hasGeoAssets,
                    errorMessage = null
                )
            )

            updateForegroundNotification(
                title = "VortexVPN · 已连接",
                content = "${node.name} · ${settings.routingMode.title} · $perAppDesc"
            )

            startTelemetryLoop(controller)
            runGoogleConnectivityCheck(allowAutoFailover = true)
        }
    }

    private fun buildTunInterface(node: ProxyNodeEntity, settings: VpnSettings): ParcelFileDescriptor? {
        val builder = Builder()
            .setSession("VortexVPN - ${node.name}")
            .setMtu(settings.mtu.coerceIn(1280, 1500))
            .addAddress("10.233.0.2", 30)
            .addDnsServer(settings.dnsServer.ifBlank { "1.1.1.1" })

        if (settings.ipv6Enabled) {
            runCatching { builder.addAddress("fd00:233::2", 126) }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        // Bind current physical underlying network if available
        getActivePhysicalNetwork()?.let { activeNet ->
            lastUnderlyingHandle.set(activeNet.networkHandle)
            runCatching { builder.setUnderlyingNetworks(arrayOf(activeNet)) }
        }

        // Configure Per-App Proxy while guaranteeing our own package NEVER loops into TUN
        when (settings.perAppMode) {
            PerAppProxyMode.ALL_APPS -> {
                runCatching { builder.addDisallowedApplication(packageName) }
            }
            PerAppProxyMode.ALLOW_LIST -> {
                var addedCount = 0
                settings.perAppPackages.forEach { pkg ->
                    if (pkg != packageName) {
                        if (runCatching { builder.addAllowedApplication(pkg) }.isSuccess) {
                            addedCount++
                        }
                    }
                }
                if (addedCount == 0) {
                    emitLog(LogLevel.WARN, "APP", "白名单未匹配到已安装应用，自动回退为全部应用模式")
                    runCatching { builder.addDisallowedApplication(packageName) }
                }
            }
            PerAppProxyMode.BYPASS_LIST -> {
                runCatching { builder.addDisallowedApplication(packageName) }
                settings.perAppPackages.forEach { pkg ->
                    if (pkg != packageName) {
                        runCatching { builder.addDisallowedApplication(pkg) }
                    }
                }
            }
        }

        when (settings.routingMode) {
            RoutingMode.GLOBAL -> {
                builder.addRoute("0.0.0.0", 0)
                if (settings.ipv6Enabled) runCatching { builder.addRoute("::", 0) }
            }
            RoutingMode.BYPASS_LAN, RoutingMode.RULE -> {
                // Excludes RFC1918, loopback, link-local, multicast, AND carrier CGNAT 100.64.0.0/10
                for ((ip, prefix) in XrayConfigBuilder.PUBLIC_NON_LAN_IPV4_ROUTES) {
                    runCatching { builder.addRoute(ip, prefix) }
                }
                if (settings.ipv6Enabled) {
                    runCatching { builder.addRoute("2000::", 3) }
                }
            }
        }

        return builder.establish()
    }

    private fun registerUnderlyingNetworkCallback() {
        unregisterUnderlyingNetworkCallback()
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handleNetworkTransition(network, cm.getNetworkCapabilities(network))
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                ) {
                    val label = formatNetworkLabel(caps)
                    if (label != currentRuntimeState.activeNetworkLabel && currentRuntimeState.status == VpnStatus.CONNECTED) {
                        updateAndBroadcastState(currentRuntimeState.copy(activeNetworkLabel = label))
                    }
                }
            }

            override fun onLost(network: Network) {
                if (lastUnderlyingHandle.get() == network.networkHandle) {
                    emitLog(LogLevel.WARN, "NET", "底层网络连接短暂断开，等待系统切换新网络…")
                }
            }
        }
        networkCallback = callback
        runCatching { cm.registerNetworkCallback(request, callback) }
    }

    private fun unregisterUnderlyingNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(ConnectivityManager::class.java)
        runCatching { cm?.unregisterNetworkCallback(cb) }
    }

    private fun handleNetworkTransition(network: Network, caps: NetworkCapabilities?) {
        val newHandle = network.networkHandle
        val prevHandle = lastUnderlyingHandle.getAndSet(newHandle)
        val label = formatNetworkLabel(caps)

        if (currentRuntimeState.status == VpnStatus.CONNECTED) {
            runCatching { setUnderlyingNetworks(arrayOf(network)) }
            updateAndBroadcastState(currentRuntimeState.copy(activeNetworkLabel = label))
        }

        // Only trigger recovery if the physical network actually changed after tunnel was already established
        if (prevHandle == -1L || prevHandle == newHandle) return
        val snapshot = activeSnapshot ?: return
        if (currentRuntimeState.status != VpnStatus.CONNECTED) return

        ServerAddressResolver.clearCache()
        emitLog(LogLevel.INFO, "NET", "检测到网络切换 -> $label，已更新底层网络绑定")

        if (!snapshot.settings.networkRecoveryEnabled) return

        networkRecoveryJob?.cancel()
        networkRecoveryJob = serviceScope.launch {
            delay(900L)
            val ctrl = coreController ?: return@launch
            if (!ctrl.isRunning) return@launch
            val probeOk = runCatching { ctrl.measureDelay(GOOGLE_CHECK_URL) > 0L }.getOrDefault(false)
            if (probeOk) {
                emitLog(LogLevel.SUCCESS, "NET", "切网后隧道探测正常，无需重建")
            } else {
                emitLog(LogLevel.WARN, "NET", "切网后检测到旧连接失效，正在自动无感重建 Xray 隧道…")
                startTunnelFromSnapshot(snapshot, isReload = true)
            }
        }
    }

    private fun runGoogleConnectivityCheck(allowAutoFailover: Boolean) {
        val controller = coreController ?: return
        if (!controller.isRunning) return

        googleCheckJob?.cancel()
        googleCheckJob = serviceScope.launch {
            updateAndBroadcastState(currentRuntimeState.copy(isCheckingGoogle = true))
            emitLog(LogLevel.INFO, "VERIFY", "正在通过当前隧道验证 Google 连通性 (generate_204)…")
            try {
                val delayMs = controller.measureDelay(GOOGLE_CHECK_URL)
                if (delayMs <= 0L) throw IllegalStateException("超时无响应")
                updateAndBroadcastState(
                    currentRuntimeState.copy(
                        isCheckingGoogle = false,
                        googleCheckMs = delayMs,
                        handshakeLatencyMs = delayMs.toInt()
                    )
                )
                emitLog(LogLevel.SUCCESS, "VERIFY", "Google 连通性验证通过！响应耗时 ${delayMs}ms")
            } catch (e: Throwable) {
                activeSnapshot?.activeNode?.let { activeNode ->
                    if (activeNode.allowInsecure) {
                        TlsCertPinHelper.invalidate(activeNode.server, activeNode.port)
                    }
                }
                updateAndBroadcastState(
                    currentRuntimeState.copy(
                        isCheckingGoogle = false,
                        googleCheckMs = VpnRuntimeState.GOOGLE_CHECK_FAILED
                    )
                )
                emitLog(LogLevel.WARN, "VERIFY", "Google 连通性检测失败: ${e.message ?: "超时"}")

                if (allowAutoFailover) {
                    tryAutoFailover()
                }
            }
        }
    }

    private fun tryAutoFailover() {
        val snapshot = activeSnapshot ?: return
        if (!snapshot.settings.autoFailoverEnabled) return
        failedNodeIds.add(snapshot.activeNode.id)

        val nextBackup = snapshot.backupNodes.firstOrNull { candidate ->
            candidate.id != snapshot.activeNode.id && candidate.id !in failedNodeIds
        } ?: return

        emitLog(
            LogLevel.WARN,
            "FAILOVER",
            "自动故障转移：切换至备用节点「${nextBackup.name}」(${nextBackup.server}:${nextBackup.port})"
        )
        val updatedSnapshot = snapshot.copy(
            activeNode = nextBackup,
            settings = snapshot.settings.copy(selectedNodeId = nextBackup.id)
        )
        VpnServiceSnapshotStore.save(applicationContext, updatedSnapshot)
        VpnIpcBridge.broadcastFailoverNode(applicationContext, nextBackup.id)
        startTunnelFromSnapshot(updatedSnapshot, isReload = true)
    }

    private fun startTelemetryLoop(controller: CoreController) {
        telemetryJob?.cancel()
        telemetryJob = serviceScope.launch {
            var sessionRx = 0L
            var sessionTx = 0L
            var lastUidRx = TrafficStats.getUidRxBytes(android.os.Process.myUid()).coerceAtLeast(0L)
            var lastUidTx = TrafficStats.getUidTxBytes(android.os.Process.myUid()).coerceAtLeast(0L)

            while (isActive && controller.isRunning) {
                delay(1000L)
                val (xrayUp, xrayDown) = parseXrayStats(
                    runCatching { controller.queryAllOutboundTrafficStats() }.getOrDefault("")
                )

                val curUidRx = TrafficStats.getUidRxBytes(android.os.Process.myUid()).coerceAtLeast(0L)
                val curUidTx = TrafficStats.getUidTxBytes(android.os.Process.myUid()).coerceAtLeast(0L)
                val uidDeltaRx = (curUidRx - lastUidRx).coerceAtLeast(0L)
                val uidDeltaTx = (curUidTx - lastUidTx).coerceAtLeast(0L)
                lastUidRx = curUidRx
                lastUidTx = curUidTx

                val deltaDown = if (xrayDown > 0L) xrayDown else uidDeltaRx
                val deltaUp = if (xrayUp > 0L) xrayUp else uidDeltaTx

                sessionRx += deltaDown
                sessionTx += deltaUp

                val updated = currentRuntimeState.copy(
                    downloadSpeedBps = deltaDown,
                    uploadSpeedBps = deltaUp,
                    totalDownloadBytes = sessionRx,
                    totalUploadBytes = sessionTx
                )
                currentRuntimeState = updated
                VpnIpcBridge.broadcastState(applicationContext, updated, appendSpeedSample = true)
            }
        }
    }

    private fun parseXrayStats(raw: String): Pair<Long, Long> {
        if (raw.isBlank()) return 0L to 0L
        var uplink = 0L
        var downlink = 0L
        raw.split(";").forEach { entry ->
            val parts = entry.split(",")
            if (parts.size == 3) {
                val tag = parts[0].trim()
                val dir = parts[1].trim().lowercase()
                val value = parts[2].trim().toLongOrNull() ?: 0L
                if (tag == "proxy" || tag == "direct") {
                    if (dir == "uplink") uplink += value
                    if (dir == "downlink") downlink += value
                }
            }
        }
        return uplink to downlink
    }

    private fun getActivePhysicalNetwork(): Network? {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return null
        val active = cm.activeNetwork
        if (active != null) {
            val caps = cm.getNetworkCapabilities(active)
            if (caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            ) {
                return active
            }
        }
        return null
    }

    private fun detectCurrentNetworkLabel(): String {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return ""
        val net = getActivePhysicalNetwork() ?: return ""
        return formatNetworkLabel(cm.getNetworkCapabilities(net))
    }

    private fun formatNetworkLabel(caps: NetworkCapabilities?): String {
        if (caps == null) return ""
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "蜂窝数据"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "以太网"
            else -> "在线"
        }
    }

    private fun updateAndBroadcastState(state: VpnRuntimeState) {
        val statusChanged = currentRuntimeState.status != state.status
        currentRuntimeState = state
        VpnIpcBridge.broadcastState(applicationContext, state, appendSpeedSample = false)
        if (statusChanged) {
            VortexTileService.requestTileRefresh(applicationContext)
        }
    }

    private fun emitLog(level: LogLevel, tag: String, message: String) {
        VpnIpcBridge.broadcastLog(applicationContext, level, tag, message)
    }

    private fun failStart(message: String) {
        emitLog(LogLevel.ERROR, "TUN", message)
        VpnServiceSnapshotStore.markInactive(applicationContext)
        updateAndBroadcastState(
            currentRuntimeState.copy(
                status = VpnStatus.ERROR,
                errorMessage = message
            )
        )
        unregisterUnderlyingNetworkCallback()
        stopForegroundCompat()
        stopSelf()
    }

    private fun stopTunnel(userInitiated: Boolean) {
        startJob?.cancel()
        googleCheckJob?.cancel()
        networkRecoveryJob?.cancel()
        unregisterUnderlyingNetworkCallback()
        teardownCoreAndTun()
        VpnServiceSnapshotStore.markInactive(applicationContext)
        lastUnderlyingHandle.set(-1L)
        updateAndBroadcastState(VpnRuntimeState(status = VpnStatus.DISCONNECTED))
        emitLog(
            LogLevel.INFO,
            "TUN",
            if (userInitiated) "用户已主动断开 VPN 隧道" else "VPN 隧道已关闭"
        )
        stopForegroundCompat()
        stopSelf()
    }

    private fun teardownCoreAndTun() {
        telemetryJob?.cancel()
        telemetryJob = null
        runCatching {
            coreController?.let { ctrl ->
                if (ctrl.isRunning) {
                    ctrl.stopLoop()
                }
            }
        }
        coreController = null
        runCatching { tunInterface?.close() }
        tunInterface = null
    }

    override fun onRevoke() {
        emitLog(LogLevel.WARN, "TUN", "系统撤销了 VPN 授权，隧道已断开")
        stopTunnel(userInitiated = false)
        super.onRevoke()
    }

    override fun onDestroy() {
        unregisterUnderlyingNetworkCallback()
        teardownCoreAndTun()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_notification_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateForegroundNotification(title: String, content: String) {
        val notification = buildNotification(title, content)
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
    }

    private fun buildNotification(title: String, content: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectIntent = Intent(this, VortexVpnService::class.java).apply {
            action = ACTION_DISCONNECT
        }
        val disconnectPendingIntent = PendingIntent.getService(
            this,
            1,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(contentPendingIntent)
            .addAction(
                0,
                getString(R.string.vpn_notification_disconnect),
                disconnectPendingIntent
            )
            .build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    companion object {
        const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
        const val ACTION_RELOAD = "com.example.vpn.ACTION_RELOAD"
        const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"
        const val ACTION_CHECK_GOOGLE = "com.example.vpn.ACTION_CHECK_GOOGLE"
        const val ACTION_CLEAR_CERT_CACHE = "com.example.vpn.ACTION_CLEAR_CERT_CACHE"
        const val ACTION_SYNC_STATE = "com.example.vpn.ACTION_SYNC_STATE"

        const val GOOGLE_CHECK_URL = "https://www.google.com/generate_204"

        private const val CHANNEL_ID = "vortex_vpn_status"
        private const val NOTIFICATION_ID = 1001

        private val coreEnvInitialized = AtomicBoolean(false)

        fun ensureCoreEnvInitialized(context: Context) {
            if (coreEnvInitialized.compareAndSet(false, true)) {
                try {
                    val appCtx = context.applicationContext
                    Seq.setContext(appCtx)
                    val assetPath = appCtx.filesDir.absolutePath
                    val rawKey = MessageDigest.getInstance("SHA-256")
                        .digest("${appCtx.packageName}:${Build.MODEL}".toByteArray())
                    val xudpKey = Base64.encodeToString(
                        rawKey,
                        Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE
                    )
                    Libv2ray.initCoreEnv(assetPath, xudpKey)
                } catch (t: Throwable) {
                    coreEnvInitialized.set(false)
                    throw t
                }
            }
        }

        fun createConnectIntent(context: Context, reload: Boolean = false): Intent =
            Intent(context, VortexVpnService::class.java).apply {
                action = if (reload) ACTION_RELOAD else ACTION_CONNECT
            }

        fun createDisconnectIntent(context: Context): Intent =
            Intent(context, VortexVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }

        fun createCheckGoogleIntent(context: Context): Intent =
            Intent(context, VortexVpnService::class.java).apply {
                action = ACTION_CHECK_GOOGLE
            }

        fun createClearCertCacheIntent(context: Context): Intent =
            Intent(context, VortexVpnService::class.java).apply {
                action = ACTION_CLEAR_CERT_CACHE
            }
    }
}
