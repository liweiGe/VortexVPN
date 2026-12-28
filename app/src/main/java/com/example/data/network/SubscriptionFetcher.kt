package com.example.data.network

import com.example.data.model.FetchedSubscriptionResult
import com.example.data.model.SubscriptionUserInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

class SubscriptionFetcher(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {

    suspend fun fetch(url: String): Result<FetchedSubscriptionResult> = withContext(Dispatchers.IO) {
        val trimmedUrl = url.trim()
        if (!trimmedUrl.startsWith("http://", true) && !trimmedUrl.startsWith("https://", true)) {
            return@withContext Result.failure(IllegalArgumentException("订阅链接必须以 http:// 或 https:// 开头"))
        }

        runCatching {
            val request = Request.Builder()
                .url(trimmedUrl)
                .header("User-Agent", "VortexVPN/1.0 Clash/v2rayNG")
                .header("Accept", "*/*")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("服务器返回 HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    throw IOException("订阅返回内容为空")
                }

                val userInfoHeader = response.header("Subscription-Userinfo")
                    ?: response.header("subscription-userinfo")
                val userInfo = parseUserInfoHeader(userInfoHeader)

                val parsed = ProxyUriParser.parseSubscriptionPayload(body)
                if (parsed.nodes.isEmpty()) {
                    throw IOException("未解析到有效节点（支持 Base64 / Clash YAML / VLESS / VMess / Trojan / SS / HY2）")
                }

                FetchedSubscriptionResult(
                    nodes = parsed.nodes,
                    userInfo = userInfo,
                    formatDetected = parsed.formatDetected,
                    skippedUnsupportedCount = parsed.skippedUnsupportedCount
                )
            }
        }.recoverCatching { err ->
            val msg = err.message.orEmpty()
            if (trimmedUrl.startsWith("http://", true) &&
                msg.contains("CLEARTEXT", ignoreCase = true)
            ) {
                throw IOException("出于安全策略限制，请优先使用 https:// 加密订阅链接")
            }
            throw err
        }
    }

    internal fun parseUserInfoHeader(header: String?): SubscriptionUserInfo {
        if (header.isNullOrBlank()) return SubscriptionUserInfo()
        val pairs = header.split(";").mapNotNull { segment ->
            val idx = segment.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val key = segment.substring(0, idx).trim().lowercase()
            val value = segment.substring(idx + 1).trim().toLongOrNull() ?: return@mapNotNull null
            key to value
        }.toMap()

        return SubscriptionUserInfo(
            uploadBytes = pairs["upload"] ?: -1L,
            downloadBytes = pairs["download"] ?: -1L,
            totalBytes = pairs["total"] ?: -1L,
            expireTimestampSec = pairs["expire"] ?: -1L
        )
    }
}
