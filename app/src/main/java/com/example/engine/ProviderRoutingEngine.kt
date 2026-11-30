package com.example.engine

import com.example.data.DshRepository
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelProtocol
import com.example.data.local.DshSettings
import com.example.data.local.ModelEntity
import com.example.data.local.ModelHealth
import kotlinx.coroutines.CancellationException

enum class ProviderTier(val displayName: String, val shortLabel: String) {
    LOCAL_SERVER("Local Forward Server", "Local :18789"),
    LAN_LOCAL("Local LAN Provider", "LAN / Ollama"),
    FREE_UPSTREAM("Free-Lane Upstream", "OpenCode Zen"),
    SECONDARY_API("Secondary APIs", "Secondary API")
}

enum class AttemptStatus {
    PENDING,
    ATTEMPTING,
    SUCCEEDED,
    FAILED,
    SKIPPED
}

data class ProviderCandidate(
    val id: String,
    val providerName: String,
    val tier: ProviderTier,
    val modelId: String,
    val endpointUrl: String,
    val channel: ChannelEntity? = null,
    val model: ModelEntity? = null
)

data class ProviderAttemptRecord(
    val candidateId: String,
    val providerName: String,
    val tier: ProviderTier,
    val modelId: String,
    val endpointUrl: String,
    val status: AttemptStatus,
    val httpStatus: Int = 0,
    val latencyMs: Long = 0L,
    val errorReason: String = ""
)

data class ProviderCallOutcome(
    val success: Boolean,
    val content: String = "",
    val reasoningContent: String = "",
    val resolvedModelId: String = "",
    val resolvedProviderName: String = "",
    val httpStatus: Int = 0,
    val ttftMs: Long = 0L,
    val durationMs: Long = 0L,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val savedTokens: Int = 0,
    val tokensPerSec: Double = 0.0,
    val errorMessage: String = ""
)

/**
 * Abstraction for executing a single AI provider candidate.
 * Enables deterministic JVM/Robolectric testing of fallback logic in AiRoutingViewModel.
 */
interface ProviderTransport {
    suspend fun buildCandidates(
        targetId: String,
        tierOrder: List<ProviderTier>,
        enabledTiers: Set<ProviderTier>
    ): List<ProviderCandidate>

    suspend fun invokeCandidate(
        candidate: ProviderCandidate,
        turns: List<ChatTurn>,
        settings: DshSettings,
        onDelta: (contentDelta: String, reasoningDelta: String) -> Unit
    ): ProviderCallOutcome

    suspend fun onUserPromptSubmitted(prompt: String): List<ChatTurn>
    suspend fun onRoutingFinished(
        targetId: String,
        outcome: ProviderCallOutcome,
        attempts: List<ProviderAttemptRecord>,
        reasoningTier: String
    )
    suspend fun getCurrentSettings(): DshSettings
}

/**
 * Production transport backed by DshRepository, LocalForwardServer (loopback),
 * and UpstreamGatewayClient (LAN, OpenCode Zen Free, and secondary OpenAI/Anthropic APIs).
 */
