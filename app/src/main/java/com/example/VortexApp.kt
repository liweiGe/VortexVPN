package com.example

import android.app.ActivityManager
import android.app.Application
import android.os.Build
import android.os.Process
import com.example.data.local.VortexDatabase
import com.example.data.local.VpnPreferences
import com.example.data.network.LatencyTester
import com.example.data.repository.VortexRepository
import com.example.vpn.VpnIpcBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VortexApp : Application() {

    lateinit var repository: VortexRepository
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Keep the isolated `:vpn` process lightweight and avoid cross-process Room/DataStore locks
        if (isVpnProcess()) {
            return
        }

        val database = VortexDatabase.getInstance(this)
        val preferences = VpnPreferences(this)
        repository = VortexRepository(
            dao = database.vortexDao(),
            preferences = preferences,
            latencyTester = LatencyTester(appContext = this)
        )

        VpnIpcBridge.registerUiReceiver(this) { failoverNodeId ->
            appScope.launch {
                repository.selectNode(failoverNodeId)
            }
        }
    }

    private fun isVpnProcess(): Boolean {
        val processName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getProcessName()
        } else {
            val pid = Process.myPid()
            val am = getSystemService(ActivityManager::class.java)
            am?.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName.orEmpty()
        }
        return processName.endsWith(":vpn")
    }
}
