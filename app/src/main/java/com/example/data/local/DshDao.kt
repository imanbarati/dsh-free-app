package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DshDao {
    // Channels
    @Query("SELECT * FROM channels ORDER BY isFreeLane DESC, enabled DESC, name ASC")
    fun observeChannels(): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels ORDER BY isFreeLane DESC, enabled DESC, name ASC")
    suspend fun getChannelsOnce(): List<ChannelEntity>

    @Query("SELECT * FROM channels WHERE id = :id LIMIT 1")
    suspend fun getChannelById(id: String): ChannelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChannel(channel: ChannelEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChannels(channels: List<ChannelEntity>)

    @Query("DELETE FROM channels WHERE id = :id")
    suspend fun deleteChannel(id: String)

    // Models
    @Query(
        """
        SELECT * FROM models
        ORDER BY
            CASE healthStatus
                WHEN 'AVAILABLE' THEN 0
                WHEN 'DEGRADED' THEN 1
                WHEN 'UNKNOWN' THEN 2
                ELSE 3
            END,
            isFree DESC,
            displayName ASC
        """
    )
    fun observeModels(): Flow<List<ModelEntity>>

    @Query("SELECT * FROM models")
    suspend fun getModelsOnce(): List<ModelEntity>

    @Query("SELECT * FROM models WHERE compositeId = :compositeId LIMIT 1")
    suspend fun getModelByCompositeId(compositeId: String): ModelEntity?

    @Query("SELECT * FROM models WHERE channelId = :channelId")
    suspend fun getModelsForChannel(channelId: String): List<ModelEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModel(model: ModelEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModels(models: List<ModelEntity>)

    @Query("DELETE FROM models WHERE channelId = :channelId")
    suspend fun deleteModelsForChannel(channelId: String)

    @Query(
        """
        UPDATE models
        SET healthStatus = :status,
            lastProbeMs = :probeMs,
            lastLatencyMs = :latencyMs,
            lastHttpStatus = :httpStatus,
            refusalReason = :refusalReason
        WHERE compositeId = :compositeId
        """
    )
    suspend fun updateModelHealth(
        compositeId: String,
        status: String,
        probeMs: Long,
        latencyMs: Long,
        httpStatus: Int,
        refusalReason: String
    )

    // Fallback chains
    @Query("SELECT * FROM fallback_chains ORDER BY isDefault DESC, name ASC")
    fun observeFallbackChains(): Flow<List<FallbackChainEntity>>

    @Query("SELECT * FROM fallback_chains ORDER BY isDefault DESC, name ASC")
    suspend fun getFallbackChainsOnce(): List<FallbackChainEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFallbackChain(chain: FallbackChainEntity)

    @Query("DELETE FROM fallback_chains WHERE id = :id")
    suspend fun deleteFallbackChain(id: String)

    // Request Logs
    @Query("SELECT * FROM request_logs ORDER BY timestampMs DESC LIMIT 200")
    fun observeRecentLogs(): Flow<List<RequestLogEntity>>

    @Query(
        """
        SELECT dayKey,
               SUM(promptTokens + completionTokens) AS totalTokens,
               SUM(savedTokens) AS savedTokens,
               COUNT(*) AS requestCount
        FROM request_logs
        GROUP BY dayKey
        ORDER BY dayKey ASC
        """
    )
    fun observeDailyAggregates(): Flow<List<DailyUsageAggregate>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRequestLog(log: RequestLogEntity): Long

    @Query("DELETE FROM request_logs")
    suspend fun clearRequestLogs()

    // Chat Messages
    @Query("SELECT * FROM chat_messages ORDER BY id ASC")
    fun observeChatMessages(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages ORDER BY id ASC")
    suspend fun getChatMessagesOnce(): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChatMessage(message: ChatMessageEntity): Long

    @Update
    suspend fun updateChatMessage(message: ChatMessageEntity)

    @Query("DELETE FROM chat_messages")
    suspend fun clearChatMessages()
}
