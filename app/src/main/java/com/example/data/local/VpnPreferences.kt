package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.RoutingMode
import com.example.data.model.VpnSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.vpnDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vortex_vpn_prefs"
)

class VpnPreferences(private val context: Context) {

    private object Keys {
        val SELECTED_NODE_ID = longPreferencesKey("selected_node_id")
        val ROUTING_MODE = stringPreferencesKey("routing_mode")
        val DNS_SERVER = stringPreferencesKey("dns_server")
        val MTU = intPreferencesKey("mtu")
        val IPV6_ENABLED = booleanPreferencesKey("ipv6_enabled")
        val AUTO_PING_ON_SYNC = booleanPreferencesKey("auto_ping_on_sync")
    }

    val settingsFlow: Flow<VpnSettings> = context.vpnDataStore.data.map { prefs ->
        val selectedId = prefs[Keys.SELECTED_NODE_ID]?.takeIf { it > 0L }
        val mode = prefs[Keys.ROUTING_MODE]?.let { raw ->
            runCatching { RoutingMode.valueOf(raw) }.getOrDefault(RoutingMode.BYPASS_LAN)
        } ?: RoutingMode.BYPASS_LAN

        VpnSettings(
            selectedNodeId = selectedId,
            routingMode = mode,
            dnsServer = prefs[Keys.DNS_SERVER] ?: "1.1.1.1",
            mtu = prefs[Keys.MTU] ?: 1500,
            ipv6Enabled = prefs[Keys.IPV6_ENABLED] ?: false,
            autoPingOnSync = prefs[Keys.AUTO_PING_ON_SYNC] ?: true
        )
    }

    suspend fun setSelectedNodeId(nodeId: Long?) {
        context.vpnDataStore.edit { prefs ->
            if (nodeId == null) {
                prefs.remove(Keys.SELECTED_NODE_ID)
            } else {
                prefs[Keys.SELECTED_NODE_ID] = nodeId
            }
        }
    }

    suspend fun setRoutingMode(mode: RoutingMode) {
        context.vpnDataStore.edit { prefs ->
            prefs[Keys.ROUTING_MODE] = mode.name
        }
    }

    suspend fun setDnsServer(dns: String) {
        context.vpnDataStore.edit { prefs ->
            prefs[Keys.DNS_SERVER] = dns.trim()
        }
    }

    suspend fun setMtu(mtu: Int) {
        context.vpnDataStore.edit { prefs ->
            prefs[Keys.MTU] = mtu.coerceIn(1280, 1500)
        }
    }

    suspend fun setIpv6Enabled(enabled: Boolean) {
        context.vpnDataStore.edit { prefs ->
            prefs[Keys.IPV6_ENABLED] = enabled
        }
    }

    suspend fun setAutoPingOnSync(enabled: Boolean) {
        context.vpnDataStore.edit { prefs ->
            prefs[Keys.AUTO_PING_ON_SYNC] = enabled
        }
    }
}
