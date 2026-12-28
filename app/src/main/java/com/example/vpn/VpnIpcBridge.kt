package com.example.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Process
import androidx.core.content.ContextCompat
import com.example.data.model.LogLevel
import com.example.data.model.SpeedSample
import com.example.data.model.VpnRuntimeState
import com.example.data.model.VpnStatus

/**
 * Package-private IPC bridge syncing VpnRuntimeState, real-time diagnostic logs,
 * and automatic node failover events from the isolated `:vpn` process back to the UI process.
 */
object VpnIpcBridge {

    private const val ACTION_IPC_STATE = "com.example.vpn.IPC_STATE_UPDATE"
    private const val ACTION_IPC_LOG = "com.example.vpn.IPC_LOG_APPEND"
    private const val ACTION_IPC_FAILOVER = "com.example.vpn.IPC_NODE_FAILOVER"

    private const val EXTRA_SENDER_PID = "sender_pid"
    private const val EXTRA_STATUS = "status"
    private const val EXTRA_NODE_ID = "node_id"
    private const val EXTRA_NODE_NAME = "node_name"
    private const val EXTRA_NODE_SERVER = "node_server"
    private const val EXTRA_NODE_PROTOCOL = "node_protocol"
    private const val EXTRA_CORE_VERSION = "core_version"
    private const val EXTRA_CONNECTED_SINCE = "connected_since"
    private const val EXTRA_DOWN_BPS = "down_bps"
    private const val EXTRA_UP_BPS = "up_bps"
    private const val EXTRA_TOTAL_DOWN = "total_down"
    private const val EXTRA_TOTAL_UP = "total_up"
    private const val EXTRA_HANDSHAKE_MS = "handshake_ms"
    private const val EXTRA_GOOGLE_MS = "google_ms"
    private const val EXTRA_CHECKING_GOOGLE = "checking_google"
    private const val EXTRA_NET_LABEL = "net_label"
    private const val EXTRA_GEO_ACTIVE = "geo_active"
    private const val EXTRA_ERROR_MSG = "error_msg"
    private const val EXTRA_APPEND_SAMPLE = "append_sample"

    private const val EXTRA_LOG_LEVEL = "log_level"
    private const val EXTRA_LOG_TAG = "log_tag"
    private const val EXTRA_LOG_MSG = "log_msg"

