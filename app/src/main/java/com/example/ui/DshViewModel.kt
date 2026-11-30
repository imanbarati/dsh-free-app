package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DshRepository
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelProtocol
import com.example.data.local.ChatMessageEntity
import com.example.data.local.DailyUsageAggregate
import com.example.data.local.DshDatabase
import com.example.data.local.DshSettings
import com.example.data.local.FallbackChainEntity
import com.example.data.local.ModelEntity
import com.example.data.local.ModelHealth
import com.example.data.local.ReasoningEffort
import com.example.data.local.RequestLogEntity
import com.example.data.local.SettingsDataStore
import com.example.engine.GatewayServerState
import com.example.engine.UpstreamGatewayClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

data class StreamingDraft(
    val isStreaming: Boolean = false,
    val content: String = "",
    val reasoning: String = "",
    val activeModel: String = "",
    val activeChannel: String = "",
    val startedAtMs: Long = 0L
)

data class DashboardMetrics(
    val todayTokens: Long = 0L,
    val lifetimeTokens: Long = 0L,
    val lifetimeSavedTokens: Long = 0L,
    val avgTokensPerSec: Double = 0.0,
    val avgTtftMs: Long = 0L,
    val totalRequests: Int = 0,
    val successRatePct: Int = 100,
    val failoverRescues: Int = 0
)

class DshViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: DshRepository

    init {
        val db = DshDatabase.getInstance(application)
        val settings = SettingsDataStore(application)
        val client = UpstreamGatewayClient()
        repository = DshRepository(db.dshDao(), settings, client)
    }

    val channels: StateFlow<List<ChannelEntity>> = repository.channelsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val models: StateFlow<List<ModelEntity>> = repository.modelsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val chains: StateFlow<List<FallbackChainEntity>> = repository.chainsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentLogs: StateFlow<List<RequestLogEntity>> = repository.recentLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dailyAggregates: StateFlow<List<DailyUsageAggregate>> = repository.dailyAggregatesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val chatMessages: StateFlow<List<ChatMessageEntity>> = repository.chatMessagesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<DshSettings> = repository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DshSettings())

    val gatewayState: StateFlow<GatewayServerState> = repository.gatewayStateFlow

    val dashboardMetrics: StateFlow<DashboardMetrics> = recentLogs
        .combine(dailyAggregates) { logs, daily ->
            val todayKey = DshRepository.formatDayKey(System.currentTimeMillis())
            val todayTokens = daily.firstOrNull { it.dayKey == todayKey }?.totalTokens ?: 0L
            val lifetimeTokens = daily.sumOf { it.totalTokens }
            val lifetimeSaved = daily.sumOf { it.savedTokens }
            val inferenceLogs = logs.filter { it.source != "PROBE" }
            val succeeded = inferenceLogs.filter { it.success }
            val avgTps = if (succeeded.isNotEmpty()) succeeded.map { it.tokensPerSec }.average() else 0.0
            val ttftSamples = succeeded.filter { it.ttftMs > 0 }
            val avgTtft = if (ttftSamples.isNotEmpty()) ttftSamples.map { it.ttftMs }.average().toLong() else 0L
            val successRate = if (inferenceLogs.isNotEmpty()) {
                ((succeeded.size * 100.0) / inferenceLogs.size).toInt()
            } else {
                100
            }
            val rescues = succeeded.count { it.failoverCount > 0 }
            DashboardMetrics(
                todayTokens = todayTokens,
                lifetimeTokens = lifetimeTokens,
                lifetimeSavedTokens = lifetimeSaved,
                avgTokensPerSec = avgTps,
                avgTtftMs = avgTtft,
                totalRequests = logs.size,
                successRatePct = successRate,
                failoverRescues = rescues
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardMetrics())

    private val _streamingDraft = MutableStateFlow(StreamingDraft())
    val streamingDraft: StateFlow<StreamingDraft> = _streamingDraft.asStateFlow()

    private val _isSyncingRoster = MutableStateFlow(false)
    val isSyncingRoster: StateFlow<Boolean> = _isSyncingRoster.asStateFlow()

    private val _probingModelIds = MutableStateFlow<Set<String>>(emptySet())
    val probingModelIds: StateFlow<Set<String>> = _probingModelIds.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _loopbackTestResult = MutableStateFlow<Pair<Boolean, String>?>(null)
    val loopbackTestResult: StateFlow<Pair<Boolean, String>?> = _loopbackTestResult.asStateFlow()

    private var activeStreamJob: Job? = null

    init {
        viewModelScope.launch {
            repository.ensureSeeded()
            val cfg = repository.settingsFlow.first()
            if (cfg.autoStartGateway) {
                repository.localServer.start(cfg.gatewayPort, cfg.bindLan)
            }
            refreshRoster(silent = true)
        }
    }

    override fun onCleared() {
        repository.localServer.stop()
        super.onCleared()
    }

    fun dismissStatusBanner() {
        _statusBanner.value = null
    }

    fun refreshRoster(silent: Boolean = false) {
        if (_isSyncingRoster.value) return
        viewModelScope.launch {
            _isSyncingRoster.value = true
            try {
                val summary = repository.syncEnabledChannels()
                if (!silent) {
                    _statusBanner.value = summary
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!silent) {
                    _statusBanner.value = e.localizedMessage ?: "Roster refresh failed."
                }
            } finally {
                _isSyncingRoster.value = false
            }
        }
    }

    fun probeModel(model: ModelEntity) {
        if (_probingModelIds.value.contains(model.compositeId)) return
        viewModelScope.launch {
            _probingModelIds.value = _probingModelIds.value + model.compositeId
            try {
                val health = repository.probeModel(model)
                _statusBanner.value = "${model.modelId}: ${health.name}"
            } finally {
                _probingModelIds.value = _probingModelIds.value - model.compositeId
            }
        }
    }

    fun probeTopFreeModels() {
        viewModelScope.launch {
            val targets = models.value
                .filter { it.isFree && it.resolvedHealth() != ModelHealth.WITHDRAWN }
                .take(5)
            if (targets.isEmpty()) {
                _statusBanner.value = "No models to probe. Refresh roster first."
                return@launch
            }
            _statusBanner.value = "Probing ${targets.size} free-lane models…"
            var okCount = 0
            for (model in targets) {
                _probingModelIds.value = _probingModelIds.value + model.compositeId
                try {
                    val h = repository.probeModel(model)
                    if (h == ModelHealth.AVAILABLE) okCount++
                } finally {
                    _probingModelIds.value = _probingModelIds.value - model.compositeId
                }
            }
            _statusBanner.value = "Probe complete: $okCount/${targets.size} healthy."
        }
    }

    fun sendPrompt(prompt: String) {
        val cleaned = prompt.trim()
        if (cleaned.isEmpty() || _streamingDraft.value.isStreaming) return

        activeStreamJob?.cancel()
        activeStreamJob = viewModelScope.launch {
            val currentSettings = repository.settingsFlow.first()
            repository.insertChatMessage(
                ChatMessageEntity(
                    role = "user",
                    content = cleaned,
                    timestampMs = System.currentTimeMillis()
                )
            )

            // Ensure roster has been fetched if empty
            if (models.value.isEmpty()) {
                repository.syncEnabledChannels()
            }

            val turns = repository.getChatHistoryTurns(currentSettings.systemPrompt)
            val targetId = currentSettings.selectedTargetId
            val contentBuilder = StringBuilder()
            val reasoningBuilder = StringBuilder()

            _streamingDraft.value = StreamingDraft(
                isStreaming = true,
                startedAtMs = System.currentTimeMillis(),
                activeModel = targetId.removePrefix("chain:")
            )

            try {
                val result = repository.runWorkbenchInference(
                    targetId = targetId,
                    turns = turns,
                    onDelta = { cDelta, rDelta, activeModel, activeChannel ->
                        contentBuilder.append(cDelta)
                        reasoningBuilder.append(rDelta)
                        _streamingDraft.value = _streamingDraft.value.copy(
                            content = contentBuilder.toString(),
                            reasoning = reasoningBuilder.toString(),
                            activeModel = activeModel,
                            activeChannel = activeChannel
                        )
                    }
                )

                repository.insertChatMessage(
                    ChatMessageEntity(
                        role = "assistant",
                        content = result.content.ifBlank {
                            if (result.success) "(Empty response)" else ""
                        },
                        reasoningContent = result.reasoningContent,
                        modelUsed = result.resolvedModelId,
                        channelUsed = result.resolvedChannelName,
                        ttftMs = result.ttftMs,
                        tokensPerSec = result.tokensPerSec,
                        promptTokens = result.promptTokens,
                        completionTokens = result.completionTokens,
                        savedTokens = result.savedTokens,
                        failoverTrace = result.failoverTrace,
                        errorMessage = if (result.success) "" else result.errorMessage,
                        timestampMs = System.currentTimeMillis()
                    )
                )
            } catch (e: CancellationException) {
                val partial = contentBuilder.toString()
                if (partial.isNotBlank()) {
                    repository.insertChatMessage(
                        ChatMessageEntity(
                            role = "assistant",
                            content = "$partial\n\n[Generation stopped]",
                            reasoningContent = reasoningBuilder.toString(),
                            modelUsed = _streamingDraft.value.activeModel,
                            channelUsed = _streamingDraft.value.activeChannel,
                            timestampMs = System.currentTimeMillis()
                        )
                    )
                }
                throw e
            } finally {
                _streamingDraft.value = StreamingDraft()
            }
        }
    }

    fun stopStreaming() {
        activeStreamJob?.cancel()
        activeStreamJob = null
        _streamingDraft.value = StreamingDraft()
    }

    fun clearChat() {
        stopStreaming()
        viewModelScope.launch { repository.clearChat() }
    }

    fun selectTarget(targetId: String) {
        viewModelScope.launch { repository.settingsStore.updateSelectedTargetId(targetId) }
    }

    // Channel CRUD
    fun toggleChannelEnabled(channel: ChannelEntity, enabled: Boolean) {
        viewModelScope.launch {
            repository.saveChannel(channel.copy(enabled = enabled))
            if (enabled) {
                refreshRoster(silent = false)
            }
        }
    }

    fun upsertChannel(
        id: String?,
        name: String,
        baseUrl: String,
        apiKey: String,
        protocol: ChannelProtocol,
        isFreeLane: Boolean,
        customHeaders: String
    ) {
        viewModelScope.launch {
            val resolvedId = id ?: "custom-${UUID.randomUUID().toString().take(8)}"
            val existing = channels.value.firstOrNull { it.id == resolvedId }
            val entity = ChannelEntity(
                id = resolvedId,
                name = name.trim(),
                baseUrl = baseUrl.trim().trimEnd('/'),
                apiKey = apiKey.trim(),
                protocol = protocol.name,
                isFreeLane = isFreeLane,
                enabled = existing?.enabled ?: true,
                customHeaders = customHeaders.trim(),
                lastSyncMs = existing?.lastSyncMs ?: 0L,
                lastSyncError = existing?.lastSyncError ?: "",
                modelCount = existing?.modelCount ?: 0
            )
            repository.saveChannel(entity)
            _statusBanner.value = "Saved channel ${entity.name}"
            if (entity.enabled) {
                refreshRoster(silent = false)
            }
        }
    }

    fun deleteChannel(channelId: String) {
        viewModelScope.launch {
            repository.deleteChannel(channelId)
            _statusBanner.value = "Channel removed."
        }
    }

    // Fallback Chain CRUD
    fun createOrUpdateChain(
        id: String?,
        name: String,
        description: String,
        hopCompositeIds: List<String>,
        isDefault: Boolean = false
    ) {
        viewModelScope.launch {
            val cleanName = name.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "-")
                .ifBlank { "chain-${UUID.randomUUID().toString().take(4)}" }
            val resolvedId = id ?: cleanName
            val entity = FallbackChainEntity(
                id = resolvedId,
                name = cleanName,
                description = description.trim().ifBlank { "Custom ordered failover chain" },
                modelCompositeIdsCsv = hopCompositeIds.joinToString(","),
                isDefault = isDefault,
                enabled = true
            )
            repository.saveChain(entity)
            _statusBanner.value = "Saved chain/${entity.name}"
        }
    }

    fun moveChainHop(chain: FallbackChainEntity, fromIndex: Int, toIndex: Int) {
        val hops = chain.hopIds().toMutableList()
        if (fromIndex !in hops.indices || toIndex !in hops.indices) return
        val item = hops.removeAt(fromIndex)
        hops.add(toIndex, item)
        viewModelScope.launch {
            repository.saveChain(chain.copy(modelCompositeIdsCsv = hops.joinToString(",")))
        }
    }

    fun removeChainHop(chain: FallbackChainEntity, compositeId: String) {
        val hops = chain.hopIds().filterNot { it == compositeId }
        viewModelScope.launch {
            repository.saveChain(chain.copy(modelCompositeIdsCsv = hops.joinToString(",")))
        }
    }

    fun addHopToChain(chain: FallbackChainEntity, compositeId: String) {
        val hops = chain.hopIds().toMutableList()
        if (!hops.contains(compositeId)) {
            hops.add(compositeId)
            viewModelScope.launch {
                repository.saveChain(chain.copy(modelCompositeIdsCsv = hops.joinToString(",")))
            }
        }
    }

    fun deleteChain(chainId: String) {
        viewModelScope.launch {
            repository.deleteChain(chainId)
            _statusBanner.value = "Fallback chain deleted."
        }
    }

    // Local Forward Gateway Controls
    fun toggleGatewayServer(start: Boolean) {
        viewModelScope.launch {
            val cfg = repository.settingsFlow.first()
            if (start) {
                repository.localServer.start(cfg.gatewayPort, cfg.bindLan)
            } else {
                repository.localServer.stop()
            }
        }
    }

    fun updateGatewayPort(port: Int) {
        viewModelScope.launch {
            val validPort = port.coerceIn(1024, 65535)
            repository.settingsStore.updateGatewayPort(validPort)
            val cfg = repository.settingsFlow.first()
            if (gatewayState.value.isRunning) {
                repository.localServer.start(validPort, cfg.bindLan)
            }
        }
    }

    fun updateBindLan(bindLan: Boolean) {
        viewModelScope.launch {
            repository.settingsStore.updateBindLan(bindLan)
            val cfg = repository.settingsFlow.first()
            if (gatewayState.value.isRunning) {
                repository.localServer.start(cfg.gatewayPort, bindLan)
            }
        }
    }

    fun updateAutoStartGateway(autoStart: Boolean) {
        viewModelScope.launch { repository.settingsStore.updateAutoStartGateway(autoStart) }
    }

    fun runLoopbackSelfTest() {
        viewModelScope.launch {
            _loopbackTestResult.value = null
            val res = repository.testLocalGateway()
            _loopbackTestResult.value = res
        }
    }

    // Reasoning Budget & Token Savers
    fun updateReasoningEffort(effort: ReasoningEffort) {
        viewModelScope.launch { repository.settingsStore.updateReasoningEffort(effort) }
    }

    fun updateEnforceHardBudget(enforce: Boolean) {
        viewModelScope.launch { repository.settingsStore.updateEnforceHardBudget(enforce) }
    }

    fun updateCustomMaxTokens(tokens: Int) {
        viewModelScope.launch { repository.settingsStore.updateCustomMaxOutputTokens(tokens) }
    }

    fun updateCompactToolOutputs(enabled: Boolean) {
        viewModelScope.launch { repository.settingsStore.updateCompactToolOutputs(enabled) }
    }

    fun updateToolOutputMaxChars(chars: Int) {
        viewModelScope.launch { repository.settingsStore.updateToolOutputMaxChars(chars) }
    }

    fun updateCompactWhitespace(enabled: Boolean) {
        viewModelScope.launch { repository.settingsStore.updateCompactWhitespace(enabled) }
    }

    fun updateSlidingHistoryTurns(turns: Int) {
        viewModelScope.launch { repository.settingsStore.updateSlidingHistoryTurns(turns) }
    }

    fun toggleDarkTheme() {
        viewModelScope.launch {
            repository.settingsStore.updateDarkTheme(!settings.value.darkTheme)
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repository.clearLogs()
            _statusBanner.value = "Local usage logs cleared."
        }
    }
}