class RepositoryProviderTransport(
    private val repository: DshRepository
) : ProviderTransport {

    override suspend fun getCurrentSettings(): DshSettings = repository.getSettingsOnce()

    override suspend fun onUserPromptSubmitted(prompt: String): List<ChatTurn> {
        return repository.recordUserPromptAndBuildTurns(prompt)
    }

    override suspend fun buildCandidates(
        targetId: String,
        tierOrder: List<ProviderTier>,
        enabledTiers: Set<ProviderTier>
    ): List<ProviderCandidate> {
        val gateway = repository.gatewayStateFlow.value
        val channels = repository.getEnabledChannelsOnce()
        val channelsById = channels.associateBy { it.id }
        val models = repository.getActiveModelsOnce().filter { channelsById.containsKey(it.channelId) }
        val chains = repository.getFallbackChainsOnce()

        val orderedHops = repository.resolveRouteHopsForTarget(targetId, channelsById, models, chains)
        val candidates = mutableListOf<ProviderCandidate>()

        for (tier in tierOrder) {
            if (!enabledTiers.contains(tier)) continue
            when (tier) {
                ProviderTier.LOCAL_SERVER -> {
                    val requestedModelName = if (targetId.startsWith("chain:")) {
                        "chain/${targetId.removePrefix("chain:")}"
                    } else {
                        targetId.substringAfter("::")
                    }
                    val localUrl = "http://127.0.0.1:${gateway.port}/v1"
                    val localChannel = ChannelEntity(
                        id = "local-forward-server",
                        name = "Local Server :${gateway.port}",
                        baseUrl = localUrl,
                        apiKey = "local",
                        protocol = ChannelProtocol.OPENAI_COMPAT.name,
                        isFreeLane = true,
                        enabled = gateway.isRunning
                    )
                    val localModel = ModelEntity(
                        compositeId = "local-forward-server::$requestedModelName",
                        modelId = requestedModelName,
                        channelId = localChannel.id,
                        channelName = localChannel.name,
                        displayName = requestedModelName,
                        isFree = true,
                        healthStatus = if (gateway.isRunning) ModelHealth.AVAILABLE.name else ModelHealth.DEGRADED.name
                    )
                    candidates += ProviderCandidate(
                        id = "local_server_${gateway.port}",
                        providerName = "Local Server :${gateway.port}",
                        tier = ProviderTier.LOCAL_SERVER,
                        modelId = requestedModelName,
                        endpointUrl = "$localUrl/chat/completions",
                        channel = localChannel,
                        model = localModel
                    )
                }

                ProviderTier.LAN_LOCAL -> {
                    orderedHops
                        .filter { isLanChannel(it.channel) }
                        .forEach { hop ->
                            candidates += hop.toCandidate(ProviderTier.LAN_LOCAL)
                        }
                }

                ProviderTier.FREE_UPSTREAM -> {
                    orderedHops
                        .filter { it.channel.isFreeLane && !isLanChannel(it.channel) }
                        .forEach { hop ->
                            candidates += hop.toCandidate(ProviderTier.FREE_UPSTREAM)
                        }
                }

                ProviderTier.SECONDARY_API -> {
                    orderedHops
                        .filter { !it.channel.isFreeLane && !isLanChannel(it.channel) }
                        .forEach { hop ->
                            candidates += hop.toCandidate(ProviderTier.SECONDARY_API)
                        }
                }
            }
        }
        return candidates.distinctBy { "${it.tier.name}:${it.endpointUrl}:${it.modelId}" }
    }

    override suspend fun invokeCandidate(
        candidate: ProviderCandidate,
        turns: List<ChatTurn>,
        settings: DshSettings,
        onDelta: (contentDelta: String, reasoningDelta: String) -> Unit
    ): ProviderCallOutcome {
        if (candidate.tier == ProviderTier.LOCAL_SERVER && !repository.gatewayStateFlow.value.isRunning) {
            return ProviderCallOutcome(
                success = false,
                resolvedModelId = candidate.modelId,
                resolvedProviderName = candidate.providerName,
                httpStatus = 503,
                errorMessage = "Local forward server is stopped on port ${repository.gatewayStateFlow.value.port}"
            )
        }
        val channel = candidate.channel ?: return ProviderCallOutcome(
            success = false,
            resolvedModelId = candidate.modelId,
            resolvedProviderName = candidate.providerName,
            httpStatus = 500,
            errorMessage = "Missing channel configuration for ${candidate.providerName}"
        )
        val model = candidate.model ?: return ProviderCallOutcome(
            success = false,
            resolvedModelId = candidate.modelId,
            resolvedProviderName = candidate.providerName,
            httpStatus = 500,
            errorMessage = "Missing model descriptor for ${candidate.modelId}"
        )

        return try {
            val res = repository.executeSingleHop(
                hop = RouteHop(channel, model),
                turns = turns,
                settings = settings,
                persistHealth = candidate.tier != ProviderTier.LOCAL_SERVER,
                onDelta = onDelta
            )
            ProviderCallOutcome(
                success = res.success,
                content = res.content,
                reasoningContent = res.reasoningContent,
                resolvedModelId = res.resolvedModelId,
                resolvedProviderName = candidate.providerName,
                httpStatus = res.httpStatus,
                ttftMs = res.ttftMs,
                durationMs = res.totalDurationMs,
                promptTokens = res.promptTokens,
                completionTokens = res.completionTokens,
                savedTokens = res.savedTokens,
                tokensPerSec = res.tokensPerSec,
                errorMessage = res.errorMessage
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ProviderCallOutcome(
                success = false,
                resolvedModelId = candidate.modelId,
                resolvedProviderName = candidate.providerName,
                httpStatus = 0,
                errorMessage = e.localizedMessage ?: "Provider invocation failed"
            )
        }
    }

    override suspend fun onRoutingFinished(
        targetId: String,
        outcome: ProviderCallOutcome,
        attempts: List<ProviderAttemptRecord>,
        reasoningTier: String
    ) {
        val failoverCount = attempts.count { it.status == AttemptStatus.FAILED }
        val trace = attempts.joinToString(" -> ") { att ->
            when (att.status) {
                AttemptStatus.SUCCEEDED -> if (failoverCount > 0) "rescued by ${att.providerName} (${att.modelId})" else "${att.providerName} (${att.modelId})"
                AttemptStatus.FAILED -> "${att.providerName} (${att.httpStatus}: ${att.errorReason.take(40)})"
                AttemptStatus.SKIPPED -> "${att.providerName} (skipped)"
                else -> att.providerName
            }
        }
        repository.persistRoutedAssistantTurnAndLog(
            targetId = targetId,
            outcome = outcome,
            failoverCount = failoverCount,
            failoverTrace = trace,
            reasoningTier = reasoningTier
        )
    }

    private fun RouteHop.toCandidate(tier: ProviderTier): ProviderCandidate = ProviderCandidate(
        id = "${tier.name.lowercase()}::${model.compositeId}",
        providerName = channel.name,
        tier = tier,
        modelId = model.modelId,
        endpointUrl = channel.baseUrl,
        channel = channel,
        model = model
    )

    private fun isLanChannel(channel: ChannelEntity): Boolean {
        val url = channel.baseUrl.lowercase()
        return url.contains("127.0.0.1") ||
            url.contains("localhost") ||
            url.contains("10.0.") ||
            url.contains("192.168.") ||
            url.contains("172.16.") ||
            channel.id.contains("ollama", ignoreCase = true)
    }
}