    fun broadcastState(context: Context, state: VpnRuntimeState, appendSpeedSample: Boolean = false) {
        VpnRuntimeBus.updateState { state }
        val intent = Intent(ACTION_IPC_STATE).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_SENDER_PID, Process.myPid())
            putExtra(EXTRA_STATUS, state.status.name)
            putExtra(EXTRA_NODE_ID, state.activeNodeId ?: -1L)
            putExtra(EXTRA_NODE_NAME, state.activeNodeName)
            putExtra(EXTRA_NODE_SERVER, state.activeNodeServer)
            putExtra(EXTRA_NODE_PROTOCOL, state.activeNodeProtocol)
            putExtra(EXTRA_CORE_VERSION, state.coreVersion)
            putExtra(EXTRA_CONNECTED_SINCE, state.connectedSinceMs)
            putExtra(EXTRA_DOWN_BPS, state.downloadSpeedBps)
            putExtra(EXTRA_UP_BPS, state.uploadSpeedBps)
            putExtra(EXTRA_TOTAL_DOWN, state.totalDownloadBytes)
            putExtra(EXTRA_TOTAL_UP, state.totalUploadBytes)
            putExtra(EXTRA_HANDSHAKE_MS, state.handshakeLatencyMs)
            putExtra(EXTRA_GOOGLE_MS, state.googleCheckMs)
            putExtra(EXTRA_CHECKING_GOOGLE, state.isCheckingGoogle)
            putExtra(EXTRA_NET_LABEL, state.activeNetworkLabel)
            putExtra(EXTRA_GEO_ACTIVE, state.geoRulesActive)
            putExtra(EXTRA_ERROR_MSG, state.errorMessage)
            putExtra(EXTRA_APPEND_SAMPLE, appendSpeedSample)
        }
        runCatching { context.sendBroadcast(intent) }
    }

    fun broadcastLog(context: Context, level: LogLevel, tag: String, message: String) {
        VpnRuntimeBus.appendLog(level, tag, message)
        val intent = Intent(ACTION_IPC_LOG).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_SENDER_PID, Process.myPid())
            putExtra(EXTRA_LOG_LEVEL, level.name)
            putExtra(EXTRA_LOG_TAG, tag)
            putExtra(EXTRA_LOG_MSG, message)
        }
        runCatching { context.sendBroadcast(intent) }
    }

    fun broadcastFailoverNode(context: Context, newNodeId: Long) {
        val intent = Intent(ACTION_IPC_FAILOVER).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_SENDER_PID, Process.myPid())
            putExtra(EXTRA_NODE_ID, newNodeId)
        }
        runCatching { context.sendBroadcast(intent) }
    }

    fun registerUiReceiver(
        appContext: Context,
        onFailoverNode: (Long) -> Unit
    ): BroadcastReceiver {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent == null) return
                // Avoid double-applying if running in the same process (e.g. unit tests)
                val senderPid = intent.getIntExtra(EXTRA_SENDER_PID, -1)
                if (senderPid == Process.myPid()) return

                when (intent.action) {
                    ACTION_IPC_STATE -> {
                        val status = runCatching {
                            VpnStatus.valueOf(intent.getStringExtra(EXTRA_STATUS) ?: VpnStatus.DISCONNECTED.name)
                        }.getOrDefault(VpnStatus.DISCONNECTED)
                        val nodeId = intent.getLongExtra(EXTRA_NODE_ID, -1L).takeIf { it > 0L }
                        val downBps = intent.getLongExtra(EXTRA_DOWN_BPS, 0L)
                        val upBps = intent.getLongExtra(EXTRA_UP_BPS, 0L)
                        val appendSample = intent.getBooleanExtra(EXTRA_APPEND_SAMPLE, false)

                        VpnRuntimeBus.updateState { current ->
                            val history = when {
                                status == VpnStatus.DISCONNECTED -> emptyList()
                                appendSample -> (current.speedHistory + SpeedSample(
                                    timestampMs = System.currentTimeMillis(),
                                    downloadBytesPerSec = downBps,
                                    uploadBytesPerSec = upBps
                                )).takeLast(32)
                                else -> current.speedHistory
                            }
                            current.copy(
                                status = status,
                                activeNodeId = nodeId,
                                activeNodeName = intent.getStringExtra(EXTRA_NODE_NAME).orEmpty(),
                                activeNodeServer = intent.getStringExtra(EXTRA_NODE_SERVER).orEmpty(),
                                activeNodeProtocol = intent.getStringExtra(EXTRA_NODE_PROTOCOL).orEmpty(),
                                coreVersion = intent.getStringExtra(EXTRA_CORE_VERSION).orEmpty(),
                                connectedSinceMs = intent.getLongExtra(EXTRA_CONNECTED_SINCE, 0L),
                                downloadSpeedBps = downBps,
                                uploadSpeedBps = upBps,
                                totalDownloadBytes = intent.getLongExtra(EXTRA_TOTAL_DOWN, 0L),
                                totalUploadBytes = intent.getLongExtra(EXTRA_TOTAL_UP, 0L),
                                handshakeLatencyMs = intent.getIntExtra(EXTRA_HANDSHAKE_MS, -1),
                                googleCheckMs = intent.getLongExtra(EXTRA_GOOGLE_MS, VpnRuntimeState.GOOGLE_CHECK_IDLE),
                                isCheckingGoogle = intent.getBooleanExtra(EXTRA_CHECKING_GOOGLE, false),
                                activeNetworkLabel = intent.getStringExtra(EXTRA_NET_LABEL).orEmpty(),
                                geoRulesActive = intent.getBooleanExtra(EXTRA_GEO_ACTIVE, false),
                                errorMessage = intent.getStringExtra(EXTRA_ERROR_MSG),
                                speedHistory = history
                            )
                        }
                    }

                    ACTION_IPC_LOG -> {
                        val level = runCatching {
                            LogLevel.valueOf(intent.getStringExtra(EXTRA_LOG_LEVEL) ?: LogLevel.INFO.name)
                        }.getOrDefault(LogLevel.INFO)
                        val tag = intent.getStringExtra(EXTRA_LOG_TAG).orEmpty()
                        val msg = intent.getStringExtra(EXTRA_LOG_MSG).orEmpty()
                        if (msg.isNotBlank()) {
                            VpnRuntimeBus.appendLog(level, tag, msg)
                        }
                    }

                    ACTION_IPC_FAILOVER -> {
                        val newNodeId = intent.getLongExtra(EXTRA_NODE_ID, -1L)
                        if (newNodeId > 0L) {
                            onFailoverNode(newNodeId)
                        }
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(ACTION_IPC_STATE)
            addAction(ACTION_IPC_LOG)
            addAction(ACTION_IPC_FAILOVER)
        }
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        return receiver
    }
}
