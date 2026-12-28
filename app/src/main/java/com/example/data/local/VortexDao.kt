package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VortexDao {

    @Query("SELECT * FROM subscriptions ORDER BY createdAtMs DESC")
    fun observeSubscriptions(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions ORDER BY createdAtMs DESC")
    suspend fun getAllSubscriptionsOnce(): List<SubscriptionEntity>

    @Query("SELECT * FROM subscriptions WHERE id = :id LIMIT 1")
    suspend fun getSubscriptionById(id: Long): SubscriptionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubscription(subscription: SubscriptionEntity): Long

    @Update
    suspend fun updateSubscription(subscription: SubscriptionEntity)

    @Query("DELETE FROM subscriptions WHERE id = :id")
    suspend fun deleteSubscriptionById(id: Long)

    @Query("SELECT * FROM proxy_nodes ORDER BY isFavorite DESC, id ASC")
    fun observeAllNodes(): Flow<List<ProxyNodeEntity>>

    @Query("SELECT * FROM proxy_nodes WHERE id = :id LIMIT 1")
    suspend fun getNodeById(id: Long): ProxyNodeEntity?

    @Query("SELECT * FROM proxy_nodes WHERE subscriptionId = :subscriptionId")
    suspend fun getNodesBySubscription(subscriptionId: Long): List<ProxyNodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNodes(nodes: List<ProxyNodeEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNode(node: ProxyNodeEntity): Long

    @Query("DELETE FROM proxy_nodes WHERE subscriptionId = :subscriptionId")
    suspend fun deleteNodesBySubscription(subscriptionId: Long)

    @Query("DELETE FROM proxy_nodes WHERE id = :nodeId")
    suspend fun deleteNodeById(nodeId: Long)

    @Query("UPDATE proxy_nodes SET latencyMs = :latencyMs WHERE id = :nodeId")
    suspend fun updateNodeLatency(nodeId: Long, latencyMs: Int)

    @Query("UPDATE proxy_nodes SET isFavorite = :isFavorite WHERE id = :nodeId")
    suspend fun updateNodeFavorite(nodeId: Long, isFavorite: Boolean)

    @Transaction
    suspend fun replaceSubscriptionNodes(
        subscription: SubscriptionEntity,
        newNodes: List<ProxyNodeEntity>
    ) {
        val existingFavorites = getNodesBySubscription(subscription.id)
            .filter { it.isFavorite }
            .map { "${it.server}:${it.port}:${it.name}" }
            .toSet()

        deleteNodesBySubscription(subscription.id)
        val preserved = newNodes.map { node ->
            val key = "${node.server}:${node.port}:${node.name}"
            if (key in existingFavorites) node.copy(isFavorite = true) else node
        }
        insertNodes(preserved)
        updateSubscription(subscription.copy(nodeCount = preserved.size))
    }
}
