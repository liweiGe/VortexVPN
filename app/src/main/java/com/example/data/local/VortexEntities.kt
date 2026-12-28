package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val url: String,
    val lastUpdatedMs: Long = 0L,
    val nodeCount: Int = 0,
    val uploadBytes: Long = -1L,
    val downloadBytes: Long = -1L,
    val totalBytes: Long = -1L,
    val expireTimestampSec: Long = -1L,
    val formatDetected: String = "",
    val lastError: String? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "proxy_nodes",
    foreignKeys = [
        ForeignKey(
            entity = SubscriptionEntity::class,
            parentColumns = ["id"],
            childColumns = ["subscriptionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["subscriptionId"])]
)
data class ProxyNodeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val subscriptionId: Long? = null,
    val name: String,
    val protocol: String,
    val server: String,
    val port: Int,
    val rawUri: String,
    val credential: String = "",
    val username: String = "",
    val method: String = "",
    val flow: String = "",
    val security: String = "",
    val transport: String = "tcp",
    val sni: String = "",
    val host: String = "",
    val path: String = "",
    val allowInsecure: Boolean = false,
    val fingerprint: String = "",
    val publicKey: String = "",
    val shortId: String = "",
    val alpn: String = "",
    val countryCode: String = "GL",
    val latencyMs: Int = LATENCY_UNTESTED,
    val isFavorite: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    companion object {
        const val LATENCY_UNTESTED = -1
        const val LATENCY_TIMEOUT = -2
    }
}
