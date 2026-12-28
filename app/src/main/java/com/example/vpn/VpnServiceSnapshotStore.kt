package com.example.vpn

import android.content.Context
import com.example.data.local.ProxyNodeEntity
import com.example.data.model.PerAppProxyMode
import com.example.data.model.RoutingMode
import com.example.data.model.VpnSettings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Process-safe atomic JSON snapshot shared between the main UI process and the
 * isolated `:vpn` process. Avoids cross-process Room/DataStore locking hazards
 * while enabling seamless tunnel startup, hot-reload, auto-failover, and
 * `onStartCommand(intent == null)` recovery after LMK restarts.
 */
object VpnServiceSnapshotStore {

    data class TunnelSnapshot(
        val wasActive: Boolean,
        val activeNode: ProxyNodeEntity,
        val backupNodes: List<ProxyNodeEntity>,
        val settings: VpnSettings
    )

    private const val FILE_NAME = "vpn_tunnel_snapshot.json"

    private fun snapshotFile(context: Context): File =
        File(context.applicationContext.filesDir, FILE_NAME)

    @Synchronized
    fun save(context: Context, snapshot: TunnelSnapshot) {
        val root = JSONObject().apply {
            put("wasActive", snapshot.wasActive)
            put("activeNode", nodeToJson(snapshot.activeNode))
            put("backupNodes", JSONArray().apply {
                snapshot.backupNodes.forEach { put(nodeToJson(it)) }
            })
            put("settings", settingsToJson(snapshot.settings))
        }
        val target = snapshotFile(context)
        val tmp = File(target.parentFile, "$FILE_NAME.tmp")
        runCatching {
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    @Synchronized
    fun markInactive(context: Context) {
        val existing = load(context) ?: return
        save(context, existing.copy(wasActive = false))
    }

    @Synchronized
    fun load(context: Context): TunnelSnapshot? {
        val file = snapshotFile(context)
        if (!file.isFile) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val wasActive = root.optBoolean("wasActive", false)
            val activeNode = jsonToNode(root.getJSONObject("activeNode"))
            val backupsJson = root.optJSONArray("backupNodes") ?: JSONArray()
            val backups = buildList {
                for (i in 0 until backupsJson.length()) {
                    backupsJson.optJSONObject(i)?.let { add(jsonToNode(it)) }
                }
            }
            val settings = jsonToSettings(root.getJSONObject("settings"))
            TunnelSnapshot(
                wasActive = wasActive,
                activeNode = activeNode,
                backupNodes = backups,
                settings = settings
            )
        }.getOrNull()
    }

    private fun nodeToJson(n: ProxyNodeEntity): JSONObject = JSONObject().apply {
        put("id", n.id)
        put("subscriptionId", n.subscriptionId ?: -1L)
        put("name", n.name)
        put("protocol", n.protocol)
        put("server", n.server)
        put("port", n.port)
        put("rawUri", n.rawUri)
        put("credential", n.credential)
        put("username", n.username)
        put("method", n.method)
        put("flow", n.flow)
        put("security", n.security)
        put("transport", n.transport)
        put("sni", n.sni)
        put("host", n.host)
        put("path", n.path)
        put("allowInsecure", n.allowInsecure)
        put("fingerprint", n.fingerprint)
        put("publicKey", n.publicKey)
        put("shortId", n.shortId)
        put("alpn", n.alpn)
        put("countryCode", n.countryCode)
        put("latencyMs", n.latencyMs)
        put("isFavorite", n.isFavorite)
    }

    private fun jsonToNode(o: JSONObject): ProxyNodeEntity {
        val subId = o.optLong("subscriptionId", -1L)
        return ProxyNodeEntity(
            id = o.optLong("id", 0L),
            subscriptionId = subId.takeIf { it > 0L },
            name = o.optString("name"),
            protocol = o.optString("protocol"),
            server = o.optString("server"),
            port = o.optInt("port", 443),
            rawUri = o.optString("rawUri"),
            credential = o.optString("credential"),
            username = o.optString("username"),
            method = o.optString("method"),
            flow = o.optString("flow"),
            security = o.optString("security"),
            transport = o.optString("transport", "tcp"),
            sni = o.optString("sni"),
            host = o.optString("host"),
            path = o.optString("path"),
            allowInsecure = o.optBoolean("allowInsecure", false),
            fingerprint = o.optString("fingerprint"),
            publicKey = o.optString("publicKey"),
            shortId = o.optString("shortId"),
            alpn = o.optString("alpn"),
            countryCode = o.optString("countryCode", "GL"),
            latencyMs = o.optInt("latencyMs", ProxyNodeEntity.LATENCY_UNTESTED),
            isFavorite = o.optBoolean("isFavorite", false)
        )
    }

    private fun settingsToJson(s: VpnSettings): JSONObject = JSONObject().apply {
        put("selectedNodeId", s.selectedNodeId ?: -1L)
        put("routingMode", s.routingMode.name)
        put("dnsServer", s.dnsServer)
        put("domesticDnsServer", s.domesticDnsServer)
        put("mtu", s.mtu)
        put("ipv6Enabled", s.ipv6Enabled)
        put("autoPingOnSync", s.autoPingOnSync)
        put("perAppMode", s.perAppMode.name)
        put("perAppPackages", JSONArray().apply {
            s.perAppPackages.forEach { put(it) }
        })
        put("autoFailoverEnabled", s.autoFailoverEnabled)
        put("networkRecoveryEnabled", s.networkRecoveryEnabled)
    }

    private fun jsonToSettings(o: JSONObject): VpnSettings {
        val selectedId = o.optLong("selectedNodeId", -1L).takeIf { it > 0L }
        val routingMode = runCatching {
            RoutingMode.valueOf(o.optString("routingMode", RoutingMode.RULE.name))
        }.getOrDefault(RoutingMode.RULE)
        val perAppMode = runCatching {
            PerAppProxyMode.valueOf(o.optString("perAppMode", PerAppProxyMode.ALL_APPS.name))
        }.getOrDefault(PerAppProxyMode.ALL_APPS)
        val pkgArr = o.optJSONArray("perAppPackages") ?: JSONArray()
        val pkgs = linkedSetOf<String>()
        for (i in 0 until pkgArr.length()) {
            pkgArr.optString(i)?.takeIf { it.isNotBlank() }?.let { pkgs.add(it) }
        }
        return VpnSettings(
            selectedNodeId = selectedId,
            routingMode = routingMode,
            dnsServer = o.optString("dnsServer", "1.1.1.1").ifBlank { "1.1.1.1" },
            domesticDnsServer = o.optString("domesticDnsServer", "223.5.5.5").ifBlank { "223.5.5.5" },
            mtu = o.optInt("mtu", 1500).coerceIn(1280, 1500),
            ipv6Enabled = o.optBoolean("ipv6Enabled", false),
            autoPingOnSync = o.optBoolean("autoPingOnSync", true),
            perAppMode = perAppMode,
            perAppPackages = pkgs,
            autoFailoverEnabled = o.optBoolean("autoFailoverEnabled", true),
            networkRecoveryEnabled = o.optBoolean("networkRecoveryEnabled", true)
        )
    }
}
