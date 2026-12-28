package com.example.vpn

import android.content.Context
import com.example.data.model.GeoAssetsStatus
import com.example.data.model.LogLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Manages Xray-core routing data files (geosite.dat & geoip.dat) in app filesDir.
 * These are pure data files (no executable code) consumed directly by Xray-core's
 * asset loader via Libv2ray.initCoreEnv(filesDir, xudpKey).
 */
object GeoAssetManager {

    const val GEOSITE_FILE = "geosite.dat"
    const val GEOIP_FILE = "geoip.dat"

    // Official Loyalsoldier v2ray-rules-dat releases with jsDelivr CDN fallback
    private val GEOSITE_URLS = listOf(
        "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geosite.dat",
        "https://cdn.jsdelivr.net/gh/Loyalsoldier/v2ray-rules-dat@release/geosite.dat"
    )
    private val GEOIP_URLS = listOf(
        "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geoip.dat",
        "https://cdn.jsdelivr.net/gh/Loyalsoldier/v2ray-rules-dat@release/geoip.dat"
    )

    private const val MIN_VALID_SIZE_BYTES = 100_000L

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun getStatus(context: Context): GeoAssetsStatus {
        val dir = context.applicationContext.filesDir
        val geosite = File(dir, GEOSITE_FILE)
        val geoip = File(dir, GEOIP_FILE)
        val hasGeosite = geosite.isFile && geosite.length() >= MIN_VALID_SIZE_BYTES
        val hasGeoip = geoip.isFile && geoip.length() >= MIN_VALID_SIZE_BYTES
        val updated = maxOf(
            if (hasGeosite) geosite.lastModified() else 0L,
            if (hasGeoip) geoip.lastModified() else 0L
        )
        return GeoAssetsStatus(
            hasGeosite = hasGeosite,
            hasGeoip = hasGeoip,
            geositeSizeBytes = if (hasGeosite) geosite.length() else 0L,
            geoipSizeBytes = if (hasGeoip) geoip.length() else 0L,
            lastUpdatedMs = updated
        )
    }

    fun hasReadyGeoAssets(context: Context): Boolean = getStatus(context).isReady

    /**
     * If a local build optionally pre-bundled geosite.dat / geoip.dat into APK assets/,
     * extract them lazily into filesDir so Xray-core can load them immediately offline.
     */
    fun ensureBundledAssetsExtracted(context: Context) {
        val appCtx = context.applicationContext
        val dir = appCtx.filesDir
        val assetManager = appCtx.assets
        for (fileName in listOf(GEOSITE_FILE, GEOIP_FILE)) {
            val target = File(dir, fileName)
            if (target.isFile && target.length() >= MIN_VALID_SIZE_BYTES) continue
            runCatching {
                assetManager.open(fileName).use { input ->
                    val tmp = File(dir, "$fileName.asset.tmp")
                    tmp.outputStream().use { out -> input.copyTo(out) }
                    if (tmp.length() >= MIN_VALID_SIZE_BYTES) {
                        if (target.exists()) target.delete()
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                    } else {
                        tmp.delete()
                    }
                }
            }
        }
    }

    suspend fun downloadGeoAssets(context: Context): Result<GeoAssetsStatus> = withContext(Dispatchers.IO) {
        val dir = context.applicationContext.filesDir
        VpnRuntimeBus.appendLog(LogLevel.INFO, "GEO", "开始下载 geosite.dat 与 geoip.dat 规则库…")
        try {
            downloadWithFallback(GEOSITE_URLS, File(dir, GEOSITE_FILE))
            VpnRuntimeBus.appendLog(LogLevel.SUCCESS, "GEO", "geosite.dat 下载完成")

            downloadWithFallback(GEOIP_URLS, File(dir, GEOIP_FILE))
            VpnRuntimeBus.appendLog(LogLevel.SUCCESS, "GEO", "geoip.dat 下载完成")

            val status = getStatus(context)
            if (!status.isReady) {
                throw IOException("规则文件校验失败，请重试")
            }
            Result.success(status)
        } catch (e: Exception) {
            VpnRuntimeBus.appendLog(LogLevel.ERROR, "GEO", "规则库下载失败: ${e.message}")
            Result.failure(e)
        }
    }

    private fun downloadWithFallback(urls: List<String>, target: File) {
        var lastError: Exception? = null
        for (url in urls) {
            val tmp = File(target.parentFile, "${target.name}.tmp")
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "VortexVPN/1.1")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} from $url")
                    }
                    val body = response.body ?: throw IOException("空响应体")
                    tmp.outputStream().use { out ->
                        body.byteStream().copyTo(out)
                    }
                }
                if (tmp.length() < MIN_VALID_SIZE_BYTES) {
                    throw IOException("文件大小异常 (${tmp.length()} bytes)")
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                return
            } catch (e: Exception) {
                runCatching { tmp.delete() }
                lastError = e
            }
        }
        throw lastError ?: IOException("所有镜像下载失败")
    }
}
