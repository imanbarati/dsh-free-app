package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class ChannelProtocol {
    OPENAI_COMPAT,
    ANTHROPIC_COMPAT
}

enum class ModelHealth {
    AVAILABLE,
    DEGRADED,
    WITHDRAWN,
    UNKNOWN
}

enum class ReasoningEffort(
    val apiValue: String,
    val displayLabel: String,
    val defaultBudgetTokens: Int
) {
    OFF("none", "Off", 2048),
    LOW("low", "Low", 1024),
    MEDIUM("medium", "Medium", 4096),
    HIGH("high", "High", 8192),
    MAX("max", "Max", 16384);

    companion object {
        fun fromString(value: String?): ReasoningEffort =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) || it.apiValue.equals(value, ignoreCase = true) }
                ?: MEDIUM
    }
}

@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey val id: String,
    val name: String,
    val baseUrl: String,
    val apiKey: String,
    val protocol: String = ChannelProtocol.OPENAI_COMPAT.name,
    val isFreeLane: Boolean = false,
    val enabled: Boolean = true,
    val customHeaders: String = "",
    val lastSyncMs: Long = 0L,
    val lastSyncError: String = "",
    val modelCount: Int = 0
) {
    fun resolvedProtocol(): ChannelProtocol =
        runCatching { ChannelProtocol.valueOf(protocol) }.getOrDefault(ChannelProtocol.OPENAI_COMPAT)
}

@Entity(tableName = "models")
data class ModelEntity(
    @PrimaryKey val compositeId: String,
    val modelId: String,
    val channelId: String,
    val channelName: String,
    val displayName: String,
    val ownedBy: String = "",
    val isFree: Boolean = true,
    val supportsReasoning: Boolean = false,
    val healthStatus: String = ModelHealth.UNKNOWN.name,
    val lastProbeMs: Long = 0L,
    val lastLatencyMs: Long = 0L,
    val lastHttpStatus: Int = 0,
    val refusalReason: String = ""
) {
    fun resolvedHealth(): ModelHealth =
        runCatching { ModelHealth.valueOf(healthStatus) }.getOrDefault(ModelHealth.UNKNOWN)
}

@Entity(tableName = "fallback_chains")
data class FallbackChainEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val modelCompositeIdsCsv: String,
    val isDefault: Boolean = false,
    val enabled: Boolean = true
) {
    fun hopIds(): List<String> =
        modelCompositeIdsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}

@Entity(tableName = "request_logs")
data class RequestLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis(),
    val dayKey: String,
    val source: String,
    val requestedModel: String,
    val resolvedModel: String,
    val channelName: String,
    val httpStatus: Int,
    val success: Boolean,
    val ttftMs: Long,
    val totalDurationMs: Long,
    val promptTokens: Int,
    val completionTokens: Int,
    val savedTokens: Int,
    val tokensPerSec: Double,
    val reasoningTier: String,
    val failoverCount: Int,
    val failoverTrace: String,
    val errorMessage: String = ""
)

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val role: String,
    val content: String,
    val reasoningContent: String = "",
    val modelUsed: String = "",
    val channelUsed: String = "",
    val ttftMs: Long = 0L,
    val tokensPerSec: Double = 0.0,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val savedTokens: Int = 0,
    val failoverTrace: String = "",
    val errorMessage: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

data class DailyUsageAggregate(
    val dayKey: String,
    val totalTokens: Long,
    val savedTokens: Long,
    val requestCount: Int
)
