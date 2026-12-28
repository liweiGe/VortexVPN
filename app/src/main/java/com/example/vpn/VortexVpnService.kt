package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.TrafficStats
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.VortexApp
import com.example.data.local.VortexDatabase
import com.example.data.model.LogLevel
import com.example.data.model.RoutingMode
import com.example.data.model.SpeedSample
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

/**
 * Real Android VpnService backed by Xray-core (AndroidLibXrayLite / libv2ray).
 * Establishes the OS TUN interface and passes its file descriptor directly to
 * Xray-core's native TUN inbound so all device traffic (TCP/UDP/DNS) is encrypted
 * and forwarded through the selected VLESS/Trojan/VMess/Shadowsocks/Hysteria2 server.
 */
class VortexVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null
    private var coreController: CoreController? = null
    private var startJob: Job? = null
    private var telemetryJob: Job? = null
    private var googleCheckJob: Job? = null

    private val coreCallback = object : CoreCallbackHandler {
        override fun startup(): Long {
            VpnRuntimeBus.appendLog(LogLevel.SUCCESS, "XRAY", "Xray-core 引擎启动回调：运行中")
            return 0L
        }

        override fun shutdown(): Long {
            VpnRuntimeBus.appendLog(LogLevel.INFO, "XRAY", "Xray-core 引擎已停止")
            return 0L
        }

        override fun onEmitStatus(p0: Long, p1: String?): Long {
            if (!p1.isNullOrBlank()) {
                VpnRuntimeBus.appendLog(LogLevel.INFO, "XRAY", p1)
            }
            return 0L
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                stopTunnel(userInitiated = true)
                return START_NOT_STICKY
            }
            ACTION_CHECK_GOOGLE -> {
                runGoogleConnectivityCheck()
                return START_STICKY
            }
            ACTION_CONNECT -> {
                val nodeId = intent.getLongExtra(EXTRA_NODE_ID, -1L)
                val dns = intent.getStringExtra(EXTRA_DNS).orEmpty().ifEmpty { "1.1.1.1" }
                val mtu = intent.getIntExtra(EXTRA_MTU, 1500).coerceIn(1280, 1500)
                val routingMode = runCatching {
                    RoutingMode.valueOf(
                        intent.getStringExtra(EXTRA_ROUTING_MODE) ?: RoutingMode.BYPASS_LAN.name
                    )
                }.getOrDefault(RoutingMode.BYPASS_LAN)
                val ipv6 = intent.getBooleanExtra(EXTRA_IPV6, false)

                startTunnel(
                    nodeId = nodeId,
                    settings = VpnSettings(
                        selectedNodeId = nodeId,
                        routingMode = routingMode,
                        dnsServer = dns,
                        mtu = mtu,
                        ipv6Enabled = ipv6
                    )
                )
            }
        }
        return START_STICKY
    }

    private fun startTunnel(nodeId: Long, settings: VpnSettings) {
        startJob?.cancel()
        googleCheckJob?.cancel()
        teardownCoreAndTun()

        ensureNotificationChannel()
        startForegroundCompat(
            buildNotification(
                title = "VortexVPN · 正在启动 Xray 核心",
                content = "正在初始化 TUN 隧道与节点连接…"
            )
        )

        startJob = serviceScope.launch {
            val node = VortexDatabase.getInstance(applicationContext).vortexDao().getNodeById(nodeId)
            if (node == null) {
                failStart("未找到节点配置，请重新选择节点")
                return@launch
            }

            // Initialize Xray-core environment once per process
            val coreVersion = try {
                ensureCoreEnvInitialized(applicationContext)
                Libv2ray.checkVersionX()
            } catch (e: Throwable) {
                failStart("Xray 核心初始化失败: ${e.message}")
                return@launch
            }

            VpnRuntimeBus.updateState {
                VpnRuntimeState(
                    status = VpnStatus.CONNECTING,
                    activeNodeId = node.id,
                    activeNodeName = node.name,
                    activeNodeServer = "${node.server}:${node.port}",
                    activeNodeProtocol = node.protocol,
                    coreVersion = coreVersion
                )
            }
            VpnRuntimeBus.appendLog(
                LogLevel.INFO,
                "TUN",
                "启动核心 ($coreVersion) | 节点: [${node.protocol}] ${node.name} (${node.server}:${node.port}) | 模式: ${settings.routingMode.title}"
            )

            // 1. Pre-resolve server domain to IP via Android native DNS (Go inside Android has no /etc/resolv.conf)
            val resolvedIp = ServerAddressResolver.resolveToIp(node.server, preferIpv6 = settings.ipv6Enabled)
            if (resolvedIp != node.server) {
                VpnRuntimeBus.appendLog(LogLevel.INFO, "DNS", "已解析节点域名 ${node.server} -> $resolvedIp")
            }

            // 2. Resolve peer TLS cert SHA-256 if node uses skip-cert-verify / allowInsecure (Xray v26 requirement)
            val pinnedSha256 = if (node.allowInsecure) {
                VpnRuntimeBus.appendLog(LogLevel.INFO, "TLS", "节点启用 skip-cert-verify，正在获取证书指纹 (pinnedPeerCertSha256)…")
                TlsCertPinHelper.resolvePinnedCertSha256(node, resolvedIp).also { sha ->
                    if (sha.isNotBlank()) {
                        VpnRuntimeBus.appendLog(LogLevel.SUCCESS, "TLS", "已固定证书指纹: ${sha.take(16)}…")
                    } else {
                        VpnRuntimeBus.appendLog(LogLevel.WARN, "TLS", "未能获取对端证书指纹，将尝试常规 TLS 校验")
                    }
                }
            } else {
                ""
            }

            // 3. Build Xray-core v26 JSON config with native TUN inbound and pre-resolved server IP
            val configJson = XrayConfigBuilder.buildTunConfig(
                node = node,
                settings = settings,
                resolvedServerIp = resolvedIp,
                pinnedPeerCertSha256 = pinnedSha256,
                includeTunInbound = true
            )

            // 2. Establish real Android VpnService TUN interface
            val pfd = try {
                val builder = Builder()
                    .setSession("VortexVPN - ${node.name}")
                    .setMtu(settings.mtu)
                    .addAddress("10.233.0.2", 30)
                    .addDnsServer(settings.dnsServer.ifBlank { "1.1.1.1" })

                if (settings.ipv6Enabled) {
                    runCatching { builder.addAddress("fd00:233::2", 126) }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    builder.setMetered(false)
                }

                // CRITICAL: Exclude our own package so Xray's outbound proxy sockets bypass TUN (no loop!)
                runCatching { builder.addDisallowedApplication(packageName) }

                when (settings.routingMode) {
                    RoutingMode.GLOBAL -> {
                        builder.addRoute("0.0.0.0", 0)
                        if (settings.ipv6Enabled) runCatching { builder.addRoute("::", 0) }
                    }
                    RoutingMode.BYPASS_LAN, RoutingMode.RULE -> {
                        addPublicNonLanRoutes(builder)
                        if (settings.ipv6Enabled) {
                            runCatching { builder.addRoute("2000::", 3) }
                        }
                    }
                }

                builder.establish()
            } catch (e: Exception) {
                failStart("TUN 接口建立失败: ${e.message}")
                return@launch
            }

            if (pfd == null) {
                failStart("系统拒绝创建 VPN 接口，请重新授予 VPN 权限")
                return@launch
            }
            tunInterface = pfd

            // 3. Hand TUN file descriptor directly to Xray-core native engine!
            val controller = Libv2ray.newCoreController(coreCallback)
            coreController = controller
            try {
                controller.startLoop(configJson, pfd.fd)
            } catch (e: Throwable) {
                VpnRuntimeBus.appendLog(LogLevel.ERROR, "XRAY", "Xray 核心启动失败: ${e.message}")
                teardownCoreAndTun()
                failStart("代理核心启动失败: ${e.message ?: "节点参数不兼容"}")
                return@launch
            }

            val connectedAt = System.currentTimeMillis()
            VpnRuntimeBus.appendLog(
                LogLevel.SUCCESS,
                "TUN",
                "代理隧道已生效 (TUN fd=${pfd.fd}, MTU=${settings.mtu}, DNS=${settings.dnsServer})"
            )

            VpnRuntimeBus.updateState {
                it.copy(
                    status = VpnStatus.CONNECTED,
                    connectedSinceMs = connectedAt,
                    coreVersion = coreVersion,
                    errorMessage = null
                )
            }

            val connectedNotification = buildNotification(
                title = "VortexVPN · 已连接",
                content = "${node.name} · ${node.protocol} · ${settings.routingMode.title}"
            )
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, connectedNotification)

            startTelemetryLoop(controller)
            runGoogleConnectivityCheck()
        }
    }

    private fun runGoogleConnectivityCheck() {
        val controller = coreController ?: return
        if (!controller.isRunning) return

        googleCheckJob?.cancel()
        googleCheckJob = serviceScope.launch {
            VpnRuntimeBus.updateState { it.copy(isCheckingGoogle = true) }
            VpnRuntimeBus.appendLog(LogLevel.INFO, "VERIFY", "正在通过当前隧道访问 Google (generate_204) 验证真实代理连通性…")
            try {
                val delayMs = controller.measureDelay(GOOGLE_CHECK_URL)
                VpnRuntimeBus.updateState {
                    it.copy(
                        isCheckingGoogle = false,
                        googleCheckMs = delayMs,
                        handshakeLatencyMs = delayMs.toInt()
                    )
                }
                VpnRuntimeBus.appendLog(
                    LogLevel.SUCCESS,
                    "VERIFY",
                    "Google 连通性验证成功！经由代理响应耗时 ${delayMs}ms"
                )
            } catch (e: Throwable) {
                VpnRuntimeBus.updateState {
                    it.copy(
                        isCheckingGoogle = false,
                        googleCheckMs = VpnRuntimeState.GOOGLE_CHECK_FAILED
                    )
                }
                VpnRuntimeBus.appendLog(
                    LogLevel.WARN,
                    "VERIFY",
                    "Google 代理连通性检测失败: ${e.message ?: "超时"}，建议切换其他节点"
                )
            }
        }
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

                val sample = SpeedSample(
                    timestampMs = System.currentTimeMillis(),
                    downloadBytesPerSec = deltaDown,
                    uploadBytesPerSec = deltaUp
                )

                VpnRuntimeBus.updateState { current ->
                    current.copy(
                        downloadSpeedBps = deltaDown,
                        uploadSpeedBps = deltaUp,
                        totalDownloadBytes = sessionRx,
                        totalUploadBytes = sessionTx,
                        speedHistory = (current.speedHistory + sample).takeLast(32)
                    )
                }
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

    private fun addPublicNonLanRoutes(builder: Builder) {
        val routes = listOf(
            "0.0.0.0" to 5,
            "8.0.0.0" to 7,
            "11.0.0.0" to 8,
            "12.0.0.0" to 6,
            "16.0.0.0" to 4,
            "32.0.0.0" to 3,
            "64.0.0.0" to 2,
            "128.0.0.0" to 3,
            "160.0.0.0" to 5,
            "168.0.0.0" to 6,
            "172.0.0.0" to 12,
            "172.32.0.0" to 11,
            "172.64.0.0" to 10,
            "172.128.0.0" to 9,
            "173.0.0.0" to 8,
            "174.0.0.0" to 7,
            "176.0.0.0" to 4,
            "192.0.0.0" to 9,
            "192.128.0.0" to 11,
            "192.160.0.0" to 13,
            "192.169.0.0" to 16,
            "192.170.0.0" to 15,
            "192.172.0.0" to 14,
            "192.176.0.0" to 12,
            "192.192.0.0" to 10,
            "193.0.0.0" to 8,
            "194.0.0.0" to 7,
            "196.0.0.0" to 6,
            "200.0.0.0" to 5,
            "208.0.0.0" to 4
        )
        for ((ip, prefix) in routes) {
            runCatching { builder.addRoute(ip, prefix) }
        }
    }

    private fun failStart(message: String) {
        VpnRuntimeBus.appendLog(LogLevel.ERROR, "TUN", message)
        VpnRuntimeBus.updateState {
            it.copy(
                status = VpnStatus.ERROR,
                errorMessage = message
            )
        }
        stopForegroundCompat()
        stopSelf()
    }

    private fun stopTunnel(userInitiated: Boolean) {
        startJob?.cancel()
        googleCheckJob?.cancel()
        teardownCoreAndTun()
        VpnRuntimeBus.updateState {
            VpnRuntimeState(status = VpnStatus.DISCONNECTED)
        }
        VpnRuntimeBus.appendLog(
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
        VpnRuntimeBus.appendLog(LogLevel.WARN, "TUN", "系统撤销了 VPN 授权，隧道已断开")
        stopTunnel(userInitiated = false)
        super.onRevoke()
    }

    override fun onDestroy() {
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
        const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"
        const val ACTION_CHECK_GOOGLE = "com.example.vpn.ACTION_CHECK_GOOGLE"

        const val EXTRA_NODE_ID = "extra_node_id"
        const val EXTRA_DNS = "extra_dns"
        const val EXTRA_MTU = "extra_mtu"
        const val EXTRA_ROUTING_MODE = "extra_routing_mode"
        const val EXTRA_IPV6 = "extra_ipv6"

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

        fun createConnectIntent(
            context: Context,
            nodeId: Long,
            dns: String,
            mtu: Int,
            routingMode: RoutingMode,
            ipv6: Boolean
        ): Intent = Intent(context, VortexVpnService::class.java).apply {
            action = ACTION_CONNECT
            putExtra(EXTRA_NODE_ID, nodeId)
            putExtra(EXTRA_DNS, dns)
            putExtra(EXTRA_MTU, mtu)
            putExtra(EXTRA_ROUTING_MODE, routingMode.name)
            putExtra(EXTRA_IPV6, ipv6)
        }

        fun createDisconnectIntent(context: Context): Intent =
            Intent(context, VortexVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }

        fun createCheckGoogleIntent(context: Context): Intent =
            Intent(context, VortexVpnService::class.java).apply {
                action = ACTION_CHECK_GOOGLE
            }
    }
}
