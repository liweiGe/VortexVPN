package com.example.vpn

import com.example.data.model.LogEntry
import com.example.data.model.LogLevel
import com.example.data.model.VpnRuntimeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Process-scoped reactive state bus shared between VortexVpnService and UI ViewModels.
 */
object VpnRuntimeBus {

    private const val MAX_LOGS = 200

    private val _runtimeState = MutableStateFlow(VpnRuntimeState())
    val runtimeState: StateFlow<VpnRuntimeState> = _runtimeState.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    fun updateState(transform: (VpnRuntimeState) -> VpnRuntimeState) {
        _runtimeState.update(transform)
    }

    fun appendLog(level: LogLevel, tag: String, message: String) {
        val entry = LogEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = message
        )
        _logs.update { current ->
            (current + entry).takeLast(MAX_LOGS)
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }
}
