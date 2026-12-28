package com.example.vpn

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.MainActivity

/**
 * Android Quick Settings Tile (minSdk 24+) enabling one-tap VPN connect/disconnect
 * directly from the notification shade without opening the app.
 */
class VortexTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val snapshot = VpnServiceSnapshotStore.load(applicationContext)
        if (snapshot == null) {
            openMainActivity()
            return
        }

        if (snapshot.wasActive) {
            VpnServiceSnapshotStore.markInactive(applicationContext)
            startService(VortexVpnService.createDisconnectIntent(applicationContext))
            updateTileUi(active = false, subtitle = "已断开")
        } else {
            val prepareIntent = VpnService.prepare(this)
            if (prepareIntent != null) {
                // VPN consent not yet granted — launch MainActivity to trigger system prompt
                openMainActivity()
                return
            }
            VpnServiceSnapshotStore.save(
                applicationContext,
                snapshot.copy(wasActive = true)
            )
            val connectIntent = VortexVpnService.createConnectIntent(applicationContext, reload = false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(connectIntent)
            } else {
                startService(connectIntent)
            }
            updateTileUi(active = true, subtitle = snapshot.activeNode.name)
        }
    }

    private fun refreshTileState() {
        val snapshot = VpnServiceSnapshotStore.load(applicationContext)
        if (snapshot == null) {
            updateTileUi(active = false, subtitle = "未配置节点")
        } else if (snapshot.wasActive) {
            updateTileUi(active = true, subtitle = snapshot.activeNode.name)
        } else {
            updateTileUi(active = false, subtitle = snapshot.activeNode.name)
        }
    }

    private fun updateTileUi(active: Boolean, subtitle: String) {
        val tile = qsTile ?: return
        tile.label = "VortexVPN"
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitle
        }
        tile.updateTile()
    }

    private fun openMainActivity() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                2001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        fun requestTileRefresh(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, VortexTileService::class.java)
                )
            }
        }
    }
}
