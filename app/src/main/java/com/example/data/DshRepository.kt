package com.example.data

import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelProtocol
import com.example.data.local.ChatMessageEntity
import com.example.data.local.DailyUsageAggregate
import com.example.data.local.DshDao
import com.example.data.local.DshSettings
import com.example.data.local.FallbackChainEntity
import com.example.data.local.ModelEntity
import com.example.data.local.ModelHealth
import com.example.data.local.RequestLogEntity
import com.example.data.local.SettingsDataStore
import com.example.engine.ChatTurn
import com.example.engine.ExecutionResult
import com.example.engine.GatewayServerState
import com.example.engine.LocalForwardServer
import com.example.engine.LocalGatewayHandler
import com.example.engine.RouteHop
import com.example.engine.UpstreamGatewayClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DshRepository(
    private val dao: DshDao,
    val settingsStore: SettingsDataStore,
    private val client: UpstreamGatewayClient
) : LocalGatewayHandler {

    val localServer: LocalForwardServer = LocalForwardServer(this)

    val channelsFlow: Flow<List<ChannelEntity>> = dao.observeChannels()
    val modelsFlow: Flow<List<ModelEntity>> = dao.observeModels()
    val chainsFlow: Flow<List<FallbackChainEntity>> = dao.observeFallbackChains()
    val recentLogsFlow: Flow<List<RequestLogEntity>> = dao.observeRecentLogs()
    val dailyAggregatesFlow: Flow<List<DailyUsageAggregate>> = dao.observeDailyAggregates()
    val chatMessagesFlow: Flow<List<ChatMessageEntity>> = dao.observeChatMessages()
    val settingsFlow: Flow<DshSettings> = settingsStore.settingsFlow
    val gatewayStateFlow: StateFlow<GatewayServerState> = localServer.state

    suspend fun ensureSeeded() {
        val existingChannels = dao.getChannelsOnce()
        if (existingChannels.isEmpty()) {
            val defaults = listOf(
                ChannelEntity(
                    id = "opencode-zen-free",
                    name = "OpenCode Zen (Free Lane)",
                    baseUrl = "https://opencode.ai/zen/v1",
                    apiKey = "public",
                    protocol = ChannelProtocol.OPENAI_COMPAT.name,
                    isFreeLane = true,
                    enabled = true
                ),
                ChannelEntity(
                    id = "opencode-zen-personal",
                    name = "OpenCode Zen (API Key)",
                    baseUrl = "https://opencode.ai/zen/v1",
                    apiKey = "",
                    protocol = ChannelProtocol.OPENAI_COMPAT.name,
                    isFreeLane = false,
                    enabled = false
                ),
                ChannelEntity(
                    id = "deepseek-direct",
                    name = "DeepSeek Direct",
                    baseUrl = "https://api.deepseek.com/v1",
                    apiKey = "",
                    protocol = ChannelProtocol.OPENAI_COMPAT.name,
                    isFreeLane = false,
                    enabled = false
                ),
                ChannelEntity(
                    id = "moonshot-kimi",
                    name = "Moonshot / Kimi",
                    baseUrl = "https://api.moonshot.cn/v1",
                    apiKey = "",
                    protocol = ChannelProtocol.OPENAI_COMPAT.name,
                    isFreeLane = false,
                    enabled = false
                ),
                ChannelEntity(
                    id = "openrouter-free",
                    name = "OpenRouter",
                    baseUrl = "https://openrouter.ai/api/v1",
                    apiKey = "",
                    protocol = ChannelProtocol.OPENAI_COMPAT.name,
                    isFreeLane = false,
                    enabled = false
                ),
                ChannelEntity(
                    id = "ollama-lan",
                    name = "Ollama Local / LAN",
                    baseUrl = "http://127.0.0.1:11434/v1",
                    apiKey = "ollama",
                    protocol = ChannelProtocol.OPENAI_COMPAT.name,
                    isFreeLane = true,
                    enabled = false
                )
            )
            dao.upsertChannels(defaults)
        }

        val existingChains = dao.getFallbackChainsOnce()
        if (existingChains.isEmpty()) {
            dao.upsertFallbackChain(
                FallbackChainEntity(
                    id = "free-auto",
                    name = "free-auto",
                    description = "Automatic failover across active free-lane models before first token",
                    modelCompositeIdsCsv = "",
                    isDefault = true,
                    enabled = true
                )
            )
        }
    }

    suspend fun syncEnabledChannels(): String {
        val channels = dao.getChannelsOnce().filter { it.enabled }
        if (channels.isEmpty()) return "No enabled channels to sync."

        var totalDiscovered = 0
        val errors = mutableListOf<String>()

        for (channel in channels) {
            val discovery = client.fetchModels(channel)
            val now = System.currentTimeMillis()
            if (discovery.models.isNotEmpty()) {
                val existingById = dao.getModelsForChannel(channel.id).associateBy { it.compositeId }
                val merged = discovery.models.map { fresh ->
                    val prev = existingById[fresh.compositeId]
                    if (prev != null) {
                        fresh.copy(
                            healthStatus = prev.healthStatus,
                            lastProbeMs = prev.lastProbeMs,
                            lastLatencyMs = prev.lastLatencyMs,
                            lastHttpStatus = prev.lastHttpStatus,
                            refusalReason = prev.refusalReason
                        )
                    } else {
                        fresh
                    }
                }
                dao.deleteModelsForChannel(channel.id)
                dao.upsertModels(merged)
                totalDiscovered += merged.size
                dao.upsertChannel(
                    channel.copy(
                        lastSyncMs = now,
                        lastSyncError = "",
                        modelCount = merged.size
                    )
                )
            } else {
                val err = discovery.error ?: "No models returned"
                errors += "${channel.name}: $err"
                dao.upsertChannel(
                    channel.copy(
                        lastSyncMs = now,
                        lastSyncError = err
                    )
                )
            }
        }

        // Populate default free-auto chain if empty
        val allModels = dao.getModelsOnce()
        val autoChain = dao.getFallbackChainsOnce().firstOrNull { it.id == "free-auto" }
        if (autoChain != null && autoChain.hopIds().isEmpty() && allModels.isNotEmpty()) {
            val prioritized = allModels
                .filter { it.resolvedHealth() != ModelHealth.WITHDRAWN }
                .sortedWith(
                    compareByDescending<ModelEntity> { it.isFree }
                        .thenByDescending { it.modelId.contains("free", ignoreCase = true) }
                        .thenByDescending { it.modelId.contains("deepseek", ignoreCase = true) || it.modelId.contains("kimi", ignoreCase = true) }
                        .thenBy { it.modelId }
                )
                .take(4)
            dao.upsertFallbackChain(
                autoChain.copy(modelCompositeIdsCsv = prioritized.joinToString(",") { it.compositeId })
            )
        }

        return when {
            totalDiscovered > 0 && errors.isEmpty() -> "Synced $totalDiscovered live models from ${channels.size} channel(s)."
            totalDiscovered > 0 -> "Synced $totalDiscovered models (${errors.size} channel issue: ${errors.first()})"
            else -> errors.firstOrNull() ?: "Sync completed with 0 models."
        }
    }

    suspend fun probeModel(model: ModelEntity): ModelHealth {
        val channel = dao.getChannelById(model.channelId) ?: return ModelHealth.DEGRADED
        val probe = client.probeModel(channel, model)
        val now = System.currentTimeMillis()
        dao.updateModelHealth(
            compositeId = model.compositeId,
            status = probe.health.name,
            probeMs = now,
            latencyMs = probe.latencyMs,
            httpStatus = probe.httpStatus,
            refusalReason = probe.refusalReason
        )
        dao.insertRequestLog(
            RequestLogEntity(
                timestampMs = now,
                dayKey = formatDayKey(now),
                source = "PROBE",
                requestedModel = model.modelId,
                resolvedModel = model.modelId,
                channelName = channel.name,
                httpStatus = probe.httpStatus,
                success = probe.health == ModelHealth.AVAILABLE,
                ttftMs = probe.latencyMs,
                totalDurationMs = probe.latencyMs,
                promptTokens = 4,
                completionTokens = if (probe.health == ModelHealth.AVAILABLE) 4 else 0,
                savedTokens = 0,
                tokensPerSec = if (probe.health == ModelHealth.AVAILABLE) (4.0 / (probe.latencyMs / 1000.0).coerceAtLeast(0.05)) else 0.0,
                reasoningTier = "PROBE",
                failoverCount = 0,
                failoverTrace = "probe -> ${probe.health.name}",
                errorMessage = probe.refusalReason
            )
        )
        return probe.health
    }

    suspend fun saveChannel(channel: ChannelEntity) = dao.upsertChannel(channel)

    suspend fun deleteChannel(channelId: String) {
        dao.deleteModelsForChannel(channelId)
        dao.deleteChannel(channelId)
    }

    suspend fun saveChain(chain: FallbackChainEntity) = dao.upsertFallbackChain(chain)

    suspend fun deleteChain(chainId: String) = dao.deleteFallbackChain(chainId)

    suspend fun clearLogs() = dao.clearRequestLogs()

    suspend fun clearChat() = dao.clearChatMessages()

    suspend fun insertChatMessage(msg: ChatMessageEntity): Long = dao.insertChatMessage(msg)

    suspend fun updateChatMessage(msg: ChatMessageEntity) = dao.updateChatMessage(msg)

    suspend fun getChatHistoryTurns(systemPrompt: String): List<ChatTurn> {
        val turns = mutableListOf<ChatTurn>()
        if (systemPrompt.isNotBlank()) {
            turns += ChatTurn("system", systemPrompt)
        }
        dao.getChatMessagesOnce()
            .filter { it.content.isNotBlank() && it.errorMessage.isBlank() }
            .forEach { msg ->
                turns += ChatTurn(msg.role, msg.content)
            }
        return turns
    }

    suspend fun getSettingsOnce(): DshSettings = settingsStore.settingsFlow.first()

    suspend fun getEnabledChannelsOnce(): List<ChannelEntity> =
        dao.getChannelsOnce().filter { it.enabled }

    suspend fun getActiveModelsOnce(): List<ModelEntity> =
        dao.getModelsOnce().filter { it.resolvedHealth() != ModelHealth.WITHDRAWN }

    suspend fun getFallbackChainsOnce(): List<FallbackChainEntity> =
        dao.getFallbackChainsOnce()

    suspend fun recordUserPromptAndBuildTurns(prompt: String): List<ChatTurn> {
        val currentSettings = settingsStore.settingsFlow.first()
        dao.insertChatMessage(
            ChatMessageEntity(
                role = "user",
                content = prompt,
                timestampMs = System.currentTimeMillis()
            )
        )
        if (dao.getModelsOnce().isEmpty()) {
            syncEnabledChannels()
        }
        return getChatHistoryTurns(currentSettings.systemPrompt)
    }

    suspend fun executeSingleHop(
        hop: RouteHop,
        turns: List<ChatTurn>,
        settings: DshSettings,
        persistHealth: Boolean,
        onDelta: (contentDelta: String, reasoningDelta: String) -> Unit
    ): ExecutionResult {
        return client.executeWithFailover(
            hops = listOf(hop),
            turns = turns,
            settings = settings,
            onHealthObserved = { compId, health, latency, httpStatus, refusal ->
                if (persistHealth) {
                    dao.updateModelHealth(compId, health.name, System.currentTimeMillis(), latency, httpStatus, refusal)
                }
            },
            onDelta = { c, r, _, _ -> onDelta(c, r) }
        )
    }

    fun resolveRouteHopsForTarget(
        targetId: String,
        channelsById: Map<String, ChannelEntity>,
        models: List<ModelEntity>,
        chains: List<FallbackChainEntity>
    ): List<RouteHop> {
        val modelsByComposite = models.associateBy { it.compositeId }
        val collected = mutableListOf<RouteHop>()

        if (targetId.startsWith("chain:")) {
            val key = targetId.removePrefix("chain:")
            val chain = chains.firstOrNull { it.id == key || it.name.equals(key, ignoreCase = true) }
            chain?.hopIds().orEmpty().forEach { compId ->
                val m = modelsByComposite[compId] ?: return@forEach
                channelsById[m.channelId]?.let { collected += RouteHop(it, m) }
            }
        } else {
            val primary = modelsByComposite[targetId]
                ?: models.firstOrNull { it.modelId.equals(targetId, ignoreCase = true) }
            if (primary != null) {
                channelsById[primary.channelId]?.let { collected += RouteHop(it, primary) }
            }
        }

        // Append remaining enabled non-withdrawn models from other channels as secondary fallbacks
        val seen = collected.map { it.model.compositeId }.toMutableSet()
        models
            .sortedWith(
                compareBy<ModelEntity> {
                    when (it.resolvedHealth()) {
                        ModelHealth.AVAILABLE -> 0
                        ModelHealth.UNKNOWN -> 1
                        ModelHealth.DEGRADED -> 2
                        ModelHealth.WITHDRAWN -> 3
                    }
                }.thenByDescending { it.isFree }
            )
            .forEach { m ->
                if (seen.add(m.compositeId)) {
                    channelsById[m.channelId]?.let { collected += RouteHop(it, m) }
                }
            }

        return collected
    }

    suspend fun persistRoutedAssistantTurnAndLog(
        targetId: String,
        outcome: com.example.engine.ProviderCallOutcome,
        failoverCount: Int,
        failoverTrace: String,
        reasoningTier: String
    ) {
        val now = System.currentTimeMillis()
        dao.insertChatMessage(
            ChatMessageEntity(
                role = "assistant",
                content = outcome.content.ifBlank { if (outcome.success) "(Empty response)" else "" },
                reasoningContent = outcome.reasoningContent,
                modelUsed = outcome.resolvedModelId,
                channelUsed = outcome.resolvedProviderName,
                ttftMs = outcome.ttftMs,
                tokensPerSec = outcome.tokensPerSec,
                promptTokens = outcome.promptTokens,
                completionTokens = outcome.completionTokens,
                savedTokens = outcome.savedTokens,
                failoverTrace = failoverTrace,
                errorMessage = if (outcome.success) "" else outcome.errorMessage,
                timestampMs = now
            )
        )
        dao.insertRequestLog(
            RequestLogEntity(
                timestampMs = now,
                dayKey = formatDayKey(now),
                source = "AI_ROUTER",
                requestedModel = targetId,
                resolvedModel = outcome.resolvedModelId.ifBlank { targetId },
                channelName = outcome.resolvedProviderName.ifBlank { "none" },
                httpStatus = outcome.httpStatus,
                success = outcome.success,
                ttftMs = outcome.ttftMs,
                totalDurationMs = outcome.durationMs,
                promptTokens = outcome.promptTokens,
                completionTokens = outcome.completionTokens,
                savedTokens = outcome.savedTokens,
                tokensPerSec = outcome.tokensPerSec,
                reasoningTier = reasoningTier,
                failoverCount = failoverCount,
                failoverTrace = failoverTrace,
                errorMessage = outcome.errorMessage
            )
        )
    }

    suspend fun runWorkbenchInference(
        targetId: String,
        turns: List<ChatTurn>,
        onDelta: (contentDelta: String, reasoningDelta: String, activeModel: String, activeChannel: String) -> Unit
    ): ExecutionResult {
        val settings = settingsStore.settingsFlow.first()
        val hops = resolveHops(targetId)
        val result = client.executeWithFailover(
            hops = hops,
            turns = turns,
            settings = settings,
            onHealthObserved = { compId, health, latency, httpStatus, refusal ->
                dao.updateModelHealth(compId, health.name, System.currentTimeMillis(), latency, httpStatus, refusal)
            },
            onDelta = onDelta
        )
        recordLog("WORKBENCH", targetId, settings.reasoningEffort.name, result)
        return result
    }

    override suspend fun getExposedModels(): Pair<List<ModelEntity>, List<FallbackChainEntity>> {
        return dao.getModelsOnce() to dao.getFallbackChainsOnce()
    }

    override suspend fun executeProxiedInference(
        source: String,
        requestedModel: String,
        turns: List<ChatTurn>,
        maxTokens: Int?,
        reasoningEffort: String?,
        temperature: Double?,
        onDelta: (contentDelta: String, reasoningDelta: String) -> Unit
    ): ExecutionResult {
        val settings = settingsStore.settingsFlow.first()
        val normalizedTarget = if (requestedModel.startsWith("chain/")) {
            "chain:${requestedModel.removePrefix("chain/")}"
        } else {
            requestedModel
        }
        val hops = resolveHops(normalizedTarget)
        val result = client.executeWithFailover(
            hops = hops,
            turns = turns,
            settings = settings,
            requestedMaxTokens = maxTokens,
            requestedReasoningEffort = reasoningEffort,
            temperature = temperature,
            onHealthObserved = { compId, health, latency, httpStatus, refusal ->
                dao.updateModelHealth(compId, health.name, System.currentTimeMillis(), latency, httpStatus, refusal)
            },
            onDelta = { c, r, _, _ -> onDelta(c, r) }
        )
        recordLog(source, requestedModel, reasoningEffort ?: settings.reasoningEffort.name, result)
        return result
    }

    suspend fun testLocalGateway(): Pair<Boolean, String> {
        val st = localServer.state.value
        if (!st.isRunning) return false to "Local gateway is stopped. Start it first."
        return client.testLocalGatewayEndpoint("${st.baseUrl}/models")
    }

    private suspend fun resolveHops(targetId: String): List<RouteHop> {
        val channelsById = dao.getChannelsOnce().filter { it.enabled }.associateBy { it.id }
        val models = dao.getModelsOnce().filter { channelsById.containsKey(it.channelId) }
        val modelsByComposite = models.associateBy { it.compositeId }
        val chains = dao.getFallbackChainsOnce()

        // 1. Explicit chain target (chain:<id or name>)
        if (targetId.startsWith("chain:")) {
            val key = targetId.removePrefix("chain:")
            val chain = chains.firstOrNull { it.id == key || it.name.equals(key, ignoreCase = true) }
            if (chain != null) {
                val explicitHops = chain.hopIds().mapNotNull { compId ->
                    val model = modelsByComposite[compId] ?: return@mapNotNull null
                    if (model.resolvedHealth() == ModelHealth.WITHDRAWN) return@mapNotNull null
                    val ch = channelsById[model.channelId] ?: return@mapNotNull null
                    RouteHop(ch, model)
                }
                if (explicitHops.isNotEmpty()) return explicitHops
            }
            // Fallback: pick top non-withdrawn free models dynamically
            return models
                .filter { it.resolvedHealth() != ModelHealth.WITHDRAWN }
                .sortedWith(
                    compareBy<ModelEntity> {
                        when (it.resolvedHealth()) {
                            ModelHealth.AVAILABLE -> 0
                            ModelHealth.UNKNOWN -> 1
                            ModelHealth.DEGRADED -> 2
                            ModelHealth.WITHDRAWN -> 3
                        }
                    }.thenByDescending { it.isFree }
                )
                .take(4)
                .mapNotNull { m -> channelsById[m.channelId]?.let { RouteHop(it, m) } }
        }

        // 2. Specific model by compositeId or raw modelId (with secondary hops from default chain as safety net)
        val primary = modelsByComposite[targetId]
            ?: models.firstOrNull { it.modelId.equals(targetId, ignoreCase = true) }
        if (primary != null) {
            val primaryChannel = channelsById[primary.channelId]
            if (primaryChannel != null) {
                val primaryHop = RouteHop(primaryChannel, primary)
                val backupChain = chains.firstOrNull { it.isDefault && it.enabled }
                val backups = backupChain?.hopIds().orEmpty()
                    .filter { it != primary.compositeId }
                    .mapNotNull { compId ->
                        val m = modelsByComposite[compId] ?: return@mapNotNull null
                        if (m.resolvedHealth() == ModelHealth.WITHDRAWN) return@mapNotNull null
                        channelsById[m.channelId]?.let { RouteHop(it, m) }
                    }
                return listOf(primaryHop) + backups
            }
        }

        // 3. Final fallback across any non-withdrawn enabled models
        return models
            .filter { it.resolvedHealth() != ModelHealth.WITHDRAWN }
            .take(3)
            .mapNotNull { m -> channelsById[m.channelId]?.let { RouteHop(it, m) } }
    }

    private suspend fun recordLog(
        source: String,
        requestedModel: String,
        reasoningTier: String,
        result: ExecutionResult
    ) {
        val now = System.currentTimeMillis()
        dao.insertRequestLog(
            RequestLogEntity(
                timestampMs = now,
                dayKey = formatDayKey(now),
                source = source,
                requestedModel = requestedModel,
                resolvedModel = result.resolvedModelId,
                channelName = result.resolvedChannelName,
                httpStatus = result.httpStatus,
                success = result.success,
                ttftMs = result.ttftMs,
                totalDurationMs = result.totalDurationMs,
                promptTokens = result.promptTokens,
                completionTokens = result.completionTokens,
                savedTokens = result.savedTokens,
                tokensPerSec = result.tokensPerSec,
                reasoningTier = reasoningTier,
                failoverCount = result.failoverCount,
                failoverTrace = result.failoverTrace,
                errorMessage = result.errorMessage
            )
        )
    }

    companion object {
        fun formatDayKey(timestampMs: Long): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            return sdf.format(Date(timestampMs))
        }
    }
}
